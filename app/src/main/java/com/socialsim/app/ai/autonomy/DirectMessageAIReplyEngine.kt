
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

class DirectMessageAIReplyEngine(
    private val database: AppDatabase,
    private val modelSwapper: LlamaModelSwapper,
    private val presenceStore: CharacterPresenceStore,
    private val typingStore: DirectMessageTypingStore
) {

    companion object {
        private const val MAX_RECENT_MESSAGES = 4
        private const val MAX_PROMPT_CHARACTERS = 5200
        private const val MAX_GENERATION_TOKENS = 80
        private const val MODEL_CONTEXT_SIZE = 1536
        private const val GENERATION_TIMEOUT_MILLIS = 30_000L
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

        val recentPromptMessages =
            mutableListOf<CharacterPromptMessage>()

        for (message in conversationMessages) {

            val sender = accountDao.getById(
                message.senderAccountId
            )

            val speaker = sender?.let {
                "${it.displayName} (@${it.username})"
            } ?: "Unknown participant"

            recentPromptMessages.add(
                CharacterPromptMessage(
                    speaker = speaker,
                    content = message.content.take(350)
                )
            )
        }

        val senderAccount = accountDao.getById(
            candidate.message.senderAccountId
        ) ?: return false

        /*
         * This context asks for a natural chat reply rather than
         * a reaction, post, diary entry, or roleplay scene.
         */
        val interactionContext = buildString {

            appendLine("AUTONOMOUS DIRECT MESSAGE REPLY")
            appendLine()

            appendLine(
                "You are replying to a direct message sent to you."
            )

            appendLine(
                "The person messaging you is " +
                    "${senderAccount.displayName} " +
                    "(@${senderAccount.username})."
            )

            appendLine()

            appendLine("REPLY RULES:")

            appendLine(
                "- Reply naturally as your established character."
            )

            appendLine(
                "- Use your personality, background, memories, " +
                    "relationships, likes, and dislikes."
            )

            appendLine(
                "- Respond directly to what the person actually said."
            )

            appendLine(
                "- Keep the conversation natural and personal."
            )

            appendLine(
                "- You may ask a relevant follow-up question when appropriate."
            )

            appendLine(
                "- Do not pretend to know information that was never provided."
            )

            appendLine(
                "- Do not repeat the incoming message as your entire reply."
            )

            appendLine(
                "- Do not create a social media post or a diary entry."
            )

            appendLine(
                "- Do not include private diary contents in your reply."
            )

            appendLine(
                "- Do not write stage directions, narration, or scene descriptions."
            )

            appendLine(
                "- Do not include a username label or an 'Assistant:' prefix."
            )

            appendLine(
                "- Do not output JSON, Markdown, or an explanation."
            )

            appendLine(
                "- Return only the message you would actually send."
            )

            appendLine()

            appendLine("MESSAGE LENGTH:")
            appendLine(
                "Use a natural length for the conversation. " +
                    "Avoid unnecessarily long replies."
            )
        }

        /*
         * CharacterPromptBuilder deliberately excludes PRIVATE_DIARY
         * memories. Do not bypass it or load diary entries separately.
         */
        val prompt = try {

            promptBuilder.buildPrompt(
                characterId = latestCharacter.id,
                modelRole = role,
                currentUserMessage = candidate.message.content.take(700),
                recentMessages = recentPromptMessages,
                interactionContext = interactionContext,
                maximumRecentMessages = MAX_RECENT_MESSAGES,
                maximumMemoriesPerLayer = 6
            )

        } catch (exception: Exception) {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "Could not prepare reply: ${exception.message ?: exception.javaClass.simpleName}")
            return false
        }

        val boundedPrompt = if (prompt.length > MAX_PROMPT_CHARACTERS) {
            prompt.take(3_800) + "\n[Older prompt context shortened for mobile performance.]\n" +
                prompt.takeLast(1_400)
        } else {
            prompt
        }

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
                typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "Reply generation exceeded 30 seconds. The native model call may still be finishing.")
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

        val replyText = cleanReply(generated) ?: run {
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
         * Save the visible TEXT reply and the internal duplicate-
         * prevention marker in one Room transaction.
         *
         * The marker uses the existing REACTION message type.
         * No Room entity, DAO, migration, or database version change
         * is needed.
         */
        val replySaved = try {

            database.withTransaction {

                val transactionMessages = messageDao
                    .getMessages(candidate.conversationId)
                    .first()
                    .filter {
                        !it.isDeleted
                    }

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
                        content = replyText,
                        messageType = "TEXT"
                    )
                )

                messageDao.insert(
                    DirectMessageEntity(
                        conversationId = candidate.conversationId,
                        senderAccountId = candidate.aiAccountId,
                        content = "$REPLY_MARKER${candidate.message.id}",
                        messageType = "REACTION"
                    )
                )

                conversationDao.update(
                    currentConversation.copy(
                        updatedAt = System.currentTimeMillis()
                    )
                )

                true
            }

        } catch (exception: Exception) {
            typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "Could not save the generated reply: ${exception.message ?: exception.javaClass.simpleName}")
            false
        }

        if (replySaved) typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, null)
        else typingStore.setStatus(candidate.conversationId, candidate.aiAccountId, "A reply was generated but could not be saved, or the message was already handled.")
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
