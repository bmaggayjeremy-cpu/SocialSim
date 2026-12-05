package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.ai.roleplay.InvitationDecisionEngine
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.ConversationEntity
import com.socialsim.app.data.entity.ConversationParticipantEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.model.EventInvitation
import com.socialsim.app.data.model.EventInvitationCodec
import com.socialsim.app.notifications.SocialNotificationManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

data class DirectConversationPreview(
    val conversation: ConversationEntity,
    val otherAccount: AccountEntity?
)

data class DirectMessageItem(
    val message: DirectMessageEntity,
    val sender: AccountEntity?
)

class DirectMessageRepository(
    private val database: AppDatabase,
    private val invitationDecisionEngine: InvitationDecisionEngine? = null
) {

    private val accountDao = database.accountDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()

    fun observeActiveAccounts(): Flow<List<AccountEntity>> {
        return accountDao.getActiveAccounts()
    }

    /**
     * Validates the account that is acting as the sender.
     *
     * MAIN and ALT accounts remain supported.
     *
     * AI accounts are accepted only when they are linked to an
     * active Major Character. NPC and unlinked AI accounts are rejected.
     *
     * This validation uses existing Room v4 records and does not
     * change the database schema.
     */
    private suspend fun validateSenderIdentity(
        senderAccountId: String
    ): AccountEntity {

        val sender = accountDao.getById(senderAccountId)
            ?: throw IllegalArgumentException(
                "Your active account no longer exists."
            )

        require(sender.isActive) {
            "Your active account is inactive."
        }

        when (sender.accountType.trim().uppercase()) {
            "MAIN", "ALT" -> {
                // Existing human identities remain supported.
            }

            "AI" -> {
                val link = database.characterAccountLinkDao()
                    .getByAccountId(sender.id)
                    ?: throw IllegalArgumentException(
                        "This AI account is not linked to a character."
                    )

                val character = database.characterDao()
                    .getById(link.characterId)
                    ?: throw IllegalArgumentException(
                        "The linked character could not be found."
                    )

                require(character.isActive) {
                    "This character is inactive and cannot send messages."
                }

                require(character.isMajorCharacter) {
                    "NPC accounts cannot be used as active sending identities."
                }
            }

            else -> {
                throw IllegalArgumentException(
                    "This account type cannot send messages."
                )
            }
        }

        return sender
    }

    /**
     * Observes only direct conversations in which accountId participates.
     *
     * The other participant is resolved from the conversation creator
     * and original recipient username.
     */
    fun observeConversations(
        accountId: String
    ): Flow<List<DirectConversationPreview>> {

        if (accountId.isBlank()) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }

        return combine(
            conversationDao.getAll(),
            participantDao.getForAccount(accountId),
            accountDao.getAll()
        ) { conversations, memberships, accounts ->

            val conversationIds = memberships
                .map { it.conversationId }
                .toSet()

            val accountsByUsername = accounts.associateBy {
                it.username
            }

            val accountsById = accounts.associateBy {
                it.id
            }

            conversations
                .filter { conversation ->
                    conversation.id in conversationIds &&
                        conversation.conversationType.equals(
                            "DIRECT",
                            ignoreCase = true
                        )
                }
                .sortedByDescending { it.updatedAt }
                .map { conversation ->

                    val otherAccount = if (
                        conversation.createdByAccountId == accountId
                    ) {
                        accountsByUsername[conversation.title]
                    } else {
                        accountsById[conversation.createdByAccountId]
                    }

                    DirectConversationPreview(
                        conversation = conversation,
                        otherAccount = otherAccount
                    )
                }
        }
    }

    /**
     * Fail-closed compatibility overload.
     *
     * A message stream must be scoped to an explicit participant account.
     */
    @Deprecated(
        message = "Pass the active accountId to observeMessages(conversationId, accountId)."
    )
    fun observeMessages(
        conversationId: String
    ): Flow<List<DirectMessageItem>> {
        return kotlinx.coroutines.flow.flowOf(emptyList())
    }

    /**
     * Observes messages only when accountId belongs to the conversation.
     */
    fun observeMessages(
        conversationId: String,
        accountId: String
    ): Flow<List<DirectMessageItem>> {

        if (conversationId.isBlank() || accountId.isBlank()) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }

        return combine(
            messageDao.getMessages(conversationId),
            accountDao.getAll(),
            participantDao.getParticipants(conversationId)
        ) { messages, accounts, participants ->

            if (participants.none { it.accountId == accountId }) {
                return@combine emptyList()
            }

            val accountsById = accounts.associateBy {
                it.id
            }

            messages
                .filter { !it.isDeleted }
                .sortedBy { it.sentAt }
                .map { message ->
                    DirectMessageItem(
                        message = message,
                        sender = accountsById[message.senderAccountId]
                    )
                }
        }
    }

    /**
     * Opens an existing direct conversation or creates a new one.
     *
     * The sender can be MAIN, ALT, or a verified active Major Character.
     * The recipient can be any active account, including an NPC.
     */
    suspend fun openOrCreateDirectConversation(
        senderAccountId: String,
        recipientAccountId: String
    ): String {

        require(senderAccountId.isNotBlank()) {
            "Your active account could not be found."
        }

        require(recipientAccountId.isNotBlank()) {
            "Select an account to message."
        }

        require(senderAccountId != recipientAccountId) {
            "You cannot start a conversation with the same account."
        }

        val sender = validateSenderIdentity(senderAccountId)

        val recipient = accountDao.getById(recipientAccountId)
            ?: throw IllegalArgumentException(
                "The selected recipient no longer exists."
            )

        require(recipient.isActive) {
            "The selected recipient is inactive."
        }

        val existingMemberships = participantDao
            .getForAccount(sender.id)
            .first()

        val existingConversationIds = existingMemberships
            .map { it.conversationId }
            .toSet()

        val existingDirectConversations = conversationDao
            .getAll()
            .first()
            .filter {
                it.id in existingConversationIds &&
                    it.conversationType.equals(
                        "DIRECT",
                        ignoreCase = true
                    )
            }

        for (conversation in existingDirectConversations) {
            val participants = participantDao
                .getParticipants(conversation.id)
                .first()

            if (
                participants.any {
                    it.accountId == recipientAccountId
                }
            ) {
                return conversation.id
            }
        }

        val newConversation = ConversationEntity(
            title = recipient.username,
            conversationType = "DIRECT",
            createdByAccountId = sender.id
        )

        database.withTransaction {
            conversationDao.insert(newConversation)

            participantDao.insertAll(
                listOf(
                    ConversationParticipantEntity(
                        conversationId = newConversation.id,
                        accountId = sender.id
                    ),
                    ConversationParticipantEntity(
                        conversationId = newConversation.id,
                        accountId = recipientAccountId
                    )
                )
            )
        }

        return newConversation.id
    }

    /**
     * Sends a regular direct message as the selected active identity.
     */
    suspend fun sendTextMessage(
        conversationId: String,
        senderAccountId: String,
        content: String
    ) {

        val cleanedContent = content.trim()

        require(cleanedContent.isNotEmpty()) {
            "A message cannot be empty."
        }

        val sender = validateSenderIdentity(senderAccountId)

        val conversation = conversationDao.getById(conversationId)
            ?: throw IllegalArgumentException(
                "This conversation no longer exists."
            )

        require(
            conversation.conversationType.equals(
                "DIRECT",
                ignoreCase = true
            )
        ) {
            "This is not a direct conversation."
        }

        val participants = participantDao
            .getParticipants(conversationId)
            .first()

        require(
            participants.any {
                it.accountId == sender.id
            }
        ) {
            "Your active account is not a participant in this conversation."
        }

        database.withTransaction {
            messageDao.insert(
                DirectMessageEntity(
                    conversationId = conversationId,
                    senderAccountId = sender.id,
                    content = cleanedContent,
                    messageType = "TEXT"
                )
            )

            conversationDao.update(
                conversation.copy(
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * Sends an event invitation as the selected active identity.
     *
     * Invitations remain restricted to direct conversations with
     * AI recipients. The sender may be MAIN, ALT, or a verified
     * active Major Character.
     */
    suspend fun sendEventInvitation(
        conversationId: String,
        senderAccountId: String,
        activityScenario: String,
        location: String
    ) {

        val cleanedActivity = activityScenario.trim()
        val cleanedLocation = location.trim()

        require(cleanedActivity.isNotEmpty()) {
            "Describe the activity or scenario."
        }

        require(cleanedLocation.isNotEmpty()) {
            "Enter a location for the invitation."
        }

        val sender = validateSenderIdentity(senderAccountId)

        val conversation = conversationDao.getById(conversationId)
            ?: throw IllegalArgumentException(
                "This conversation no longer exists."
            )

        require(
            conversation.conversationType.equals(
                "DIRECT",
                ignoreCase = true
            )
        ) {
            "Event invitations can only be sent in direct conversations."
        }

        val participants = participantDao
            .getParticipants(conversationId)
            .first()

        require(
            participants.any {
                it.accountId == sender.id
            }
        ) {
            "Your active account is not a participant in this conversation."
        }

        val otherParticipants = participants.filter {
            it.accountId != sender.id
        }

        require(otherParticipants.size == 1) {
            "This direct conversation does not have exactly one recipient."
        }

        val recipient = accountDao.getById(
            otherParticipants.first().accountId
        ) ?: throw IllegalArgumentException(
            "The invitation recipient could not be found."
        )

        require(recipient.isActive) {
            "The invitation recipient is inactive."
        }

        require(
            recipient.accountType.trim().uppercase() == "AI"
        ) {
            "Event invitations can only be sent to AI accounts."
        }

        val invitation = EventInvitation(
            activityScenario = cleanedActivity,
            location = cleanedLocation
        )

        val invitationMessage = DirectMessageEntity(
            conversationId = conversationId,
            senderAccountId = sender.id,
            content = EventInvitationCodec.encode(invitation),
            messageType = "EVENT_INVITATION"
        )

        database.withTransaction {
            messageDao.insert(invitationMessage)

            conversationDao.update(
                conversation.copy(
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        /*
         * The invitation is safely stored before character decision
         * generation. A model failure cannot undo the saved invitation.
         */
        val decisionEngine = invitationDecisionEngine

        if (decisionEngine != null) {
            try {
                val decision = decisionEngine.decideInvitation(
                    invitationMessageId = invitationMessage.id,
                    recipientAccountId = recipient.id
                )

                SocialNotificationManager.notifyInvitationReply(
                    characterName = recipient.displayName,
                    accepted = decision.accepted,
                    reply = decision.reply,
                    notificationKey = invitationMessage.id
                )

            } catch (_: Exception) {
                // Keep the invitation pending if a decision cannot be made.
            }
        }
    }
}
