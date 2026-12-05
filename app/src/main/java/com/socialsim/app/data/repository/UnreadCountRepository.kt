
package com.socialsim.app.data.repository

import android.content.Context
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

data class ConversationUnreadCount(
    val conversationId: String,
    val unreadCount: Int
)

data class AccountUnreadCount(
    val accountId: String,
    val unreadMessageCount: Int,
    val unreadNotificationCount: Int
) {
    val totalCount: Int
        get() = unreadMessageCount + unreadNotificationCount
}

class UnreadCountRepository(
    private val database: AppDatabase,
    context: Context
) {

    private val appContext = context.applicationContext

    private val preferences = appContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    private val notificationRepository = NotificationRepository(database)

    private val notificationReadFlows =
        mutableMapOf<String, MutableStateFlow<Long>>()

    /**
     * Observes unread messages for one account.
     *
     * Only DIRECT conversations are included.
     * Messages sent by the account itself are excluded.
     * Deleted messages and internal reaction records are excluded.
     *
     * The existing ConversationParticipantEntity.lastReadAt field
     * determines whether an incoming message is unread.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeUnreadConversations(
        accountId: String
    ): Flow<List<ConversationUnreadCount>> {

        if (accountId.isBlank()) {
            return flowOf(emptyList())
        }

        val participantDao = database.conversationParticipantDao()
        val conversationDao = database.conversationDao()
        val messageDao = database.directMessageDao()

        return combine(
            participantDao.getForAccount(accountId),
            conversationDao.getAll()
        ) { memberships, conversations ->

            val directConversationIds = conversations
                .filter {
                    it.conversationType.equals(
                        "DIRECT",
                        ignoreCase = true
                    )
                }
                .map { it.id }
                .toSet()

            memberships.filter {
                it.conversationId in directConversationIds
            }

        }.distinctUntilChanged().flatMapLatest { memberships ->

            if (memberships.isEmpty()) {
                return@flatMapLatest flowOf(emptyList())
            }

            val messageFlows = memberships.map { participant ->
                messageDao.getMessages(participant.conversationId)
            }

            combine(messageFlows) { messageLists ->

                memberships.mapIndexedNotNull { index, participant ->

                    val lastReadAt = participant.lastReadAt ?: 0L

                    val unreadCount = messageLists[index].count { message ->

                        isUnreadMessage(
                            message = message,
                            accountId = accountId,
                            lastReadAt = lastReadAt
                        )
                    }

                    if (unreadCount > 0) {
                        ConversationUnreadCount(
                            conversationId = participant.conversationId,
                            unreadCount = unreadCount
                        )
                    } else {
                        null
                    }
                }
            }
        }
    }

    /**
     * Observes the number of unread in-app notifications
     * belonging to one account.
     *
     * Notification read timestamps are stored separately for
     * each Main or Alt account using SharedPreferences.
     */
    fun observeUnreadNotificationCount(
        accountId: String,
        accountHandle: String
    ): Flow<Int> {

        if (accountId.isBlank()) {
            return flowOf(0)
        }

        val readTimestampFlow = notificationReadFlow(accountId)

        return combine(
            notificationRepository.observeNotifications(
                accountId = accountId,
                accountHandle = accountHandle
            ),
            readTimestampFlow
        ) { notifications, lastReadAt ->

            notifications.count { notification ->
                notification.createdAt > lastReadAt
            }
        }
    }

    /**
     * Observes the combined unread message and notification
     * counts for one account.
     */
    fun observeUnreadCount(
        accountId: String,
        accountHandle: String
    ): Flow<AccountUnreadCount> {

        if (accountId.isBlank()) {
            return flowOf(
                AccountUnreadCount(
                    accountId = accountId,
                    unreadMessageCount = 0,
                    unreadNotificationCount = 0
                )
            )
        }

        return combine(
            observeUnreadConversations(accountId),
            observeUnreadNotificationCount(
                accountId = accountId,
                accountHandle = accountHandle
            )
        ) { conversations, notificationCount ->

            AccountUnreadCount(
                accountId = accountId,
                unreadMessageCount = conversations.sumOf {
                    it.unreadCount
                },
                unreadNotificationCount = notificationCount
            )
        }
    }

    /**
     * Observes unread totals for every active Main and Alt account.
     * AI accounts are deliberately excluded.
     */
    fun observeUnreadCounts(
        accounts: List<AccountEntity>
    ): Flow<Map<String, AccountUnreadCount>> {

        val eligibleAccounts = accounts.filter { account ->

            val type = account.accountType
                .trim()
                .uppercase()

            account.isActive &&
                (type == "MAIN" || type == "ALT")
        }

        if (eligibleAccounts.isEmpty()) {
            return flowOf(emptyMap())
        }

        val unreadFlows = eligibleAccounts.map { account ->
            observeUnreadCount(
                accountId = account.id,
                accountHandle = account.username
            )
        }

        return combine(unreadFlows) { unreadCounts ->

            eligibleAccounts.mapIndexed { index, account ->
                account.id to unreadCounts[index]
            }.toMap()
        }
    }

    /**
     * Marks one conversation as read for the specified account.
     *
     * This updates only that account's participant record.
     * Other participants retain their own unread state.
     */
    suspend fun markConversationRead(
        conversationId: String,
        accountId: String
    ) {

        if (conversationId.isBlank() || accountId.isBlank()) {
            return
        }

        val participant = database
            .conversationParticipantDao()
            .getParticipants(conversationId)
            .let { flow ->
                kotlinx.coroutines.flow.first(flow)
            }
            .firstOrNull {
                it.accountId == accountId
            } ?: return

        val now = System.currentTimeMillis()

        database.conversationParticipantDao().update(
            participant.copy(
                lastReadAt = maxOf(
                    now,
                    participant.lastReadAt ?: 0L
                )
            )
        )
    }

    /**
     * Marks the current account's in-app notifications as read.
     *
     * This does not delete notifications.
     * It does not affect another account's read timestamp.
     */
    fun markNotificationsRead(accountId: String) {

        if (accountId.isBlank()) {
            return
        }

        val now = System.currentTimeMillis()
        val key = notificationReadKey(accountId)

        preferences.edit()
            .putLong(key, now)
            .apply()

        notificationReadFlow(accountId).value = now
    }

    private fun notificationReadFlow(
        accountId: String
    ): MutableStateFlow<Long> {

        synchronized(notificationReadFlows) {

            return notificationReadFlows.getOrPut(accountId) {

                val key = notificationReadKey(accountId)

                /*
                 * On the first installation of unread tracking,
                 * start at the current time instead of treating
                 * every old notification as newly unread.
                 */
                val initialTimestamp = if (
                    preferences.contains(key)
                ) {
                    preferences.getLong(key, 0L)
                } else {
                    val now = System.currentTimeMillis()

                    preferences.edit()
                        .putLong(key, now)
                        .apply()

                    now
                }

                MutableStateFlow(initialTimestamp)
            }
        }
    }

    private fun notificationReadKey(
        accountId: String
    ): String {
        return "notifications_read_at_$accountId"
    }

    private fun isUnreadMessage(
        message: DirectMessageEntity,
        accountId: String,
        lastReadAt: Long
    ): Boolean {

        return !message.isDeleted &&
            message.senderAccountId != accountId &&
            message.sentAt > lastReadAt &&
            !message.messageType.equals(
                "REACTION",
                ignoreCase = true
            )
    }

    companion object {

        private const val PREFERENCES_NAME =
            "socialsim_unread_tracking"
    }
}
