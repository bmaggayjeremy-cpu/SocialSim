package com.socialsim.app.ai.autonomy

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.socialsim.app.ai.AIModelReadiness
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.AutonomySettingsStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.DirectMessageTypingStore
import com.socialsim.app.data.repository.RelationshipMetricsStore
import com.socialsim.app.data.repository.PostBookmarkStore
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.notifications.SocialNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Executes bounded autonomous AI actions.
 *
 * Includes:
 * - Personalized autonomous social actions.
 * - Autonomous direct-message text replies.
 * - Direct-message emoji reactions.
 * - Media-aware comments using photo/video metadata and captions.
 * - Fictional character presence checks.
 * - Temporary Away presence after successful autonomous activity.
 *
 * Sleeping characters are excluded from ordinary autonomous
 * activity. Their presence is refreshed before eligibility checks
 * and again immediately before generation.
 *
 * Scheduled cycles use the catch-up simulator and advance their
 * checkpoint only after a successful cycle.
 *
 * Manual cycles use the configured action limit, do not simulate
 * missed time, and never advance the scheduled catch-up checkpoint.
 *
 * All cycles share one process-wide mutex so manual and scheduled
 * work cannot run simultaneously.
 */
class AutonomyWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {

        /**
         * Set this input to true when requesting an immediate
         * user-triggered autonomy cycle.
         */
        const val INPUT_MANUAL_CYCLE = "manual_cycle"

        /**
         * Serializes all autonomy workers in this app process.
         *
         * This prevents a manual cycle and a scheduled cycle from
         * competing for the same characters or model runtime.
         */
        private val cycleMutex = Mutex()

        /**
         * Keep a character Away briefly after successfully
         * completing an autonomous social activity.
         *
         * This is separate from the five-minute Wake Up transition.
         */
        private const val AUTONOMOUS_ACTIVITY_AWAY_MINUTES = 2L
    }

    override suspend fun doWork(): Result {
        return cycleMutex.withLock {
            runCycle()
        }
    }

    private suspend fun runCycle(): Result {

        val context = applicationContext

        val manualCycle =
            inputData.getBoolean(INPUT_MANUAL_CYCLE, false)

        val settingsStore =
            AutonomySettingsStore(context)

        val catchUpSimulator =
            CatchUpSimulator(context)

        val presenceStore =
            CharacterPresenceStore(context)

        val typingStore =
            DirectMessageTypingStore(context)

        val relationshipMetricsStore =
            RelationshipMetricsStore(context)

        var modelSwapper: LlamaModelSwapper? = null

        try {

            // -------------------------------------------------
            // 1. GLOBAL PAUSE CHECK
            // -------------------------------------------------

            var settings =
                settingsStore.settings.first()

            if (!settings.isEnabled) {

                catchUpSimulator.resetCheckpoint()

                return Result.success(
                    workDataOf(
                        "autonomy_enabled" to false,
                        "manual_cycle" to manualCycle,
                        "actions_attempted" to 0,
                        "actions_succeeded" to 0,
                        "dm_replies_saved" to 0,
                        "dm_reactions_saved" to 0,
                        "media_reactions_saved" to 0,
                        "checkpoint_advanced" to false
                    )
                )
            }

            val database =
                AppDatabase.getDatabase(context)

            // -------------------------------------------------
            // 2. FIND ELIGIBLE CHARACTERS
            // -------------------------------------------------

            val characters =
                database.characterDao()
                    .getAll()
                    .first()

            val assignmentStore =
                ModelAssignmentStore(context)

            val readinessErrors =
                mutableListOf<String>()

            val eligibleCharacterIds =
                mutableListOf<String>()

            for (character in characters) {

                if (!character.isActive) continue
                if (character.isPaused) continue

                val characterEnabled =
                    settingsStore
                        .characterAutonomyEnabled(character.id)
                        .first()

                if (!characterEnabled) continue

                val readiness = AIModelReadiness.inspectCharacter(
                    context = context,
                    assignmentStore = assignmentStore,
                    character = character
                )

                if (readiness !is AIModelReadiness.Ready) {
                    if (readiness is AIModelReadiness.NotConnected) {
                        readinessErrors.add(
                            "${character.displayName}: ${readiness.reason}"
                        )
                    }
                    continue
                }

                /*
                 * Refresh the character's current presence before
                 * including them in an ordinary autonomy cycle.
                 *
                 * Sleeping characters are Offline and must not
                 * receive ordinary autonomous actions.
                 *
                 * Away is not treated as sleeping. Its immediate
                 * DM reply behavior is handled by the reply engine.
                 */
                val currentPresence =
                    presenceStore.refreshPresence(character.id)

                if (currentPresence == CharacterPresence.OFFLINE) {
                    continue
                }

                eligibleCharacterIds.add(character.id)
            }

            // -------------------------------------------------
            // 3. CREATE SCHEDULED CATCH-UP PLAN OR MANUAL BUDGET
            // -------------------------------------------------

            /*
             * A manual cycle runs immediately using the user's
             * configured maximum action count. It does not use
             * elapsed-time simulation or modify the catch-up
             * checkpoint.
             */
            val catchUpPlan =
                if (manualCycle) {
                    null
                } else {
                    catchUpSimulator.createPlan(
                        settings = settings,
                        eligibleCharacterCount =
                            eligibleCharacterIds.size
                    )
                }

            val actionBudget =
                if (manualCycle) {
                    settings.maxActionsPerCycle.coerceAtLeast(0)
                } else {
                    catchUpPlan?.actionBudget ?: 0
                }

            val shouldRun =
                if (manualCycle) {
                    actionBudget > 0
                } else {
                    catchUpPlan?.shouldSimulate == true &&
                        actionBudget > 0
                }

            if (
                !shouldRun ||
                eligibleCharacterIds.isEmpty()
            ) {
                return Result.success(
                    workDataOf(
                        "autonomy_enabled" to true,
                        "manual_cycle" to manualCycle,
                        "eligible_character_count" to
                            eligibleCharacterIds.size,
                        "catch_up_simulated" to
                            (catchUpPlan?.shouldSimulate ?: false),
                        "catch_up_elapsed_ms" to
                            (catchUpPlan?.elapsedMillis ?: 0L),
                        "catch_up_simulated_ms" to
                            (catchUpPlan?.simulatedMillis ?: 0L),
                        "catch_up_skipped_ms" to
                            (catchUpPlan?.skippedMillis ?: 0L),
                        "catch_up_action_budget" to actionBudget,
                        "actions_attempted" to 0,
                        "actions_succeeded" to 0,
                        "dm_replies_saved" to 0,
                        "dm_reactions_saved" to 0,
                        "media_reactions_saved" to 0,
                        "checkpoint_advanced" to false,
                        "readiness_errors" to readinessErrors
                            .distinct()
                            .take(8)
                            .joinToString("\n")
                            .take(3000)
                    )
                )
            }

            // -------------------------------------------------
            // 4. CREATE SHARED MODEL ENGINES
            // -------------------------------------------------

            modelSwapper =
                LlamaModelSwapper(
                    context = context,
                    assignmentStore = assignmentStore
                )

            val actionEngine =
                AutonomousAIActionEngine(
                    database = database,
                    modelSwapper = modelSwapper,
                    relationshipMetricsStore =
                        relationshipMetricsStore,
                    bookmarkStore = PostBookmarkStore(context),
                    postViewStore = PostViewStore(context)
                )

            val dmReplyEngine =
                DirectMessageAIReplyEngine(
                    database = database,
                    modelSwapper = modelSwapper,
                    presenceStore = presenceStore,
                    typingStore = typingStore
                )

            val dmReactionEngine =
                DirectMessageAIReactionEngine(
                    database = database,
                    modelSwapper = modelSwapper
                )

            val mediaReactionEngine =
                MediaAwarePostReactionEngine(
                    database = database,
                    modelSwapper = modelSwapper,
                    postViewStore = PostViewStore(context)
                )

            // -------------------------------------------------
            // 5. EXECUTE THE ACTION BUDGET
            // -------------------------------------------------

            var actionsAttempted = 0
            var actionsSucceeded = 0
            var dmRepliesSaved = 0
            var dmReactionsSaved = 0
            var mediaReactionsSaved = 0

            for (index in 0 until actionBudget) {

                // Recheck global pause before every action.
                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "manual_cycle" to manualCycle,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_replies_saved" to dmRepliesSaved,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                /*
                 * Round-robin distribution prevents one character
                 * from monopolizing the entire action budget.
                 */
                val characterId =
                    eligibleCharacterIds[
                        index % eligibleCharacterIds.size
                    ]

                val character =
                    database.characterDao()
                        .getById(characterId)
                        ?: continue

                if (!character.isActive || character.isPaused) {
                    continue
                }

                val characterEnabled =
                    settingsStore
                        .characterAutonomyEnabled(characterId)
                        .first()

                if (!characterEnabled) {
                    continue
                }

                /*
                 * Refresh presence immediately before generation.
                 *
                 * A character may have entered their sleep schedule
                 * after the initial eligibility check.
                 */
                val presenceBeforeAction =
                    presenceStore.refreshPresence(characterId)

                if (presenceBeforeAction == CharacterPresence.OFFLINE) {
                    continue
                }

                // Recheck global pause immediately before generation.
                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "manual_cycle" to manualCycle,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_replies_saved" to dmRepliesSaved,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                actionsAttempted++

                // -------------------------------------------------
                // 5A. NORMAL AUTONOMOUS SOCIAL ACTION
                // -------------------------------------------------

                val actionResult =
                    actionEngine.performOneAction(characterId)
                        .getOrElse { exception ->
                            throw exception
                        }

                if (actionResult.performed) {
                    actionsSucceeded++

                    /*
                     * A successfully completed autonomous activity
                     * makes the character temporarily Away.
                     *
                     * CharacterPresenceStore preserves sleep
                     * schedule priority, so a sleeping character
                     * remains Offline rather than being overwritten.
                     */
                    presenceStore.setAwayUntil(
                        characterId = characterId,
                        untilEpochMillis =
                            System.currentTimeMillis() +
                                AUTONOMOUS_ACTIVITY_AWAY_MINUTES *
                                60_000L
                    )
                }

                // -------------------------------------------------
                // 5B. RECHECK GLOBAL AND CHARACTER AUTONOMY
                // -------------------------------------------------

                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "manual_cycle" to manualCycle,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_replies_saved" to dmRepliesSaved,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                var latestCharacter =
                    database.characterDao()
                        .getById(characterId)

                var characterAutonomyEnabled =
                    latestCharacter != null &&
                        latestCharacter.isActive &&
                        !latestCharacter.isPaused &&
                        settingsStore
                            .characterAutonomyEnabled(characterId)
                            .first()

                // -------------------------------------------------
                // 5C. AUTONOMOUS DIRECT-MESSAGE TEXT REPLY
                // -------------------------------------------------

                /*
                 * The reply engine receives this same presence store
                 * and performs its own presence check. This allows it
                 * to leave incoming messages pending while the
                 * character is Away or Offline.
                 */
                if (characterAutonomyEnabled) {

                    try {

                        val replySaved =
                            dmReplyEngine.replyToLatestIncomingMessage(
                                characterId
                            )

                        if (replySaved) {
                            dmRepliesSaved++
                        }

                    } catch (exception: CancellationException) {
                        throw exception

                    } catch (_: Exception) {
                        /*
                         * A DM reply failure does not invalidate
                         * the character's normal social action.
                         * A later cycle can try again.
                         */
                    }
                }

                // -------------------------------------------------
                // 5D. RECHECK BEFORE DIRECT-MESSAGE REACTION
                // -------------------------------------------------

                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "manual_cycle" to manualCycle,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_replies_saved" to dmRepliesSaved,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                latestCharacter =
                    database.characterDao()
                        .getById(characterId)

                characterAutonomyEnabled =
                    latestCharacter != null &&
                        latestCharacter.isActive &&
                        !latestCharacter.isPaused &&
                        settingsStore
                            .characterAutonomyEnabled(characterId)
                            .first()

                // -------------------------------------------------
                // 5E. DIRECT-MESSAGE EMOJI REACTION
                // -------------------------------------------------

                if (characterAutonomyEnabled) {

                    try {

                        val reactionSaved =
                            dmReactionEngine.reactToLatestIncomingMessage(
                                characterId
                            )

                        if (reactionSaved) {
                            dmReactionsSaved++
                        }

                    } catch (exception: CancellationException) {
                        throw exception

                    } catch (_: Exception) {
                        /*
                         * A DM reaction failure does not invalidate
                         * the character's completed social action.
                         */
                    }
                }

                // -------------------------------------------------
                // 5F. RECHECK BEFORE MEDIA-AWARE POST REACTION
                // -------------------------------------------------

                val mediaSettings =
                    settingsStore.settings.first()

                if (!mediaSettings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "manual_cycle" to manualCycle,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_replies_saved" to dmRepliesSaved,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                val mediaCharacter =
                    database.characterDao()
                        .getById(characterId)

                val mediaAutonomyEnabled =
                    mediaCharacter != null &&
                        mediaCharacter.isActive &&
                        !mediaCharacter.isPaused &&
                        settingsStore
                            .characterAutonomyEnabled(characterId)
                            .first()

                // -------------------------------------------------
                // 5G. MEDIA-AWARE POST REACTION
                // -------------------------------------------------

                if (mediaAutonomyEnabled) {

                    try {

                        val mediaReactionSaved =
                            mediaReactionEngine.reactToRelevantMediaPost(
                                characterId
                            )

                        if (mediaReactionSaved) {
                            mediaReactionsSaved++
                        }

                    } catch (exception: CancellationException) {
                        throw exception

                    } catch (_: Exception) {
                        /*
                         * A media reaction failure does not invalidate
                         * an otherwise successful autonomy action.
                         * A later cycle can try again.
                         */
                    }
                }

                // -------------------------------------------------
                // 5H. NOTIFY ABOUT NORMAL AUTONOMOUS ACTIVITY
                // -------------------------------------------------

                if (
                    actionResult.performed &&
                    (
                        actionResult.actionType == "POST" ||
                            actionResult.actionType == "COMMENT"
                        )
                ) {
                    SocialNotificationManager.notifyCharacterActivity(
                        characterName = character.displayName,
                        activityType = actionResult.actionType,
                        detail = actionResult.detail,
                        notificationKey =
                            "${characterId}_${System.currentTimeMillis()}"
                    )
                }
            }

            // -------------------------------------------------
            // 6. FINAL GLOBAL PAUSE CHECK
            // -------------------------------------------------

            settings =
                settingsStore.settings.first()

            if (!settings.isEnabled) {

                catchUpSimulator.resetCheckpoint()

                return Result.success(
                    workDataOf(
                        "autonomy_enabled" to false,
                        "manual_cycle" to manualCycle,
                        "actions_attempted" to actionsAttempted,
                        "actions_succeeded" to actionsSucceeded,
                        "dm_replies_saved" to dmRepliesSaved,
                        "dm_reactions_saved" to dmReactionsSaved,
                        "media_reactions_saved" to mediaReactionsSaved,
                        "checkpoint_advanced" to false
                    )
                )
            }

            // -------------------------------------------------
            // 7. COMMIT SCHEDULED CATCH-UP CHECKPOINT
            // -------------------------------------------------

            /*
             * Manual cycles intentionally do not call completeCycle().
             * Only a successful scheduled cycle may advance the
             * scheduled catch-up checkpoint.
             */
            if (!manualCycle && actionsAttempted > 0) {
                catchUpSimulator.completeCycle()
            }

            return Result.success(
                workDataOf(
                    "autonomy_enabled" to true,
                    "manual_cycle" to manualCycle,
                    "eligible_character_count" to
                        eligibleCharacterIds.size,
                    "catch_up_simulated" to
                        (catchUpPlan?.shouldSimulate ?: false),
                    "catch_up_elapsed_ms" to
                        (catchUpPlan?.elapsedMillis ?: 0L),
                    "catch_up_simulated_ms" to
                        (catchUpPlan?.simulatedMillis ?: 0L),
                    "catch_up_skipped_ms" to
                        (catchUpPlan?.skippedMillis ?: 0L),
                    "catch_up_action_budget" to actionBudget,
                    "actions_attempted" to actionsAttempted,
                    "actions_succeeded" to actionsSucceeded,
                    "dm_replies_saved" to dmRepliesSaved,
                    "dm_reactions_saved" to dmReactionsSaved,
                    "media_reactions_saved" to mediaReactionsSaved,
                    "checkpoint_advanced" to
                        (!manualCycle && actionsAttempted > 0)
                )
            )

        } catch (exception: CancellationException) {

            // WorkManager cancellation must remain cancellation.
            // Do not advance the scheduled checkpoint.
            throw exception

        } catch (_: Exception) {

            // A failed normal action leaves the previous scheduled
            // checkpoint intact so WorkManager can retry the cycle.
            return Result.retry()

        } finally {

            /*
             * Release the active model when this worker finishes.
             * LlamaModelSwapper's shared process-wide lock protects
             * model unloading from overlapping generation requests.
             */
            try {
                modelSwapper?.shutdown()
            } catch (_: Exception) {
                // Cleanup failure must not alter the action result.
            }
        }
    }
}
