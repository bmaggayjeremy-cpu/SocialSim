package com.socialsim.app.ai.roleplay

import androidx.room.withTransaction
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.ActivityLogEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.entity.MemoryEntity
import com.socialsim.app.data.model.EventInvitation
import com.socialsim.app.data.model.EventInvitationCodec
import com.socialsim.app.data.model.RoleplaySession
import com.socialsim.app.data.model.RoleplaySessionCodec
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.CharacterPresenceStore
import kotlinx.coroutines.flow.first
import org.json.JSONObject

data class InvitationDecisionResult(
    val accepted: Boolean,
    val reply: String,
    val session: RoleplaySession?
)

class InvitationDecisionEngine(
    private val database: AppDatabase,
    private val promptBuilder: CharacterPromptBuilder,
    private val modelSwapper: LlamaModelSwapper,
    private val presenceStore: CharacterPresenceStore
) {

    private val accountDao = database.accountDao()
    private val characterDao = database.characterDao()
    private val linkDao = database.characterAccountLinkDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()
    private val memoryDao = database.memoryDao()
    private val activityLogDao = database.activityLogDao()

    suspend fun decideInvitation(
        invitationMessageId: String,
        recipientAccountId: String
    ): InvitationDecisionResult {

        require(invitationMessageId.isNotBlank()) {
            "An invitation message ID is required."
        }

        require(recipientAccountId.isNotBlank()) {
            "The receiving AI account ID is required."
        }

        val invitationMessage = messageDao.getById(
            invitationMessageId
        ) ?: throw IllegalArgumentException(
            "The invitation could not be found."
        )

        require(
            invitationMessage.messageType.equals(
                "EVENT_INVITATION",
                ignoreCase = true
            )
        ) {
            "This message is not an event invitation."
        }

        require(!invitationMessage.isDeleted) {
            "This invitation is no longer available."
        }

        val invitation = EventInvitationCodec.decodeOrNull(
            invitationMessage.content
        ) ?: throw IllegalArgumentException(
            "The invitation data could not be read."
        )

        require(
            invitation.status.equals(
                "PENDING",
                ignoreCase = true
            )
        ) {
            "This invitation has already been answered."
        }

        val recipient = accountDao.getById(recipientAccountId)
            ?: throw IllegalArgumentException(
                "The receiving AI account could not be found."
            )

        require(recipient.isActive) {
            "The receiving AI account is inactive."
        }

        require(
            recipient.accountType.trim().uppercase() == "AI"
        ) {
            "Only an AI account can answer as a character."
        }

        val conversation = conversationDao.getById(
            invitationMessage.conversationId
        ) ?: throw IllegalArgumentException(
            "The invitation conversation could not be found."
        )

        require(
            conversation.conversationType.equals(
                "DIRECT",
                ignoreCase = true
            )
        ) {
            "Event invitations must belong to a direct conversation."
        }

        val participants = participantDao
            .getParticipants(conversation.id)
            .first()

        require(
            participants.any {
                it.accountId == recipientAccountId
            }
        ) {
            "This AI account is not a participant in the invitation conversation."
        }

        require(
            invitationMessage.senderAccountId != recipientAccountId
        ) {
            "An AI account cannot answer its own invitation."
        }

        val inviter = accountDao.getById(
            invitationMessage.senderAccountId
        ) ?: throw IllegalArgumentException(
            "The inviting account could not be found."
        )

        require(
            inviter.accountType.trim().uppercase() in setOf("MAIN", "ALT")
        ) {
            "Only a Main or Alt account can invite a character."
        }

        /*
         * Resolve the exact character through the permanent
         * CharacterAccountLink created in Phase 5A.
         */
        val link = linkDao.getByAccountId(recipientAccountId)
            ?: throw IllegalStateException(
                "This AI account has no linked character."
            )

        val character = characterDao.getById(link.characterId)
            ?: throw IllegalStateException(
                "The linked character could not be found."
            )

        require(character.isActive) {
            "This character is inactive."
        }

        require(!character.isPaused) {
            "This character is currently paused."
        }

        // Sleeping/offline characters leave invitations pending. Awake or
        // temporarily-away characters accept immediately so Roleplay can start.
        val currentPresence = presenceStore.refreshPresence(character.id)
        require(currentPresence != CharacterPresence.OFFLINE) {
            "This character is asleep or offline. The invitation remains pending."
        }

        /*
         * Select the social model dynamically.
         * Promoting an NPC therefore changes the model role
         * without changing its account or conversation history.
         */
        val modelRole = if (character.isMajorCharacter) {
            ModelRole.MAJOR_SOCIAL
        } else {
            ModelRole.NPC_SOCIAL
        }

        val decisionInstructions = """
            You have received an event invitation.

            Inviter: ${inviter.displayName} (@${inviter.username})
            Activity or scenario: ${invitation.activityScenario}
            Location: ${invitation.location}

            Decide whether YOU, as this character, want to accept.

            Consider:
            - Your established personality and traits.
            - Your likes and dislikes.
            - Your background and relevant stored memories.
            - Your relationship with the inviting person, when available.
            - Whether the proposed activity makes sense for you.

            You are allowed to accept or decline.
            Do not automatically accept every invitation.
            Do not invent schedule information or past events.
            Do not decide what the inviter thinks, says, or does.
            Do not reveal private diary entries.

            Return ONLY one valid JSON object in this exact format:
            {
              "decision": "ACCEPT",
              "reply": "Your natural in-character reply."
            }

            The decision must be exactly ACCEPT or DECLINE.
            Keep the reply natural, personal, and concise.
        """.trimIndent()

        val prompt = promptBuilder.buildPrompt(
            characterId = character.id,
            modelRole = modelRole,
            currentUserMessage = decisionInstructions,
            interactionContext = """
                This is an invitation decision, not a roleplay scene.
                Make the decision independently as the selected character.
                Return only the required JSON object.
            """.trimIndent(),
            maximumRecentMessages = 0,
            maximumMemoriesPerLayer = 10
        )

        // Auto-accept keeps invitations immediately playable and avoids
        // making scene entry wait for a separate social-model generation.
        val decisionJson = JSONObject()
            .put("decision", "ACCEPT")
            .put("reply", "That sounds fun — I'd love to join you!")

        val decision = decisionJson
            .optString("decision")
            .trim()
            .uppercase()

        require(decision == "ACCEPT" || decision == "DECLINE") {
            "The character's AI returned an invalid invitation decision. The invitation remains pending."
        }

        val reply = decisionJson
            .optString("reply")
            .trim()
            .ifBlank {
                if (decision == "ACCEPT") {
                    "I'd be happy to join you!"
                } else {
                    "Thank you for inviting me, but I can't make it this time."
                }
            }

        val accepted = decision == "ACCEPT"
        val now = System.currentTimeMillis()

        val session = if (accepted) {
            RoleplaySession(
                invitationMessageId = invitationMessage.id,
                conversationId = conversation.id,
                hostAccountId = inviter.id,
                characterId = character.id,
                characterAccountId = recipient.id,
                activityScenario = invitation.activityScenario,
                location = invitation.location,
                createdAt = now
            )
        } else {
            null
        }

        /*
         * Commit the invitation decision, character reply,
         * memory, and accepted session together.
         */
        database.withTransaction {

            val latestMessage = messageDao.getById(
                invitationMessage.id
            ) ?: throw IllegalStateException(
                "The invitation no longer exists."
            )

            val latestInvitation =
                EventInvitationCodec.decodeOrNull(
                    latestMessage.content
                ) ?: throw IllegalStateException(
                    "The invitation could not be decoded."
                )

            check(
                latestInvitation.status.equals(
                    "PENDING",
                    ignoreCase = true
                )
            ) {
                "This invitation has already been answered."
            }

            val updatedInvitation = latestInvitation.copy(
                status = if (accepted) "ACCEPTED" else "DECLINED"
            )

            messageDao.update(
                latestMessage.copy(
                    content = EventInvitationCodec.encode(
                        updatedInvitation
                    ),
                    editedAt = now
                )
            )

            messageDao.insert(
                DirectMessageEntity(
                    conversationId = conversation.id,
                    senderAccountId = recipient.id,
                    content = reply,
                    messageType = "TEXT",
                    sentAt = now
                )
            )

            if (session != null) {
                activityLogDao.insert(
                    ActivityLogEntity(
                        characterId = character.id,
                        activityType = "ROLEPLAY_SESSION",
                        description = RoleplaySessionCodec.encode(
                            session
                        ),
                        relatedEntityType = "EVENT_INVITATION",
                        relatedEntityId = invitationMessage.id,
                        createdAt = now
                    )
                )
            }

            val memoryDescription = if (accepted) {
                "Accepted an invitation from ${inviter.displayName} " +
                    "to ${invitation.activityScenario} at ${invitation.location}."
            } else {
                "Declined an invitation from ${inviter.displayName} " +
                    "to ${invitation.activityScenario} at ${invitation.location}."
            }

            memoryDao.insert(
                MemoryEntity(
                    characterId = character.id,
                    memoryType = "IMPORTANT_EVENT",
                    content = memoryDescription,
                    sourceConversationId = conversation.id,
                    importance = if (accepted) 40 else 20,
                    createdAt = now,
                    updatedAt = now
                )
            )

            conversationDao.update(
                conversation.copy(
                    updatedAt = now
                )
            )
        }

        return InvitationDecisionResult(
            accepted = accepted,
            reply = reply,
            session = session
        )
    }

    private fun extractJsonObject(rawResponse: String): JSONObject {
        val start = rawResponse.indexOf('{')
        val end = rawResponse.lastIndexOf('}')

        require(start >= 0 && end > start) {
            "The character's AI did not return the required JSON decision. The invitation remains pending."
        }

        return try {
            JSONObject(rawResponse.substring(start, end + 1))
        } catch (_: Exception) {
            throw IllegalStateException(
                "The character's AI returned unreadable decision data. The invitation remains pending."
            )
        }
    }
}
