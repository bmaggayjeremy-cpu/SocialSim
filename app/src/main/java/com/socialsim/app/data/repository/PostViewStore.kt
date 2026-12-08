package com.socialsim.app.data.repository

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.socialSimPostViewsDataStore by preferencesDataStore(
    name = "socialsim_post_views"
)

/**
 * Stores post view counts outside Room so the Room v4 schema remains unchanged.
 * A viewer account is counted at most once per post, including across app restarts.
 */
class PostViewStore(
    private val context: Context
) {
    fun observeViewCount(postId: String): Flow<Int> {
        val viewersKey = stringSetPreferencesKey(viewersKeyName(postId))
        val countKey = intPreferencesKey(countKeyName(postId))
        return context.socialSimPostViewsDataStore.data.map { preferences ->
            preferences[countKey] ?: preferences[viewersKey]?.size ?: 0
        }
    }

    /**
     * Records one view for this account. Recomposition, repeated screen effects,
     * and reopening the same post as the same account do not inflate the count.
     * Returns the resulting unique-view count.
     */
    suspend fun recordView(postId: String, viewerAccountId: String): Int {
        require(postId.isNotBlank()) { "A post ID is required." }
        require(viewerAccountId.isNotBlank()) { "A viewer account is required." }

        val viewersKey = stringSetPreferencesKey(viewersKeyName(postId))
        val countKey = intPreferencesKey(countKeyName(postId))
        var result = 0

        context.socialSimPostViewsDataStore.edit { preferences ->
            val viewers = preferences[viewersKey].orEmpty().toMutableSet()
            viewers.add(viewerAccountId)
            result = maxOf(viewers.size, preferences[countKey] ?: 0)
            preferences[viewersKey] = viewers
            preferences[countKey] = result
        }

        return result
    }

    /**
     * Records a distinct AI read/action event and keeps views at least as
     * high as the post's current like + repost + reply interaction total.
     * This stays in Preferences DataStore so Room v4 remains untouched.
     */
    suspend fun recordAutonomyView(
        postId: String,
        minimumViewCount: Int
    ): Int {
        require(postId.isNotBlank()) { "A post ID is required." }
        val countKey = intPreferencesKey(countKeyName(postId))
        val viewersKey = stringSetPreferencesKey(viewersKeyName(postId))
        var result = 0

        context.socialSimPostViewsDataStore.edit { preferences ->
            val knownViewers = preferences[viewersKey]?.size ?: 0
            val currentCount = maxOf(preferences[countKey] ?: 0, knownViewers)
            result = maxOf(currentCount + 1, minimumViewCount.coerceAtLeast(0))
            preferences[countKey] = result
        }

        return result
    }

    private fun encodedPostId(postId: String): String =
        Base64.encodeToString(
            postId.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )

    private fun viewersKeyName(postId: String): String =
        "post_viewers_${encodedPostId(postId)}"

    private fun countKeyName(postId: String): String =
        "post_view_count_${encodedPostId(postId)}"
}
