package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.ConversationEntity
import com.socialsim.app.data.entity.ConversationParticipantEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

data class GroupMessageItem(
    val message: DirectMessageEntity,
    val sender: AccountEntity?
)

class GroupChatRepository(
    private val database: AppDatabase
) {

    private val accountDao = database.accountDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()

    fun observeActiveAccounts(): Flow<List<AccountEntity>> {
        return accountDao.getActiveAccounts()
    }

    fun observeGroups(
        accountId: String
    ): Flow<List<ConversationEntity>> {
        return combine(
            conversationDao.getAll(),
            participantDao.getForAccount(accountId)
        ) { conversations, memberships ->

            val conversationIds = memberships
                .map { it.conversationId }
                .toSet()

            conversations
                .filter {
                    it.id in conversationIds &&
                        it.conversationType.equals(
                            "GROUP",
                            ignoreCase = true
                        )
                }
                .sortedByDescending { it.updatedAt }
        }
    }

    fun observeGroupMessages(
        conversationId: String
    ): Flow<List<GroupMessageItem>> {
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
                    GroupMessageItem(
                        message = message,
                        sender = accountsById[message.senderAccountId]
                    )
                }
        }
    }

    fun observeGroupParticipants(
        conversationId: String
    ): Flow<List<AccountEntity>> {
        return combine(
            participantDao.getParticipants(conversationId),
            accountDao.getAll()
        ) { participants, accounts ->

            val accountIds = participants
                .map { it.accountId }
                .toSet()

            accounts.filter {
                it.id in accountIds
            }
        }
    }

    suspend fun createGroupChat(
        creatorAccountId: String,
        groupName: String,
        invitedAccountIds: List<String>
    ): String {

        val cleanedName = groupName.trim()

        require(cleanedName.isNotEmpty()) {
            "Enter a name for this group."
        }

        val creator = accountDao.getById(creatorAccountId)
            ?: throw IllegalArgumentException(
                "Your active account could not be found."
            )

        require(creator.isActive) {
            "Your active account is inactive."
        }

        require(
            creator.accountType.trim().uppercase() in setOf("MAIN", "ALT")
        ) {
            "Only Main and Alt accounts can create group chats."
        }

        val participantIds = (
            invitedAccountIds + creatorAccountId
        ).distinct()

        require(participantIds.size >= 3) {
            "A group chat needs you and at least two other accounts."
        }

        val participants = participantIds.map { accountId ->
            val account = accountDao.getById(accountId)
                ?: throw IllegalArgumentException(
                    "One of the selected accounts no longer exists."
                )

            require(account.isActive) {
                "${account.displayName} is inactive and cannot be invited."
            }

            ConversationParticipantEntity(
                conversationId = "",
                accountId = account.id
            )
        }

        val conversation = ConversationEntity(
            title = cleanedName,
            conversationType = "GROUP",
            createdByAccountId = creatorAccountId
        )

        val savedParticipants = participants.map {
            it.copy(conversationId = conversation.id)
        }

        database.withTransaction {
            conversationDao.insert(conversation)
            participantDao.insertAll(savedParticipants)
        }

        return conversation.id
    }

    suspend fun sendGroupMessage(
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
                "Your sending account could not be found."
            )

        require(sender.isActive) {
            "Your sending account is inactive."
        }

        require(
            sender.accountType.trim().uppercase() in setOf("MAIN", "ALT")
        ) {
            "Only your active Main or Alt account can send messages."
        }

        val conversation = conversationDao.getById(conversationId)
            ?: throw IllegalArgumentException(
                "This group no longer exists."
            )

        require(
            conversation.conversationType.equals(
                "GROUP",
                ignoreCase = true
            )
        ) {
            "This is not a group conversation."
        }

        val participants = participantDao
            .getParticipants(conversationId)
            .first()

        require(
            participants.any {
                it.accountId == senderAccountId
            }
        ) {
            "Your account is not a member of this group."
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
}
