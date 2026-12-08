
package com.socialsim.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.directMessageTypingDataStore by
    preferencesDataStore(name = "socialsim_direct_message_typing")

/**
 * Stores temporary direct-message typing indicators.
 *
 * This uses a separate Preferences DataStore file and does not
 * modify the Room database or the character-presence settings.
 *
 * Each active entry contains:
 * conversationId|accountId|updatedAtMillis
 *
 * Entries older than the expiration window are ignored. This also
 * prevents a stale Typing indicator surviving an interrupted worker.
 */
class DirectMessageTypingStore(context: Context) {

    private val appContext = context.applicationContext

    private val activeTypingKey =
        stringSetPreferencesKey("active_typing_entries")

    private val replyStatusKey =
        stringSetPreferencesKey("active_reply_status_entries")

    companion object {
        private const val ENTRY_SEPARATOR = "|"

        /**
         * A typing entry expires if a worker is interrupted before
         * it can clear the entry in its finally block.
         */
        private const val TYPING_EXPIRATION_MILLIS = 35_000L
        private const val STATUS_EXPIRATION_MILLIS = 5 * 60_000L
    }

    private fun entryPrefix(
        conversationId: String,
        accountId: String
    ): String {
        return "$conversationId$ENTRY_SEPARATOR$accountId$ENTRY_SEPARATOR"
    }

    /**
     * Observes whether the specified account is currently generating
     * a reply in the specified conversation.
     */
    fun observeTyping(
        conversationId: String,
        accountId: String
    ): Flow<Boolean> {
        require(conversationId.isNotBlank())
        require(accountId.isNotBlank())

        val prefix = entryPrefix(
            conversationId = conversationId,
            accountId = accountId
        )

        return appContext.directMessageTypingDataStore.data.map { preferences ->
            val now = System.currentTimeMillis()

            preferences[activeTypingKey]
                .orEmpty()
                .any { entry ->
                    if (!entry.startsWith(prefix)) {
                        false
                    } else {
                        val timestamp = entry
                            .removePrefix(prefix)
                            .toLongOrNull()

                        timestamp != null &&
                            now - timestamp in 0..TYPING_EXPIRATION_MILLIS
                    }
                }
        }
    }

    fun observeStatus(conversationId: String, accountId: String): Flow<String?> {
        require(conversationId.isNotBlank())
        require(accountId.isNotBlank())
        val prefix = entryPrefix(conversationId, accountId)
        return appContext.directMessageTypingDataStore.data.map { preferences ->
            val now = System.currentTimeMillis()
            preferences[replyStatusKey].orEmpty().mapNotNull { entry ->
                if (!entry.startsWith(prefix)) null else {
                    val payload = entry.removePrefix(prefix)
                    val split = payload.indexOf(ENTRY_SEPARATOR)
                    if (split <= 0) null else {
                        val timestamp = payload.substring(0, split).toLongOrNull()
                        val status = payload.substring(split + 1)
                        if (timestamp != null && now - timestamp in 0..STATUS_EXPIRATION_MILLIS && status.isNotBlank()) timestamp to status else null
                    }
                }
            }.maxByOrNull { it.first }?.second
        }
    }

    suspend fun setStatus(conversationId: String, accountId: String, status: String?) {
        require(conversationId.isNotBlank())
        require(accountId.isNotBlank())
        val prefix = entryPrefix(conversationId, accountId)
        appContext.directMessageTypingDataStore.edit { preferences ->
            val entries = preferences[replyStatusKey].orEmpty()
                .filterNot { it.startsWith(prefix) }.toMutableSet()
            if (!status.isNullOrBlank()) {
                val safeStatus = status.replace(ENTRY_SEPARATOR, " ").replace("\n", " ").take(220)
                entries.add(prefix + System.currentTimeMillis() + ENTRY_SEPARATOR + safeStatus)
            }
            if (entries.isEmpty()) preferences.remove(replyStatusKey)
            else preferences[replyStatusKey] = entries
        }
    }

    /**
     * Marks an account as typing or stops its typing indicator.
     *
     * Repeated true updates refresh the timestamp so long-running
     * generation remains visible.
     */
    suspend fun setTyping(
        conversationId: String,
        accountId: String,
        isTyping: Boolean
    ) {
        require(conversationId.isNotBlank())
        require(accountId.isNotBlank())

        val prefix = entryPrefix(
            conversationId = conversationId,
            accountId = accountId
        )

        appContext.directMessageTypingDataStore.edit { preferences ->
            val entries = preferences[activeTypingKey]
                .orEmpty()
                .toMutableSet()

            entries.removeAll {
                it.startsWith(prefix)
            }

            if (isTyping) {
                entries.add(
                    prefix + System.currentTimeMillis()
                )
            }

            if (entries.isEmpty()) {
                preferences.remove(activeTypingKey)
            } else {
                preferences[activeTypingKey] = entries
            }
        }
    }

    /**
     * Clears every typing entry belonging to an account.
     *
     * Useful when an account is paused or its autonomy is stopped.
     */
    suspend fun clearTypingForAccount(
        accountId: String
    ) {
        require(accountId.isNotBlank())

        appContext.directMessageTypingDataStore.edit { preferences ->
            val entries = preferences[activeTypingKey]
                .orEmpty()
                .filterNot { entry ->
                    val parts = entry.split(
                        ENTRY_SEPARATOR,
                        limit = 3
                    )

                    parts.size == 3 && parts[1] == accountId
                }
                .toSet()

            if (entries.isEmpty()) {
                preferences.remove(activeTypingKey)
            } else {
                preferences[activeTypingKey] = entries
            }
        }
    }

    /**
     * Removes expired entries from the DataStore.
     */
    suspend fun cleanExpiredEntries() {
        val now = System.currentTimeMillis()

        appContext.directMessageTypingDataStore.edit { preferences ->
            val entries = preferences[activeTypingKey]
                .orEmpty()
                .filter { entry ->
                    val timestamp = entry
                        .substringAfterLast(ENTRY_SEPARATOR)
                        .toLongOrNull()

                    timestamp != null &&
                        now - timestamp in 0..TYPING_EXPIRATION_MILLIS
                }
                .toSet()

            if (entries.isEmpty()) {
                preferences.remove(activeTypingKey)
            } else {
                preferences[activeTypingKey] = entries
            }

            val statuses = preferences[replyStatusKey]
                .orEmpty()
                .filter { entry ->
                    val parts = entry.split(ENTRY_SEPARATOR, limit = 4)
                    val timestamp = parts.getOrNull(2)?.toLongOrNull()
                    timestamp != null &&
                        now - timestamp in 0..STATUS_EXPIRATION_MILLIS &&
                        parts.getOrNull(3).orEmpty().isNotBlank()
                }
                .toSet()

            if (statuses.isEmpty()) {
                preferences.remove(replyStatusKey)
            } else {
                preferences[replyStatusKey] = statuses
            }
        }
    }
}
