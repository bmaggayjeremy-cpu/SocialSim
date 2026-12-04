package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.ConversationEntity
import com.socialsim.app.data.entity.ConversationParticipantEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.model.EventInvitation
import com.socialsim.app.data.model.EventInvitationCodec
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
    private val database: AppDatabase
) {

    private val accountDao = database.accountDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()

    fun observeActiveAccounts(): Flow<List<AccountEntity>> {
        return accountDao.getActiveAccounts()
    }

    /**
     * Returns direct conversations belonging to this account.
     * The conversation title stores the other participant's unique username.
     */
    fun observeConversations(
        accountId: String
    ): Flow<List<DirectConversationPreview>> {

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
                    DirectConversationPreview(
                        conversation = conversation,
                        otherAccount = accountsByUsername[
                            conversation.title
                        ]
                    )
                }
        }
    }

    /**
     * Loads visible messages and resolves their sender accounts.
     * Soft-deleted messages are excluded from the conversation display.
     */
    fun observeMessages(
        conversationId: String
    ): Flow<List<DirectMessageItem>> {

        return combine(
            messageDao.getMessages(conversationId),
            accountDao.getAll()
        ) { messages, accounts ->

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
     * Active Main/Alt accounts may start a conversation with another
     * active account, including an AI account.
     *
     * Existing direct conversations are reused rather than duplicated.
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

    /**
     * Sends a text message as the currently selected Main/Alt account.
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

    /**
     * Sends a structured event invitation to an AI account
     * inside an existing direct conversation.
     *
     * Only Main/Alt identities may send invitations.
     * The recipient must be an active AI account.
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

        val encodedInvitation =
            EventInvitationCodec.encode(invitation)

        database.withTransaction {
            messageDao.insert(
                DirectMessageEntity(
                    conversationId = conversationId,
                    senderAccountId = senderAccountId,
                    content = encodedInvitation,
                    messageType = "EVENT_INVITATION"
                )
            )

            conversationDao.update(
                conversation.copy(
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }
}
