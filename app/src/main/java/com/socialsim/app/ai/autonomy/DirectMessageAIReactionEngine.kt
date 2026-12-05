package com.socialsim.app.ai.autonomy

import androidx.room.withTransaction
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.prompt.CharacterPromptMessage
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.repository.DirectMessageReactionCodec
import com.socialsim.app.data.repository.MemoryRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Locale

class DirectMessageAIReactionEngine(
    private val database: AppDatabase,
    private val modelSwapper: LlamaModelSwapper
) {

    companion object {
        private const val MAX_RECENT_MESSAGES = 8
        private const val MAX_GENERATION_TOKENS = 64
        private const val MODEL_CONTEXT_SIZE = 1536

        private const val DECISION_MARKER =
            "SOCIALSIM_AI_REACTION_CHECKED_V1:"
    }

    private data class IncomingCandidate(
        val conversationId: String,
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
     * Considers the newest unprocessed incoming human message
     * for this character.
     *
     * Returns true when a reaction or a no-reaction decision
     * was successfully stored.
     *
     * Returns false when there is nothing to process or the
     * local model cannot produce a usable decision.
     */
    suspend fun reactToLatestIncomingMessage(
        characterId: String
    ): Boolean {

        if (characterId.isBlank()) return false

        val character = characterDao.getById(characterId)
            ?: return false

        if (!character.isActive || character.isPaused) {
            return false
        }

        val link = linkDao.getByCharacterId(characterId)
            ?: return false

        val aiAccount = accountDao.getById(link.accountId)
            ?: return false

        if (
            !aiAccount.isActive ||
            !aiAccount.accountType.equals("AI", ignoreCase = true)
        ) {
            return false
        }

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
            .filter {
                it.id in conversationIds &&
                    it.conversationType.equals(
                        "DIRECT",
                        ignoreCase = true
                    )
            }
            .sortedByDescending {
                it.updatedAt
            }

        var newestCandidate: IncomingCandidate? = null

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
             * A direct conversation must contain this AI account
             * and at least one human-controlled Main/Alt account.
             */
            val humanParticipants = participants.filter {
                it.accountId != aiAccount.id
            }

            if (humanParticipants.isEmpty()) {
                continue
            }

            val messages = messageDao
                .getMessages(conversation.id)
                .first()
                .filter { !it.isDeleted }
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

                if (message.senderAccountId == aiAccount.id) {
                    continue
                }

                if (
                    humanParticipants.none {
                        it.accountId == message.senderAccountId
                    }
                ) {
                    continue
                }

                val sender = accountDao.getById(
                    message.senderAccountId
                ) ?: continue

                val senderType = sender.accountType
                    .trim()
                    .uppercase(Locale.ROOT)

                if (senderType !in setOf("MAIN", "ALT")) {
                    continue
                }

                if (message.content.isBlank()) {
                    continue
                }

                if (
                    isAlreadyHandled(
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
                        message = message
                    )
                }

                /*
                 * Messages are descending, so this conversation's
                 * first eligible message is its newest candidate.
                 */
                break
            }
        }

        val candidate = newestCandidate ?: return false

        /*
         * Recheck character state before using the model.
         */
        val latestCharacter = characterDao.getById(characterId)
            ?: return false

        if (
            !latestCharacter.isActive ||
            latestCharacter.isPaused
        ) {
            return false
        }

        val role = if (latestCharacter.isMajorCharacter) {
            ModelRole.MAJOR_SOCIAL
        } else {
            ModelRole.NPC_SOCIAL
        }

        val conversationMessages = messageDao
            .getMessages(candidate.conversationId)
            .first()
            .filter {
                !it.isDeleted &&
                    !it.messageType.equals(
                        DirectMessageReactionCodec.MESSAGE_TYPE,
                        ignoreCase = true
                    ) &&
                    it.messageType.equals(
                        "TEXT",
                        ignoreCase = true
                    ) &&
                    it.sentAt < candidate.message.sentAt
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
                    content = message.content.take(1200)
                )
            )
        }

        val senderAccount = accountDao.getById(
            candidate.message.senderAccountId
        ) ?: return false

        val interactionContext = buildString {

            appendLine("DIRECT MESSAGE EMOJI REACTION")
            appendLine()
            appendLine(
                "You are deciding whether your character should react " +
                    "to an incoming direct message."
            )
            appendLine(
                "The incoming message was sent by " +
                    "${senderAccount.displayName} " +
                    "(@${senderAccount.username})."
            )
            appendLine()
            appendLine("REACTION RULES:")
            appendLine(
                "- Choose only one emoji from the approved list, or NONE."
            )
            appendLine(
                "- ❤️ means warmth, affection, appreciation, or support."
            )
            appendLine(
                "- 😂 means something is genuinely funny."
            )
            appendLine(
                "- 😮 means genuine surprise or amazement."
            )
            appendLine(
                "- 😢 means sadness, sympathy, grief, or emotional support."
            )
            appendLine(
                "- 👍 means agreement, acknowledgement, or approval."
            )
            appendLine(
                "- Do not laugh at grief, distress, serious illness, " +
                    "bad news, or vulnerable messages."
            )
            appendLine(
                "- Do not use romantic reactions unless they fit " +
                    "the character's actual relationship and personality."
            )
            appendLine(
                "- Do not react just to remain active."
            )
            appendLine(
                "- NONE is appropriate when no emoji feels natural."
            )
            appendLine()
            appendLine("APPROVED REACTIONS:")
            appendLine("❤️, 😂, 😮, 😢, 👍, NONE")
            appendLine()
            appendLine("OUTPUT FORMAT:")
            appendLine("Return exactly one JSON object.")
            appendLine("""{"reaction":"❤️"}""")
            appendLine("""{"reaction":"NONE"}""")
            appendLine(
                "Do not include explanations, Markdown, or extra text."
            )
        }

        val prompt = try {
            promptBuilder.buildPrompt(
                characterId = latestCharacter.id,
                modelRole = role,
                currentUserMessage = candidate.message.content,
                recentMessages = recentPromptMessages,
                interactionContext = interactionContext,
                maximumRecentMessages = MAX_RECENT_MESSAGES,
                maximumMemoriesPerLayer = 6
            )
        } catch (_: Exception) {
            return false
        }

        val generated = modelSwapper.generate(
            role = role,
            prompt = prompt,
            maxTokens = MAX_GENERATION_TOKENS,
            contextSize = MODEL_CONTEXT_SIZE
        ).getOrElse {
            return false
        }

        val reaction = parseReaction(generated)
            ?: return false

        /*
         * Record both actual reactions and NONE decisions.
         * Both use the existing REACTION message type.
         *
         * NONE markers are intentionally not decoded as visible
         * emoji reactions by DirectMessageReactionCodec.
         */
        val storedContent = if (reaction == "NONE") {
            "$DECISION_MARKER${candidate.message.id}"
        } else {
            DirectMessageReactionCodec.encode(
                targetMessageId = candidate.message.id,
                emoji = reaction
            )
        }

        /*
         * Recheck before insertion so an already handled message
         * cannot receive a duplicate reaction.
         */
        val latestMessages = messageDao
            .getMessages(candidate.conversationId)
            .first()
            .filter { !it.isDeleted }

        if (
            isAlreadyHandled(
                messages = latestMessages,
                aiAccountId = aiAccount.id,
                targetMessageId = candidate.message.id
            )
        ) {
            return false
        }

        database.withTransaction {

            messageDao.insert(
                DirectMessageEntity(
                    conversationId = candidate.conversationId,
                    senderAccountId = aiAccount.id,
                    content = storedContent,
                    messageType = DirectMessageReactionCodec.MESSAGE_TYPE
                )
            )
        }

        return true
    }

    private fun isAlreadyHandled(
        messages: List<DirectMessageEntity>,
        aiAccountId: String,
        targetMessageId: String
    ): Boolean {

        return messages.any { message ->

            if (
                message.isDeleted ||
                message.senderAccountId != aiAccountId ||
                !message.messageType.equals(
                    DirectMessageReactionCodec.MESSAGE_TYPE,
                    ignoreCase = true
                )
            ) {
                return@any false
            }

            if (
                message.content ==
                "$DECISION_MARKER$targetMessageId"
            ) {
                return@any true
            }

            DirectMessageReactionCodec.decodeOrNull(
                message.content
            )?.targetMessageId == targetMessageId
        }
    }

    private fun parseReaction(
        generatedText: String
    ): String? {

        val start = generatedText.indexOf('{')
        val end = generatedText.lastIndexOf('}')

        if (start < 0 || end <= start) {
            return null
        }

        return try {

            val json = JSONObject(
                generatedText.substring(
                    start,
                    end + 1
                )
            )

            val reaction = json.optString(
                "reaction",
                "NONE"
            ).trim()

            if (
                reaction == "NONE" ||
                reaction in DirectMessageReactionCodec.supportedEmojis
            ) {
                reaction
            } else {
                null
            }

        } catch (_: Exception) {
            null
        }
    }
}
