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

    /**
     * Validates the identity creating or sending to a group.
     *
     * MAIN and ALT remain supported.
     * AI accounts must be linked to an active Major Character.
     * NPC and unlinked AI accounts cannot act as the active sender.
     */
    private suspend fun validateSenderIdentity(
        senderAccountId: String
    ): AccountEntity {

        val sender = accountDao.getById(senderAccountId)
            ?: throw IllegalArgumentException(
                "Your active account could not be found."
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
                    "This character is inactive and cannot send group messages."
                }

                require(character.isMajorCharacter) {
                    "NPC accounts cannot be used as active group identities."
                }
            }

            else -> {
                throw IllegalArgumentException(
                    "This account type cannot participate as the active sender."
                )
            }
        }

        return sender
    }

    fun observeActiveAccounts(): Flow<List<AccountEntity>> {
        return accountDao.getActiveAccounts()
    }

    /**
     * Observes group conversations belonging to the supplied account.
     */
    fun observeGroups(
        accountId: String
    ): Flow<List<ConversationEntity>> {

        if (accountId.isBlank()) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }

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

    /**
     * Observes messages and resolves each sender account.
     */
    fun observeGroupMessages(
        conversationId: String
    ): Flow<List<GroupMessageItem>> {

        if (conversationId.isBlank()) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }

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

    /**
     * Observes all accounts participating in the selected group.
     * Active AI NPC accounts may remain group participants.
     */
    fun observeGroupParticipants(
        conversationId: String
    ): Flow<List<AccountEntity>> {

        if (conversationId.isBlank()) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }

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

    /**
     * Creates a group chat as MAIN, ALT, or a verified active
     * Major Character identity.
     *
     * Invited participants may be any active account, including AI NPCs.
     */
    suspend fun createGroupChat(
        creatorAccountId: String,
        groupName: String,
        invitedAccountIds: List<String>
    ): String {

        val cleanedName = groupName.trim()

        require(cleanedName.isNotEmpty()) {
            "Enter a name for this group."
        }

        val creator = validateSenderIdentity(creatorAccountId)

        val participantIds = (
            invitedAccountIds + creator.id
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
            createdByAccountId = creator.id
        )

        val savedParticipants = participants.map {
            it.copy(
                conversationId = conversation.id
            )
        }

        database.withTransaction {
            conversationDao.insert(conversation)
            participantDao.insertAll(savedParticipants)
        }

        return conversation.id
    }

    /**
     * Sends a group message using the selected active identity.
     *
     * The sender must be a group participant and must pass
     * the Major Character identity validation when accountType is AI.
     */
    suspend fun sendGroupMessage(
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
                it.accountId == sender.id
            }
        ) {
            "Your active account is not a member of this group."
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
}
