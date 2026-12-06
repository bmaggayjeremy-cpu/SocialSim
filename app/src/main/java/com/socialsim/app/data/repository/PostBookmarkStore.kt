package com.socialsim.app.data.repository

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private val Context.socialSimPostBookmarksDataStore by preferencesDataStore(
    name = "socialsim_post_bookmarks"
)

/**
 * Stores bookmarked post IDs separately for each account.
 *
 * This uses Preferences DataStore and does not modify the Room database.
 * Bookmarks remain available after the app is closed or restarted.
 */
class PostBookmarkStore(
    private val context: Context
) {
    /**
     * Observes all bookmarked post IDs belonging to one account.
     */
    fun observeFavoritePostIds(accountId: String): Flow<Set<String>> {
        if (accountId.isBlank()) {
            return flowOf(emptySet())
        }

        val favoritesKey = stringSetPreferencesKey(
            favoritesKeyName(accountId)
        )

        return context.socialSimPostBookmarksDataStore.data.map { preferences ->
            preferences[favoritesKey] ?: emptySet()
        }
    }

    /**
     * Observes whether one post is bookmarked by one account.
     */
    fun observeIsFavorited(
        postId: String,
        accountId: String
    ): Flow<Boolean> {
        if (postId.isBlank() || accountId.isBlank()) {
            return flowOf(false)
        }

        return observeFavoritePostIds(accountId).map { favorites ->
            postId in favorites
        }
    }

    /**
     * Adds or removes a bookmark.
     *
     * Returns true when the post is bookmarked after the operation,
     * or false when the bookmark was removed.
     */
    suspend fun toggleFavorite(
        accountId: String,
        postId: String
    ): Boolean {
        require(accountId.isNotBlank()) {
            "An account ID is required to bookmark a post."
        }
        require(postId.isNotBlank()) {
            "A post ID is required to bookmark a post."
        }

        val favoritesKey = stringSetPreferencesKey(
            favoritesKeyName(accountId)
        )

        var isFavorited = false

        context.socialSimPostBookmarksDataStore.edit { preferences ->
            val favorites = preferences[favoritesKey]
                .orEmpty()
                .toMutableSet()

            if (postId in favorites) {
                favorites.remove(postId)
                isFavorited = false
            } else {
                favorites.add(postId)
                isFavorited = true
            }

            preferences[favoritesKey] = favorites
        }

        return isFavorited
    }

    /**
     * Explicitly sets or clears a bookmark without toggling its current state.
     */
    suspend fun setFavorite(
        accountId: String,
        postId: String,
        isFavorited: Boolean
    ) {
        require(accountId.isNotBlank()) {
            "An account ID is required to update a bookmark."
        }
        require(postId.isNotBlank()) {
            "A post ID is required to update a bookmark."
        }

        val favoritesKey = stringSetPreferencesKey(
            favoritesKeyName(accountId)
        )

        context.socialSimPostBookmarksDataStore.edit { preferences ->
            val favorites = preferences[favoritesKey]
                .orEmpty()
                .toMutableSet()

            if (isFavorited) {
                favorites.add(postId)
            } else {
                favorites.remove(postId)
            }

            preferences[favoritesKey] = favorites
        }
    }

    private fun favoritesKeyName(accountId: String): String {
        val encodedAccountId = Base64.encodeToString(
            accountId.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )

        return "favorite_post_ids_$encodedAccountId"
    }
}
