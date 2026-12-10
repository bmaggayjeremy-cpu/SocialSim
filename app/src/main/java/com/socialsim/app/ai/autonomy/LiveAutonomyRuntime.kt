package com.socialsim.app.ai.autonomy

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.socialsim.app.ai.AIModelReadiness
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.AutonomySettingsStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.RoleplayImageRepository
import com.socialsim.app.data.repository.DirectMessageTypingStore
import com.socialsim.app.data.repository.PostBookmarkStore
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.RelationshipMetricsStore
import com.socialsim.app.notifications.SocialNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Owns the foreground-only autonomous social world.
 *
 * The existing WorkManager scheduler remains responsible for
 * background/offline autonomy. This runtime adds a faster loop
 * while at least one SocialSim Activity is resumed.
 *
 * All model work goes through LlamaModelSwapper. Its process-wide
 * native model lock serializes access to the local llama.cpp runtime.
 *
 * Global Autonomy becoming enabled starts the first foreground
 * cycle immediately. New-post requests are queued instead of being
 * discarded when a cycle is already running.
 */
object LiveAutonomyRuntime {

    private val _status = MutableStateFlow("Waiting for Global Autonomy to start.")
    val status: StateFlow<String> = _status

    private fun updateStatus(message: String) {
        _status.value = message.take(320)
    }

    private var applicationContext: Context? = null
    private var activeSession: RuntimeSession? = null
    private var resumedActivityCount = 0
    private var registered = false

    private val activityCallbacks =
        object : Application.ActivityLifecycleCallbacks {

            override fun onActivityResumed(activity: Activity) {
                synchronized(this@LiveAutonomyRuntime) {
                    resumedActivityCount++

                    if (resumedActivityCount == 1) {
                        startForegroundSession()
                    }
                }
            }

            override fun onActivityPaused(activity: Activity) {
                synchronized(this@LiveAutonomyRuntime) {
                    resumedActivityCount =
                        (resumedActivityCount - 1).coerceAtLeast(0)

                    if (resumedActivityCount == 0) {
                        stopForegroundSession()
                    }
                }
            }

            override fun onActivityCreated(
                activity: Activity,
                savedInstanceState: Bundle?
            ) = Unit

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(
                activity: Activity,
                outState: Bundle
            ) = Unit

            override fun onActivityDestroyed(activity: Activity) = Unit
        }

    /**
     * Register once from SocialSimApplication.onCreate().
     */
    @Synchronized
    fun register(application: Application) {
        if (registered) return

        applicationContext = application.applicationContext
        application.registerActivityLifecycleCallbacks(activityCallbacks)
        registered = true
    }

    private fun startForegroundSession() {
        if (activeSession != null) return

        val context = applicationContext ?: return
        val session = RuntimeSession(context)

        activeSession = session
        session.start()
    }

    private fun stopForegroundSession() {
        val session = activeSession ?: return

        activeSession = null
        session.stop()
    }

    /**
     * Requests an immediate foreground autonomy pass.
     *
     * Set mediaPostPublished when the newly published post contains
     * an image or video. The request is queued even if a cycle is
     * currently running.
     */
    fun requestImmediateCycle(
        mediaPostPublished: Boolean = false
    ) {
        activeSession?.requestImmediateCycle(
            mediaPostPublished = mediaPostPublished
        )
    }

    /**
     * Called after a human MAIN/ALT account successfully sends a
     * direct text message to an AI account.
     */
    fun requestDmReply(
        conversationId: String,
        humanAccountId: String,
        humanAccountType: String,
        aiAccountId: String
    ) {
        activeSession?.requestDmReply(
            conversationId = conversationId,
            humanAccountId = humanAccountId,
            humanAccountType = humanAccountType,
            aiAccountId = aiAccountId
        )
    }

    private data class DmTrigger(
        val conversationId: String,
        val aiAccountId: String
    )

    private class RuntimeSession(
        context: Context
    ) {

        private val appContext = context.applicationContext

        private val database =
            AppDatabase.getDatabase(appContext)

        private val settingsStore =
            AutonomySettingsStore(appContext)

        private val assignmentStore =
            ModelAssignmentStore(appContext)

        private val presenceStore =
            CharacterPresenceStore(appContext)

        private val typingStore =
            DirectMessageTypingStore(appContext)

        private val relationshipMetricsStore =
            RelationshipMetricsStore(appContext)

        private val modelSwapper =
            LlamaModelSwapper(
                context = appContext,
                assignmentStore = assignmentStore
            )

        private val localDreamBridge = LocalDreamBridge()
        private val roleplayImageRepository = RoleplayImageRepository(appContext, database)

        private val actionEngine =
            AutonomousAIActionEngine(
                database = database,
                modelSwapper = modelSwapper,
                relationshipMetricsStore = relationshipMetricsStore,
                bookmarkStore = PostBookmarkStore(appContext),
                postViewStore = PostViewStore(appContext),
                localDreamBridge = localDreamBridge,
                roleplayImageRepository = roleplayImageRepository
            )

        private val dmReplyEngine =
            DirectMessageAIReplyEngine(
                database = database,
                modelSwapper = modelSwapper,
                presenceStore = presenceStore,
                typingStore = typingStore
            )

        private val repostEngine =
            AutonomousRepostEngine(
                database = database,
                modelSwapper = modelSwapper,
                postViewStore = PostViewStore(appContext)
            )

        private val mediaReactionEngine =
            MediaAwarePostReactionEngine(
                database = database,
                modelSwapper = modelSwapper,
                postViewStore = PostViewStore(appContext)
            )

        private val scope =
            CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val refreshRequests =
            Channel<Unit>(Channel.CONFLATED)

        private val cycleMutex = Mutex()

        private val pendingImmediateCycle =
            AtomicBoolean(false)

        private val pendingMediaPostReaction =
            AtomicBoolean(false)

        private val dmChannels =
            mutableMapOf<String, Channel<DmTrigger>>()

        /*
         * Tracks characters with a DM trigger queued or currently being
         * processed. Access is synchronized on dmChannels so a trigger
         * cannot be lost between the actor draining its channel and
         * clearing this pending marker.
         */
        private val pendingDmCharacters =
            mutableSetOf<String>()

        private var settingsJob: Job? = null
        private var loopJob: Job? = null
        private var nextCharacterIndex = 0
        private var nextNpcCharacterIndex = 0

        fun start() {
            /*
             * Observe settings independently from the action loop.
             * A settings emission must never cancel an active model call.
             */
            settingsJob = scope.launch {
                var previousEnabled: Boolean? = null

                settingsStore.settings.collect { settings ->
                    if (settings.isEnabled && previousEnabled != true) {
                        LiveAutonomyRuntime.updateStatus("Active — Starting an immediate character-by-character cycle.")
                        refreshRequests.trySend(Unit)
                    } else if (!settings.isEnabled) {
                        LiveAutonomyRuntime.updateStatus("Paused — Global Autonomy is turned off.")
                    }

                    previousEnabled = settings.isEnabled
                }
            }

            loopJob = scope.launch {
                var waitMillis = 0L

                while (true) {
                    if (waitMillis > 0L) {
                        withTimeoutOrNull(waitMillis) {
                            refreshRequests.receive()
                        }
                    } else {
                        // Wait for the settings observer's initial ON event.
                        refreshRequests.receive()
                    }

                    if (!settingsStore.settings.first().isEnabled) {
                        waitMillis = 0L
                        continue
                    }

                    LiveAutonomyRuntime.updateStatus("Active — Running autonomy cycle...")
                    runOneCycle()

                    if (settingsStore.settings.first().isEnabled) {
                        val statusAfterCycle = LiveAutonomyRuntime.status.value
                        val hasFailure = statusAfterCycle.contains("failed", true) ||
                            statusAfterCycle.contains("error", true) ||
                            statusAfterCycle.contains("timed out", true)
                        if (hasPendingDmWork()) {
                            LiveAutonomyRuntime.updateStatus(
                                "Active — Waiting for a queued DM reply to finish."
                            )
                        } else if (!hasFailure) {
                            LiveAutonomyRuntime.updateStatus(
                                "Active — Idle / Waiting for next cycle."
                            )
                        }
                    }

                    // Keep the foreground feed lively while retaining a brief
                    // cooldown for mobile CPU, thermals, and battery.
                    // New-post and DM wake-ups still interrupt this wait immediately.
                    waitMillis = Random.nextLong(
                        8_000L,
                        15_001L
                    )
                }
            }
        }

        fun stop() {
            settingsJob?.cancel()
            settingsJob = null
            loopJob?.cancel()
            loopJob = null

            synchronized(dmChannels) {
                dmChannels.values.forEach { it.close() }
                dmChannels.clear()
            }

            scope.cancel()

            // Do not block Activity lifecycle callbacks while unloading.
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    modelSwapper.shutdown()
                } catch (_: Exception) {
                    // Lifecycle cleanup must remain safe.
                }
            }
        }

        /**
         * Keeps a wake request pending until the foreground loop can
         * actually run it. A request received during a busy cycle is
         * retained by the conflated channel for the next pass.
         */
        fun requestImmediateCycle(
            mediaPostPublished: Boolean
        ) {
            scope.launch {
                val enabled = try {
                    settingsStore.settings.first().isEnabled
                } catch (_: Exception) {
                    false
                }

                if (!enabled) {
                    return@launch
                }

                pendingImmediateCycle.set(true)

                if (mediaPostPublished) {
                    pendingMediaPostReaction.set(true)
                }

                refreshRequests.trySend(Unit)
            }
        }

        fun requestDmReply(
            conversationId: String,
            humanAccountId: String,
            humanAccountType: String,
            aiAccountId: String
        ) {
            if (
                conversationId.isBlank() ||
                humanAccountId.isBlank() ||
                aiAccountId.isBlank()
            ) {
                return
            }

            val normalizedHumanType =
                humanAccountType.trim().uppercase()

            if (
                normalizedHumanType != "MAIN" &&
                normalizedHumanType != "ALT"
            ) {
                return
            }

            scope.launch {
                try {
                    if (!settingsStore.settings.first().isEnabled) {
                        typingStore.setStatus(conversationId, aiAccountId, "Global Autonomy is turned off.")
                        return@launch
                    }

                    val human =
                        database.accountDao().getById(humanAccountId)
                            ?: return@launch

                    if (
                        !human.isActive ||
                        !human.accountType.equals(
                            normalizedHumanType,
                            ignoreCase = true
                        )
                    ) {
                        return@launch
                    }

                    val aiAccount =
                        database.accountDao().getById(aiAccountId)
                            ?: return@launch

                    if (
                        !aiAccount.isActive ||
                        !aiAccount.accountType.equals(
                            "AI",
                            ignoreCase = true
                        )
                    ) {
                        return@launch
                    }

                    val link =
                        database.characterAccountLinkDao()
                            .getByAccountId(aiAccountId)
                            ?: return@launch

                    val character =
                        database.characterDao()
                            .getById(link.characterId)
                            ?: return@launch

                    if (!character.isActive || character.isPaused) {
                        typingStore.setStatus(conversationId, aiAccountId, "This AI character is paused or inactive.")
                        return@launch
                    }

                    if (
                        !settingsStore
                            .characterAutonomyEnabled(character.id)
                            .first()
                    ) {
                        typingStore.setStatus(conversationId, aiAccountId, "Autonomy is disabled for this AI character.")
                        return@launch
                    }

                    val readiness = AIModelReadiness.inspectCharacter(
                        context = appContext,
                        assignmentStore = assignmentStore,
                        character = character
                    )

                    // Do not show Typing unless the assigned local model is usable.
                    if (readiness !is AIModelReadiness.Ready) {
                        typingStore.setStatus(conversationId, aiAccountId, "🫥 Not connected: ${(readiness as? AIModelReadiness.NotConnected)?.reason ?: "The assigned local model is not ready."}")
                        return@launch
                    }
                    typingStore.setStatus(conversationId, aiAccountId, "Queued for local AI reply...")

                    if (
                        presenceStore.refreshPresence(character.id) ==
                        CharacterPresence.OFFLINE
                    ) {
                        typingStore.setStatus(conversationId, aiAccountId, "This character is offline or asleep and will reply when active.")
                        return@launch
                    }

                    // Show Typing immediately while the reply is queued.
                    // Typing is reserved for actual local model generation.

                    enqueueDmTrigger(
                        characterId = character.id,
                        trigger = DmTrigger(
                            conversationId = conversationId,
                            aiAccountId = aiAccountId
                        )
                    )

                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    val message = "DM request failed: ${exception.message ?: exception.javaClass.simpleName}"
                    LiveAutonomyRuntime.updateStatus(message)
                    try {
                        typingStore.setStatus(conversationId, aiAccountId, message)
                        typingStore.setTyping(conversationId, aiAccountId, false)
                    } catch (_: Exception) {
                        // Expiring typing entries are a final safeguard.
                    }
                }
            }
        }

        /**
         * One conflated channel and one actor per character.
         *
         * Rapid messages do not launch multiple simultaneous reply
         * engines for the same character. While a reply is generating,
         * further triggers collapse into one pending wake-up. The reply
         * engine then repeatedly checks for unanswered incoming messages.
         */
        private fun enqueueDmTrigger(
            characterId: String,
            trigger: DmTrigger
        ) {
            val (channel, result) = synchronized(dmChannels) {
                val channel =
                    dmChannels[characterId]
                        ?: Channel<DmTrigger>(Channel.CONFLATED).also { created ->

                            dmChannels[characterId] = created

                            scope.launch {
                                for (pending in created) {
                                    processDmTrigger(
                                        characterId = characterId,
                                        trigger = pending
                                    )

                                    synchronized(dmChannels) {
                                        if (created.isEmpty) {
                                            pendingDmCharacters.remove(characterId)
                                        }
                                    }
                                }
                            }
                        }

                pendingDmCharacters.add(characterId)
                channel to channel.trySend(trigger)
            }

            if (result.isFailure) {
                synchronized(dmChannels) {
                    if (channel.isEmpty) {
                        pendingDmCharacters.remove(characterId)
                    }
                }

                scope.launch {
                    typingStore.setStatus(trigger.conversationId, trigger.aiAccountId, "DM request could not be queued.")
                    typingStore.setTyping(trigger.conversationId, trigger.aiAccountId, false)
                }
            }
        }

        private fun hasPendingDmWork(): Boolean {
            val queuedOrProcessing = synchronized(dmChannels) {
                pendingDmCharacters.isNotEmpty()
            }

            return queuedOrProcessing ||
                modelSwapper.hasPendingDirectMessageRequests()
        }

        private fun shouldPauseBackgroundWork(): Boolean =
            com.socialsim.app.ai.runtime.LlamaModelSwapper.isRoleplaySessionActive() ||
                com.socialsim.app.ai.runtime.LlamaModelSwapper.hasPendingHighPriorityRequests() ||
                hasPendingDmWork()

        private suspend fun processDmTrigger(
            characterId: String,
            trigger: DmTrigger
        ) {
            var restoreAwayUntil: Long? = null
            val typingWatchdog = scope.launch {
                delay(35_000L)
                typingStore.setTyping(trigger.conversationId, trigger.aiAccountId, false)
                typingStore.setStatus(
                    trigger.conversationId,
                    trigger.aiAccountId,
                    "Reply is taking longer than 35 seconds. The typing indicator was cleared; the phone's native model call may still be finishing."
                )
            }

            try {
                if (!settingsStore.settings.first().isEnabled) {
                    return
                }

                val character =
                    database.characterDao().getById(characterId)
                        ?: return

                if (!character.isActive || character.isPaused) {
                    return
                }

                if (
                    !settingsStore
                        .characterAutonomyEnabled(characterId)
                        .first()
                ) {
                    return
                }

                val aiAccount =
                    database.accountDao().getById(trigger.aiAccountId)
                        ?: return

                if (
                    !aiAccount.isActive ||
                    !aiAccount.accountType.equals("AI", true)
                ) {
                    return
                }

                val readiness = AIModelReadiness.inspectCharacter(
                    context = appContext,
                    assignmentStore = assignmentStore,
                    character = character
                )

                if (readiness !is AIModelReadiness.Ready) {
                    typingStore.setStatus(trigger.conversationId, trigger.aiAccountId, "🫥 Not connected: ${(readiness as? AIModelReadiness.NotConnected)?.reason ?: "The assigned local model is not ready."}")
                    return
                }
                typingStore.setStatus(trigger.conversationId, trigger.aiAccountId, "Preparing your reply...")

                val snapshot =
                    presenceStore.observeSnapshot(characterId).first()

                // Sleeping characters remain Offline and keep messages pending.
                if (snapshot.presence == CharacterPresence.OFFLINE) {
                    return
                }

                /*
                 * WorkManager and other activities may temporarily mark
                 * a character Away. Preserve that timestamp, briefly
                 * clear it for the immediate DM reply, then restore it.
                 */
                if (
                    snapshot.presence == CharacterPresence.AWAY &&
                    snapshot.awayUntil != null
                ) {
                    restoreAwayUntil = snapshot.awayUntil
                    presenceStore.clearAway(characterId)
                }

                if (
                    presenceStore.refreshPresence(characterId) ==
                    CharacterPresence.OFFLINE
                ) {
                    return
                }

                var replied: Boolean
                var repliedAny = false

                do {
                    val latestSettings =
                        settingsStore.settings.first()

                    val latestCharacter =
                        database.characterDao().getById(characterId)

                    if (
                        !latestSettings.isEnabled ||
                        latestCharacter == null ||
                        !latestCharacter.isActive ||
                        latestCharacter.isPaused ||
                        !settingsStore
                            .characterAutonomyEnabled(characterId)
                            .first()
                    ) {
                        break
                    }

                    replied =
                        dmReplyEngine.replyToLatestIncomingMessage(
                            characterId = characterId,
                            conversationId = trigger.conversationId,
                            expectedAiAccountId = trigger.aiAccountId
                        )

                    if (replied) repliedAny = true

                } while (replied)

                if (repliedAny) {
                    typingStore.setStatus(trigger.conversationId, trigger.aiAccountId, null)
                }

            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                try {
                    typingStore.setStatus(trigger.conversationId, trigger.aiAccountId, "DM reply failed: ${exception.message ?: exception.javaClass.simpleName}")
                } catch (_: Exception) {
                    // Diagnostics must never kill the reply actor.
                }
            } finally {
                typingWatchdog.cancel()
                try {
                    typingStore.setTyping(
                        conversationId = trigger.conversationId,
                        accountId = trigger.aiAccountId,
                        isTyping = false
                    )
                } catch (_: Exception) {
                    // The typing store expires stale entries automatically.
                }

                val restoreTime = restoreAwayUntil

                if (
                    restoreTime != null &&
                    restoreTime > System.currentTimeMillis()
                ) {
                    try {
                        presenceStore.setAwayUntil(
                            characterId = characterId,
                            untilEpochMillis = restoreTime
                        )
                    } catch (_: Exception) {
                        // Presence restoration must not kill the reply actor.
                    }
                }
            }
        }

        /**
         * Runs one foreground autonomy pass.
         *
         * New-post wake requests are retained by refreshRequests while
         * another cycle is running. A media-post wake also runs the
         * media-specific reaction engine for eligible characters.
         *
         * Incoming human DMs are given priority over ordinary social
         * actions so a foreground pass does not leave them waiting
         * behind repeated feed activity.
         */
        private suspend fun runOneCycle() {
            cycleMutex.withLock {
                try {
                    if (shouldPauseBackgroundWork()) {
                        LiveAutonomyRuntime.updateStatus("Foreground AI task pending — background autonomy paused.")
                        return@withLock
                    }

                    val settings = settingsStore.settings.first()
                    if (!settings.isEnabled) return@withLock

                    val allCharacters =
                        database.characterDao().getAll().first()

                    val readinessByRole =
                        mutableMapOf<ModelRole, AIModelReadiness>()

                    val eligible = mutableListOf<CharacterEntity>()

                    for (character in allCharacters) {
                        if (!character.isActive || character.isPaused) {
                            continue
                        }

                        if (
                            !settingsStore
                                .characterAutonomyEnabled(character.id)
                                .first()
                        ) {
                            continue
                        }

                        val role = modelRoleFor(character)
                        val readiness = readinessByRole[role]
                            ?: AIModelReadiness.inspect(
                                context = appContext,
                                assignmentStore = assignmentStore,
                                role = role
                            ).also { readinessByRole[role] = it }

                        if (readiness !is AIModelReadiness.Ready) {
                            continue
                        }

                        if (
                            presenceStore.refreshPresence(character.id) ==
                            CharacterPresence.OFFLINE
                        ) {
                            continue
                        }

                        eligible.add(character)
                    }

                    if (eligible.isEmpty()) {
                        LiveAutonomyRuntime.updateStatus("No eligible AI characters are currently Active with autonomy and a ready assigned model.")
                        pendingImmediateCycle.set(false)
                        pendingMediaPostReaction.set(false)
                        return@withLock
                    }

                    LiveAutonomyRuntime.updateStatus("Active — Running cycle for ${eligible.size} eligible AI character(s)...")

                    // Finish a bounded Major Character batch first, then
                    // a bounded NPC batch. Each model therefore serves its
                    // characters together instead of swapping for every turn.
                    val majorEligible = eligible.filter { it.isMajorCharacter }
                    val npcEligible = eligible.filterNot { it.isMajorCharacter }
                    val majorCycle = if (majorEligible.size <= 2) {
                        majorEligible
                    } else {
                        val offset = nextCharacterIndex % majorEligible.size
                        nextCharacterIndex = (offset + 2) % majorEligible.size
                        (majorEligible.drop(offset) + majorEligible.take(offset)).take(2)
                    }
                    val npcCycle = if (npcEligible.size <= 2) {
                        npcEligible
                    } else {
                        val offset = nextNpcCharacterIndex % npcEligible.size
                        nextNpcCharacterIndex = (offset + 2) % npcEligible.size
                        (npcEligible.drop(offset) + npcEligible.take(offset)).take(2)
                    }
                    val cycleEligible = majorCycle + npcCycle

                    /*
                     * Process pending human DMs before ordinary actions.
                     * Each character's reply engine searches all of that
                     * character's conversations for unanswered messages.
                     */
                    for (character in cycleEligible) {
                        if (!settingsStore.settings.first().isEnabled) {
                            return@withLock
                        }

                        if (shouldPauseBackgroundWork()) {
                            return@withLock
                        }

                        try {
                            replyPendingMessages(character.id)
                            val nativeStatus = modelSwapper.status.value
                            if (
                                nativeStatus.state == com.socialsim.app.ai.runtime.LlamaRuntimeState.ERROR &&
                                (nativeStatus.message.contains("TIMED_OUT", ignoreCase = true) ||
                                    nativeStatus.message.contains("timed out", ignoreCase = true) ||
                                    nativeStatus.message.contains("deadline", ignoreCase = true))
                            ) {
                                LiveAutonomyRuntime.updateStatus("DM generation timed out; cooling down for 18 seconds.")
                                delay(18_000L)
                                return@withLock
                            }
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (_: Exception) {
                            // A failed reply for one character must not
                            // prevent other characters from being checked.
                        }
                    }

                    /*
                     * A DM may have arrived during the sweep. Let its
                     * dedicated actor finish before starting feed work.
                     */
                    if (shouldPauseBackgroundWork()) {
                        return@withLock
                    }

                    if (!settingsStore.settings.first().isEnabled) {
                        return@withLock
                    }

                    /*
                     * Media-only posts need a dedicated reaction pass.
                     * The normal action engine also sees public posts,
                     * but this pass specifically validates and reacts
                     * to eligible image/video attachments.
                     */
                    if (pendingMediaPostReaction.getAndSet(false)) {
                        for (character in cycleEligible) {
                            if (!settingsStore.settings.first().isEnabled) {
                                return@withLock
                            }

                            if (shouldPauseBackgroundWork()) {
                                pendingMediaPostReaction.set(true)
                                return@withLock
                            }

                            val latestCharacter =
                                database.characterDao()
                                    .getById(character.id)

                            if (
                                latestCharacter == null ||
                                !latestCharacter.isActive ||
                                latestCharacter.isPaused ||
                                !settingsStore
                                    .characterAutonomyEnabled(character.id)
                                    .first()
                            ) {
                                continue
                            }

                            if (
                                presenceStore.refreshPresence(character.id) ==
                                CharacterPresence.OFFLINE
                            ) {
                                continue
                            }

                            try {
                                mediaReactionEngine
                                    .reactToRelevantMediaPost(character.id)
                            } catch (exception: CancellationException) {
                                throw exception
                            } catch (exception: Exception) {
                                LiveAutonomyRuntime.updateStatus(
                                    "${character.displayName}: media reaction failed — ${exception.message ?: exception.javaClass.simpleName}"
                                )
                            }
                        }
                    }

                    if (!settingsStore.settings.first().isEnabled) {
                        return@withLock
                    }

                    if (shouldPauseBackgroundWork()) {
                        return@withLock
                    }

                    /*
                     * Every eligible character receives one turn in this
                     * cycle. Rotating the first character prevents the same
                     * account from always being first when a cycle is interrupted.
                     */
                    val actedCharacters = linkedMapOf<String, CharacterEntity>()

                    for (character in cycleEligible) {
                        if (!settingsStore.settings.first().isEnabled) return@withLock
                        if (shouldPauseBackgroundWork()) return@withLock

                        val latestCharacter = database.characterDao().getById(character.id)
                        if (
                            latestCharacter == null ||
                            !latestCharacter.isActive ||
                            latestCharacter.isPaused ||
                            !settingsStore.characterAutonomyEnabled(character.id).first() ||
                            presenceStore.refreshPresence(character.id) == CharacterPresence.OFFLINE
                        ) continue

                        val latestReadiness = AIModelReadiness.inspectCharacter(
                            context = appContext,
                            assignmentStore = assignmentStore,
                            character = latestCharacter
                        )
                        if (latestReadiness !is AIModelReadiness.Ready) {
                            LiveAutonomyRuntime.updateStatus("${character.displayName}: assigned social model is not ready.")
                            continue
                        }

                        val actionWatchdog = scope.launch {
                            delay(35_000L)
                            LiveAutonomyRuntime.updateStatus(
                                "${character.displayName}: social generation is still running after 35 seconds. The local native model call cannot be force-stopped while it is executing."
                            )
                        }
                        val actionResult = try {
                            actionEngine.performOneAction(character.id).getOrElse { throw it }
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (exception: Exception) {
                            val failureMessage = exception.message ?: exception.javaClass.simpleName
                            LiveAutonomyRuntime.updateStatus("${character.displayName}: action failed — $failureMessage")
                            if (failureMessage.contains("TIMED_OUT", ignoreCase = true) ||
                                failureMessage.contains("timed out", ignoreCase = true) ||
                                failureMessage.contains("deadline", ignoreCase = true)
                            ) {
                                LiveAutonomyRuntime.updateStatus("${character.displayName}: generation timed out; cooling down for 18 seconds.")
                                delay(18_000L)
                                return@withLock
                            }
                            continue
                        } finally {
                            actionWatchdog.cancel()
                        }

                        if (actionResult.performed) {
                            actedCharacters[character.id] = character
                            LiveAutonomyRuntime.updateStatus("${character.displayName}: ${actionResult.actionType} completed — ${actionResult.detail}")
                            if (
                                actionResult.shouldNotifyUser &&
                                actionResult.actionType == "COMMENT"
                            ) {
                                try {
                                    SocialNotificationManager.notifyCharacterActivity(
                                        characterName = character.displayName,
                                        activityType = actionResult.actionType,
                                        detail = actionResult.detail,
                                        notificationKey = "${character.id}_${System.currentTimeMillis()}"
                                    )
                                } catch (_: Exception) {
                                    // Notifications are supplementary to the feed action.
                                }
                            }
                        } else {
                            LiveAutonomyRuntime.updateStatus("${character.displayName}: ${actionResult.detail}")
                        }
                    }

                    /*
                     * Reply to any newly pending messages for characters
                     * that completed a social action, then mark them Away.
                     */
                    for (character in actedCharacters.values) {
                        if (shouldPauseBackgroundWork() || !settingsStore.settings.first().isEnabled) {
                            return@withLock
                        }
                        try {
                            replyPendingMessages(character.id)
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (exception: Exception) {
                            LiveAutonomyRuntime.updateStatus("${character.displayName}: DM check failed — ${exception.message ?: exception.javaClass.simpleName}")
                        }
                        try {
                            presenceStore.setAwayUntil(
                                characterId = character.id,
                                untilEpochMillis = System.currentTimeMillis() + 2L * 60_000L
                            )
                        } catch (_: Exception) {
                            // Presence is independent of the completed feed action.
                        }
                    }

                    pendingImmediateCycle.set(false)

                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    LiveAutonomyRuntime.updateStatus("Autonomy cycle failed: ${exception.message ?: exception.javaClass.simpleName}")
                }
            }
        }
                private suspend fun replyPendingMessages(
            characterId: String
        ) {
            if (shouldPauseBackgroundWork()) {
                return
            }

            val snapshot =
                presenceStore.observeSnapshot(characterId).first()

            if (snapshot.presence == CharacterPresence.OFFLINE) {
                return
            }

            val restoreTime =
                if (
                    snapshot.presence == CharacterPresence.AWAY
                ) {
                    snapshot.awayUntil
                } else {
                    null
                }

            if (restoreTime != null) {
                presenceStore.clearAway(characterId)
            }

            try {
                if (
                    presenceStore.refreshPresence(characterId) ==
                    CharacterPresence.OFFLINE
                ) {
                    return
                }

                if (settingsStore.settings.first().isEnabled) {
                    dmReplyEngine.replyToLatestIncomingMessage(characterId)
                }

            } finally {
                if (
                    restoreTime != null &&
                    restoreTime > System.currentTimeMillis()
                ) {
                    presenceStore.setAwayUntil(
                        characterId = characterId,
                        untilEpochMillis = restoreTime
                    )
                }
            }
        }

        private fun chooseCharacter(
            characters: List<CharacterEntity>
        ): CharacterEntity? {
            if (characters.isEmpty()) return null

            val weighted = characters.map { character ->
                character to postingFrequencyWeight(character)
            }

            val totalWeight = weighted.sumOf { it.second }
            if (totalWeight <= 0) return characters.random()

            var selected = Random.nextInt(totalWeight)

            for ((character, weight) in weighted) {
                selected -= weight
                if (selected < 0) return character
            }

            return characters.last()
        }

        /**
         * Profile-derived weights create natural variation without
         * adding manual posting schedules or database fields.
         */
        private fun postingFrequencyWeight(
            character: CharacterEntity
        ): Int {
            val profile = listOf(
                character.personality,
                character.bio,
                character.background,
                character.additionalTraits,
                character.likes
            ).joinToString(" ").lowercase()

            val frequentSignals = listOf(
                "extrovert",
                "outgoing",
                "chatty",
                "social butterfly",
                "influencer",
                "content creator",
                "blogger",
                "streamer",
                "posts often",
                "active online"
            )

            val casualSignals = listOf(
                "introvert",
                "reserved",
                "quiet",
                "private",
                "occasional poster",
                "casual user",
                "low-key",
                "not very active online"
            )

            return when {
                frequentSignals.any(profile::contains) -> 4
                casualSignals.any(profile::contains) -> 1
                character.isMajorCharacter -> 2
                else -> 1
            }
        }

        private fun modelRoleFor(
            character: CharacterEntity
        ): ModelRole {
            return if (character.isMajorCharacter) {
                ModelRole.MAJOR_SOCIAL
            } else {
                ModelRole.NPC_SOCIAL
            }
        }
    }
}
