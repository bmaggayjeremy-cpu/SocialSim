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
     * Observes only direct conversations in which [accountId] is a participant.
     *
     * The other participant is resolved from the conversation's creator and
     * original recipient handle. This is important for Main <-> Alt chats:
     * when the creator switches identities, the other side must be shown as
     * the recipient rather than accidentally showing the active account itself.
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
     * Fail-closed compatibility overload for any older caller.
     *
     * A message stream must always be scoped to an explicit active account.
     * Returning an empty stream here prevents a legacy caller from exposing
     * conversation contents without proving participant membership.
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
     * Observes messages only when [accountId] belongs to the conversation.
     *
     * Passing a conversation ID left over from a previous Main/Alt session
     * cannot expose messages to an identity that is not a participant.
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

        val sender = accountDao.getById(senderAccountId)
            ?: throw IllegalArgumentException(
                "Your active account no longer exists."
            )

        require(sender.isActive) {
            "Your active account is inactive."
        }

        require(
            sender.accountType.trim().uppercase() in setOf("MAIN", "ALT")
        ) {
            "Only Main and Alt accounts can send messages as the active identity."
        }

        val recipient = accountDao.getById(recipientAccountId)
            ?: throw IllegalArgumentException(
                "The selected recipient no longer exists."
            )

        require(recipient.isActive) {
            "The selected recipient is inactive."
        }

        val existingMemberships = participantDao
            .getForAccount(senderAccountId)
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
            createdByAccountId = senderAccountId
        )

        database.withTransaction {
            conversationDao.insert(newConversation)

            participantDao.insertAll(
                listOf(
                    ConversationParticipantEntity(
                        conversationId = newConversation.id,
                        accountId = senderAccountId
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

    suspend fun sendTextMessage(
        conversationId: String,
        senderAccountId: String,
        content: String
    ) {
        val cleanedContent = content.trim()

        require(cleanedContent.isNotEmpty()) {
            "A message cannot be empty."
        }

        val sender = accountDao.getById(senderAccountId)
            ?: throw IllegalArgumentException(
                "Your sending account no longer exists."
            )

        require(sender.isActive) {
            "Your sending account is inactive."
        }

        require(
            sender.accountType.trim().uppercase() in setOf("MAIN", "ALT")
        ) {
            "Messages must be sent from your active Main or Alt account."
        }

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
                it.accountId == senderAccountId
            }
        ) {
            "Your active account is not a participant in this conversation."
        }

        database.withTransaction {
            messageDao.insert(
                DirectMessageEntity(
                    conversationId = conversationId,
                    senderAccountId = senderAccountId,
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

        val sender = accountDao.getById(senderAccountId)
            ?: throw IllegalArgumentException(
                "Your sending account no longer exists."
            )

        require(sender.isActive) {
            "Your sending account is inactive."
        }

        require(
            sender.accountType.trim().uppercase() in setOf("MAIN", "ALT")
        ) {
            "Only your active Main or Alt account can send invitations."
        }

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
                it.accountId == senderAccountId
            }
        ) {
            "Your active account is not a participant in this conversation."
        }

        val otherParticipants = participants.filter {
            it.accountId != senderAccountId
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
            senderAccountId = senderAccountId,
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
         * The invitation is already safely stored.
         * Character decision generation happens afterward so a model
         * failure cannot undo or lose the invitation.
         *
         * If the local model is not assigned or cannot respond,
         * the invitation remains PENDING.
         */
        val decisionEngine = invitationDecisionEngine

        if (decisionEngine != null) {
            try {
                val decision = decisionEngine.decideInvitation(
                    invitationMessageId = invitationMessage.id,
                    recipientAccountId = recipient.id
                )

                /*
                 * The decision engine returns only after its reply
                 * and invitation status have been saved successfully.
                 */
                SocialNotificationManager.notifyInvitationReply(
                    characterName = recipient.displayName,
                    accepted = decision.accepted,
                    reply = decision.reply,
                    notificationKey = invitationMessage.id
                )

            } catch (_: Exception) {
                // Keep the invitation pending if a decision cannot be made.
                // Notification errors must not affect the saved invitation.
            }
        }
    }
}
