
package com.socialsim.app.ai.autonomy

import androidx.room.withTransaction
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.prompt.CharacterPromptMessage
import com.socialsim.app.ai.runtime.LlamaGenerationPriority
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.DirectMessageTypingStore
import com.socialsim.app.data.repository.MemoryRepository
import com.socialsim.app.notifications.SocialNotificationManager
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

class DirectMessageAIReplyEngine(
    private val database: AppDatabase,
    private val modelSwapper: LlamaModelSwapper,
    private val presenceStore: CharacterPresenceStore,
    private val typingStore: DirectMessageTypingStore
) {

    companion object {
        private const val MAX_RECENT_MESSAGES = 10
        private const val MAX_PROMPT_CHARACTERS = 1800
        private const val MAX_GENERATION_TOKENS = 120
        private const val MODEL_CONTEXT_SIZE = 1536
        private const val GENERATION_TIMEOUT_MILLIS = 100_000L
        private const val MAX_REPLY_LENGTH = 900

        /*
         * Internal REACTION records use this marker to remember
         * which incoming message has already received an AI reply.
         *
         * The marker is not a visible chat message and does not
         * require a database schema change.
         */
        private const val REPLY_MARKER =
            "SOCIALSIM_AI_REPLY_SENT_V1:"
    }

    private data class IncomingCandidate(
        val conversationId: String,
        val aiAccountId: String,
        val message: DirectMessageEntity
    )

    private val characterDao = database.characterDao()
    private val accountDao = database.accountDao()
    private val linkDao = database.characterAccountLinkDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()

    private val memoryManager = CharacterMemoryManager(
        MemoryRepository(
            memoryDao = database.memoryDao(),
            characterDao = characterDao
        )
    )

    private val promptBuilder = CharacterPromptBuilder(
        characterDao = characterDao,
        relationshipDao = database.relationshipDao(),
        memoryManager = memoryManager
    )

    /**
     * Finds the newest unanswered incoming human TEXT message
     * for this character and generates one ordinary text reply.
     *
     * Returns true only when a reply and its duplicate-prevention
     * marker have both been saved successfully.
     *
     * Returns false when there is nothing to answer or when a
     * usable reply cannot be generated.
     */
    suspend fun replyToLatestIncomingMessage(
        characterId: String,
        conversationId: String? = null,
        expectedAiAccountId: String? = null
    ): Boolean {

        if (characterId.isBlank()) {
            return false
        }

        // Away and Offline characters leave incoming messages pending.
        if (!isAvailableToReply(characterId)) {
            return false
        }

        val character = characterDao.getById(characterId)
            ?: return false

        if (!character.isActive || character.isPaused) {
            return false
        }

        val link = linkDao.getByCharacterId(characterId)
            ?: return false

        if (expectedAiAccountId != null && link.accountId != expectedAiAccountId) {
            val targetConversation = conversationId ?: return false
            typingStore.setStatus(targetConversation, expectedAiAccountId, "This conversation is linked to a different AI account.")
            return false
        }

        val aiAccount = accountDao.getById(link.accountId)
            ?: return false

        if (
            !aiAccount.isActive ||
            !aiAccount.accountType.equals(
                "AI",
                ignoreCase = true
            )
        ) {
            return false
        }

        /*
         * Find conversations in which this character's AI account
         * participates.
         */
        val memberships = participantDao
            .getForAccount(aiAccount.id)
            .first()

        val conversationIds = memberships
            .map { it.conversationId }
            .toSet()

        if (conversationIds.isEmpty()) {
            return false
        }

        val conversations = conversationDao
            .getAll()
            .first()
            .filter { conversation ->
                (conversationId == null || conversation.id == conversationId) &&
                    conversation.id in conversationIds &&
                    conversation.conversationType.equals(
                        "DIRECT",
                        ignoreCase = true
                    )
            }
            .sortedByDescending {
                it.updatedAt
            }

        var newestCandidate: IncomingCandidate? = null

        /*
         * Find the newest eligible incoming human message across
         * all direct conversations belonging to this character.
         */
        for (conversation in conversations) {

            val participants = participantDao
                .getParticipants(conversation.id)
                .first()

            if (
                participants.none {
                    it.accountId == aiAccount.id
                }
            ) {
                continue
            }

            /*
             * Only Main and Alt accounts are considered human
             * message senders for autonomous replies.
             */
            val humanParticipants = participants.filter { participant ->

                if (participant.accountId == aiAccount.id) {
                    return@filter false
                }

                val account = accountDao.getById(
                    participant.accountId
                ) ?: return@filter false

                val accountType = account.accountType
                    .trim()
                    .uppercase(Locale.ROOT)

                account.isActive &&
                    accountType in setOf("MAIN", "ALT")
            }

            if (humanParticipants.isEmpty()) {
                continue
            }

            val humanAccountIds = humanParticipants
                .map { it.accountId }
                .toSet()

            val messages = messageDao
                .getMessages(conversation.id)
                .first()
                .filter {
                    !it.isDeleted
                }
                .sortedByDescending {
                    it.sentAt
                }

            for (message in messages) {

                if (
                    !message.messageType.equals(
                        "TEXT",
                        ignoreCase = true
                    )
                ) {
                    continue
                }

                if (message.senderAccountId !in humanAccountIds) {
                    continue
                }

                if (message.content.isBlank()) {
                    continue
                }

                if (
                    hasAlreadyReceivedReply(
                        messages = messages,
                        aiAccountId = aiAccount.id,
                        targetMessageId = message.id
                    )
                ) {
                    continue
                }

                val current = newestCandidate

                if (
                    current == null ||
                    message.sentAt > current.message.sentAt
                ) {
                    newestCandidate = IncomingCandidate(
                        conversationId = conversation.id,
                        aiAccountId = aiAccount.id,
                        message = message
                    )
                }

                /*
                 * Messages are sorted newest-first, so the first
                 * eligible message is the newest for this conversation.
                 */
                break
            }
        }

        val candidate = newestCandidate ?: run {
            if (conversationId != null) typingStore.setStatus(conversationId, aiAccount.id, "No unanswered message was found for this AI account. Check the conversation participants and account link.")
            return false
        }

        /*
         * Recheck character and AI account state before generating.
         */
        val latestCharacter = characterDao.getById(characterId)
            ?: return false

        if (
            !latestCharacter.isActive ||
            latestCharacter.isPaused
        ) {
            return false
        }

        val latestAiAccount = accountDao.getById(
            candidate.aiAccountId
        ) ?: return false

        if (
            !latestAiAccount.isActive ||
            !latestAiAccount.accountType.equals(
                "AI",
                ignoreCase = true
            )
        ) {
            return false
        }

        /*
         * Major characters and NPCs use their separate Social AI roles.
         */
        val role = if (latestCharacter.isMajorCharacter) {
            ModelRole.MAJOR_SOCIAL
        } else {
            ModelRole.NPC_SOCIAL
        }

        /*
         * Load recent ordinary text messages before the incoming
         * message. Reactions, invitations, deleted messages, and
         * other special message types are excluded.
         */
        val conversationMessages = messageDao
            .getMessages(candidate.conversationId)
            .first()
            .filter { message ->

                !message.isDeleted &&
                    message.messageType.equals(
                        "TEXT",
                        ignoreCase = true
                    ) &&
                    message.sentAt < candidate.message.sentAt
            }
            .sortedBy {
                it.sentAt
            }
            .takeLast(MAX_RECENT_MESSAGES)

        val senderAccount = accountDao.getById(
            candidate.message.senderAccountId
        ) ?: return false

        // Keep prior user messages and every bubble from the previous
        // assistant turn together, in exact chronological order.
        val boundedPrompt = buildString {
            append("You are ").append(latestCharacter.displayName.take(24)).append(". ")
            append("Personality: ").append(latestCharacter.personality.take(90)).append(". ")
            append("You are casually texting with ").append(senderAccount.displayName.take(24)).append(".\n")
            append("Conversation so far (oldest to newest):\n")
            for (message in conversationMessages) {
                val speaker = if (message.senderAccountId == candidate.aiAccountId) {
                    latestCharacter.displayName
                } else {
                    accountDao.getById(message.senderAccountId)?.displayName
                        ?.takeIf { it.isNotBlank() }
                        ?: senderAccount.displayName
                }
                append(speaker.take(24)).append(": ")
                    .append(message.content.take(105)).append("\n")
            }
            append(senderAccount.displayName.take(24)).append(": ")
                .append(candidate.message.content.take(180)).append("\n")
            append("Reply to the latest message only, remembering the full exchange above. ")
            append("Understand casual greetings and texting styles such as heyy, sup, and yo naturally; ")
            append("minor typos are not a problem. Only ask what they mean if the message is genuinely unreadable. ")
            append("Keep it warm, grounded, brief, and true to your personality. ")
            append("Default to exactly ONE natural bubble for simple greetings, acknowledgements, and short messages. ")
            append("Use a second bubble only when it adds a genuinely new thought that cannot fit naturally in the first. Never send a third bubble unless the user clearly needs a multi-part answer. ")
            append("Never repeat a greeting, question, or idea. Do not append stray one-word greetings or sign-offs. ")
            append("If two bubbles are used, they must read as one connected train of thought, not separate replies. Separate them with |||. Output only message text and separators. ")
            append("No asterisk actions, stage directions, narration, or signatures. ")
            append("Never mention AI, bots, acting, roleplay, or being in character.")
        }.take(MAX_PROMPT_CHARACTERS)

        /*
         * Presence may have changed while the prompt was being prepared.
         * Do not generate an immediate reply unless the character is Active.
         */
        if (!isAvailableToReply(characterId)) {
            return false
        }

        /*
         * Mark this AI account as typing only while the local model
         * is actually generating its direct-message reply.
         *
         * The indicator is cleared in finally, including when
         * generation fails or the coroutine is cancelled.
         */
        try {
            typingStore.setTyping(
                conversationId = candidate.conversationId,
                accountId = candidate.aiAccountId,
                isTyping = true
            )
        } catch (_: Exception) {
            // Typing indicator storage must never block message generation.
        }

        val generated = try {
            typingStore.setStatus(
                candidate.conversationId,
                candidate.aiAccountId,
                "Loading the assigned local model and generating a short reply..."
            )

            /*
             * DM generation bypasses this swapper instance's normal FIFO
             * queue and enters the process-wide priority admission gate.
             * This lets a human message move ahead of queued autonomy work
             * without ever bypassing the shared native model mutex.
             *
             * The timeout bounds the coroutine's wait. It cannot forcibly
             * terminate a synchronous llama.cpp native call already running;
             * that call must return before the shared native lock is released.
             */
            val result = withTimeoutOrNull(GENERATION_TIMEOUT_MILLIS) {
                modelSwapper.generate(
                    role = role,
                    prompt = boundedPrompt,
                    maxTokens = MAX_GENERATION_TOKENS,
                    contextSize = MODEL_CONTEXT_SIZE,
                    priority = LlamaGenerationPriority.DIRECT_MESSAGE
                ).getOrThrow()
            }
            if (result == null) {
                typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "Reply generation exceeded 100 seconds. The native model call may still be finishing.")
                return false
            }
            result
        } catch (exception: kotlinx.coroutines.CancellationException) {
            throw exception
        } catch (exception: Exception) {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "Model generation failed: ${exception.message ?: exception.javaClass.simpleName}")
            return false
        } finally {

            try {
                typingStore.setTyping(
                    conversationId = candidate.conversationId,
                    accountId = candidate.aiAccountId,
                    isTyping = false
                )
            } catch (_: Exception) {
                // Expiration in the typing store handles interrupted cleanup.
            }
        }

        val replyBubbles = cleanReplyBubbles(
            generatedText = generated,
            incomingMessage = candidate.message.content
        ) ?: run {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "The model returned empty or unusable reply text.")
            return false
        }

        // If presence changed during generation, keep the incoming
        // message pending rather than saving a reply or reply marker.
        if (!isAvailableToReply(characterId)) {
            return false
        }

        /*
         * Recheck the character after generation. A character may
         * have been paused or deactivated while the model was running.
         */
        val finalCharacter = characterDao.getById(characterId)
            ?: return false

        if (
            !finalCharacter.isActive ||
            finalCharacter.isPaused
        ) {
            return false
        }

        val finalAiAccount = accountDao.getById(
            candidate.aiAccountId
        ) ?: return false

        if (!finalAiAccount.isActive) {
            return false
        }

        /*
         * Re-read the conversation messages immediately before saving.
         * This prevents a duplicate reply if another action has already
         * handled this incoming message while generation was running.
         */
        val latestMessages = messageDao
            .getMessages(candidate.conversationId)
            .first()
            .filter {
                !it.isDeleted
            }

        if (
            hasAlreadyReceivedReply(
                messages = latestMessages,
                aiAccountId = candidate.aiAccountId,
                targetMessageId = candidate.message.id
            )
        ) {
            return false
        }

        /*
         * Save each visible TEXT bubble in order, then write the internal
         * duplicate-prevention marker. The marker uses the existing REACTION
         * message type; no Room entity, DAO, migration, or version change
         * is needed.
         */
        val replySaved = try {
            try {
                typingStore.setTyping(
                    conversationId = candidate.conversationId,
                    accountId = candidate.aiAccountId,
                    isTyping = true
                )
            } catch (_: Exception) {
                // Bubble delivery must continue even if the typing indicator is unavailable.
            }

            /*
             * Save bubbles in order, with a short human-like pause between them.
             * NonCancellable keeps a multi-bubble reply from being cut in half
             * if the foreground cycle is interrupted after delivery begins.
             */
            withContext(NonCancellable) {
                val firstBubbleSaved = database.withTransaction {
                    val transactionMessages = messageDao
                        .getMessages(candidate.conversationId)
                        .first()
                        .filter { !it.isDeleted }

                    if (
                        hasAlreadyReceivedReply(
                            messages = transactionMessages,
                            aiAccountId = candidate.aiAccountId,
                            targetMessageId = candidate.message.id
                        )
                    ) {
                        return@withTransaction false
                    }

                    val currentConversation = conversationDao
                        .getById(candidate.conversationId)
                        ?: return@withTransaction false

                    messageDao.insert(
                        DirectMessageEntity(
                            conversationId = candidate.conversationId,
                            senderAccountId = candidate.aiAccountId,
                            content = replyBubbles.first(),
                            messageType = "TEXT"
                        )
                    )
                    conversationDao.update(
                        currentConversation.copy(updatedAt = System.currentTimeMillis())
                    )
                    true
                }

                if (!firstBubbleSaved) {
                    false
                } else {
                    var allBubblesSaved = true

                    for (bubble in replyBubbles.drop(1)) {
                        delay(kotlin.random.Random.nextLong(500L, 1_501L))

                        val bubbleSaved = database.withTransaction {
                            val currentConversation = conversationDao
                                .getById(candidate.conversationId)
                                ?: return@withTransaction false

                            messageDao.insert(
                                DirectMessageEntity(
                                    conversationId = candidate.conversationId,
                                    senderAccountId = candidate.aiAccountId,
                                    content = bubble,
                                    messageType = "TEXT"
                                )
                            )
                            conversationDao.update(
                                currentConversation.copy(updatedAt = System.currentTimeMillis())
                            )
                            true
                        }

                        if (!bubbleSaved) {
                            allBubblesSaved = false
                            break
                        }
                    }

                    if (!allBubblesSaved) {
                        false
                    } else {
                        database.withTransaction {
                            val currentConversation = conversationDao
                                .getById(candidate.conversationId)
                                ?: return@withTransaction false

                            messageDao.insert(
                                DirectMessageEntity(
                                    conversationId = candidate.conversationId,
                                    senderAccountId = candidate.aiAccountId,
                                    content = "$REPLY_MARKER${candidate.message.id}",
                                    messageType = "REACTION"
                                )
                            )
                            conversationDao.update(
                                currentConversation.copy(updatedAt = System.currentTimeMillis())
                            )
                            true
                        }
                    }
                }
            }
        } catch (exception: Exception) {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "Could not save the generated reply: ${exception.message ?: exception.javaClass.simpleName}")
            false
        } finally {
            try {
                typingStore.setTyping(
                    conversationId = candidate.conversationId,
                    accountId = candidate.aiAccountId,
                    isTyping = false
                )
            } catch (_: Exception) {
                // The typing store expires stale entries automatically.
            }
        }

        if (replySaved) {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, null)
            SocialNotificationManager.notifyIncomingMessage(
                senderName = latestCharacter.displayName,
                messagePreview = replyBubbles.joinToString(" ").take(180),
                notificationKey = "ai_dm_${candidate.conversationId}_${candidate.message.id}"
            )
        } else {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "A reply was generated but could not be saved, or the message was already handled.")
        }
        return replySaved
    }

    /**
     * Immediate autonomous DM replies are allowed only while Active.
     * Away and Offline messages remain pending and are not marked handled.
     */
    private suspend fun isAvailableToReply(
        characterId: String
    ): Boolean {
        return presenceStore.refreshPresence(characterId) ==
            CharacterPresence.ACTIVE
    }

    /**
     * Checks whether this incoming message already has an AI reply.
     *
     * The explicit marker is the primary duplicate-prevention method.
     * The later TEXT check also recognizes replies saved before a
     * marker could be written.
     */
    private fun hasAlreadyReceivedReply(
        messages: List<DirectMessageEntity>,
        aiAccountId: String,
        targetMessageId: String
    ): Boolean {

        val targetMessage = messages.firstOrNull {
            it.id == targetMessageId &&
                !it.isDeleted
        } ?: return true

        val hasMarker = messages.any { message ->

            !message.isDeleted &&
                message.senderAccountId == aiAccountId &&
                message.messageType.equals(
                    "REACTION",
                    ignoreCase = true
                ) &&
                message.content == "$REPLY_MARKER$targetMessageId"
        }

        if (hasMarker) {
            return true
        }

        /*
         * A normal AI TEXT message sent after the incoming message
         * also counts as an existing reply.
         */
        return messages.any { message ->

            !message.isDeleted &&
                message.senderAccountId == aiAccountId &&
                message.messageType.equals(
                    "TEXT",
                    ignoreCase = true
                ) &&
                message.sentAt >= targetMessage.sentAt
        }
    }

    /**
     * Removes complete, partial, or unclosed thinking markup before
     * splitting the model output into visible chat bubbles.
     */
    private fun stripThinkingMarkup(input: String): String {
        var output = input
        val openTag = Regex("(?i)<\\s*think\\b[^>]*>")
        val closeTag = Regex("(?i)</\\s*think\\s*>")

        while (true) {
            val opening = openTag.find(output) ?: break
            val closing = closeTag.find(output, opening.range.last + 1)
            output = if (closing == null) {
                output.substring(0, opening.range.first)
            } else {
                output.removeRange(opening.range.first, closing.range.last + 1)
            }
        }

        output = closeTag.replace(output, " ")
        output = Regex("(?i)<\\s*/?\\s*think\\b[^>]*$").replace(output, "")
        return output.trim()
    }

    /**
     * Parses one to three plain-text chat bubbles. The model uses |||
     * between bubbles; line breaks are also accepted as a safe fallback.
     */
    private fun cleanReplyBubbles(
        generatedText: String,
        incomingMessage: String
    ): List<String>? {
        val sanitizedText = stripThinkingMarkup(generatedText)
        val parts = sanitizedText
            .replace("\r\n", "\n")
            .split(Regex("""\s*(?:\|\|\|?|\n+)\s*"""))
            .mapNotNull { part ->
                cleanReply(part)?.take(300)?.ifBlank { null }
            }
            .distinctBy { bubble ->
                bubble.lowercase().replace(Regex("""[^\p{L}\p{N}]"""), "")
            }
            .take(3)

        if (parts.isEmpty()) return null

        val simpleGreeting = Regex(
            """(?i)^(?:hi+|hey+|hello+|yo+|sup+|waz+u+p+|what'?s\s+up)[.!?,\s]*$"""
        ).matches(incomingMessage.trim())

        if (simpleGreeting) {
            // Small greetings should never trigger a three-message monologue.
            var first = parts.first()
                .replace(Regex("""(?i)[\s,;:—-]+(?:yo|sup|hey|hi)[.!?]*$"""), "")
                .trim()

            // Keep a single natural question when a small greeting produced
            // multiple near-duplicate questions in the same bubble.
            if (first.count { it == '?' } > 1) {
                val lastQuestion = first.lastIndexOf('?')
                val previousQuestion = first.lastIndexOf('?', lastQuestion - 1)
                if (previousQuestion >= 0) {
                    val greetingPrefix = Regex(
                        """(?i)^(?:hey|hi|hello|yo|sup)[!,. ]+"""
                    ).find(first)?.value.orEmpty()
                    val finalQuestion = first.substring(previousQuestion + 1).trim()
                    if (finalQuestion.contains("?")) {
                        first = (greetingPrefix + finalQuestion).trim()
                    }
                }
            }

            return listOf(first).filter { it.isNotBlank() }
        }

        // A second question after an already-questioning first bubble is usually repetition.
        val firstBubble = parts.first()
        return if (firstBubble.contains("?")) {
            listOf(firstBubble)
        } else {
            parts.take(2)
        }
    }

    /**
     * Removes common model-output wrappers while preserving the
     * character's actual reply.
     */
    private fun cleanReply(
        generatedText: String
    ): String? {

        var cleaned = generatedText.trim()

        if (cleaned.isEmpty()) {
            return null
        }

        /*
         * Remove common chat-template prefixes if the model
         * accidentally includes them in its generated output.
         */
        val prefixes = listOf(
            "assistant:",
            "assistant :",
            "assistant\n",
            "reply:",
            "response:"
        )

        for (prefix in prefixes) {

            if (
                cleaned.startsWith(
                    prefix,
                    ignoreCase = true
                )
            ) {
                cleaned = cleaned
                    .substring(prefix.length)
                    .trim()

                break
            }
        }

        // Remove optional model labels such as "Message 1:" or "2)". 
        cleaned = Regex("""(?i)^(?:message\s*)?\d+\s*[:.)-]\s*""")
            .replaceFirst(cleaned, "")
            .trim()

        /*
         * Remove surrounding quotation marks only when they
         * clearly wrap the entire generated reply.
         */
        if (
            cleaned.length >= 2 &&
            (
                (cleaned.startsWith("\"") && cleaned.endsWith("\"")) ||
                    (cleaned.startsWith("“") && cleaned.endsWith("”")) ||
                    (cleaned.startsWith("'") && cleaned.endsWith("'"))
                )
        ) {
            cleaned = cleaned.substring(
                1,
                cleaned.length - 1
            ).trim()
        }

        // Ordinary DMs are plain text messages, never roleplay narration.
        cleaned = Regex("\\*[^*\\r\\n]{1,160}\\*")
            .replace(cleaned, " ")
            .replace("*", "")
            .trim()

        // Remove a standalone sign-off/signature from the final line.
        val replyLines = cleaned.lines().toMutableList()
        while (replyLines.isNotEmpty() && replyLines.last().isBlank()) {
            replyLines.removeAt(replyLines.lastIndex)
        }
        val signatureLine = Regex("""^\s*[—–-]\s*(?:[A-Z]\.\s*)?[A-Z][\p{L}.'’ -]{0,32}\s*$""")
        if (replyLines.isNotEmpty() && signatureLine.matches(replyLines.last())) {
            replyLines.removeAt(replyLines.lastIndex)
        }
        cleaned = replyLines.joinToString("\n").trim()

        if (cleaned.isBlank()) {
            return null
        }

        /*
         * Reject obvious non-message output rather than saving
         * raw JSON, an explanation, or a model control token.
         */
        if (
            cleaned.startsWith("{") ||
            cleaned.startsWith("[") ||
            cleaned.contains("<|") ||
            cleaned.contains("```")
        ) {
            return null
        }

        return cleaned.take(MAX_REPLY_LENGTH).trim()
            .ifBlank {
                null
            }
    }
}
