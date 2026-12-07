
package com.socialsim.app.data.repository

import android.content.Context
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.PostEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

data class SocialNotificationItem(
    val id: String,
    val type: String,
    val actorAccountId: String?,
    val actorName: String,
    val actorUsername: String,
    val message: String,
    val preview: String,
    val createdAt: Long,
    val relatedPostId: String
)

class NotificationRepository(
    private val database: AppDatabase
) {

    fun observeNotifications(
        accountId: String,
        accountHandle: String
    ): Flow<List<SocialNotificationItem>> {

        if (accountId.isBlank()) {
            return flowOf(emptyList())
        }

        val cleanHandle = accountHandle
            .trim()
            .removePrefix("@")
            .lowercase()

        return combine(
            database.postDao().getTimeline(),
            database.notificationInteractionDao()
                .observeLikesOnAccountPosts(accountId),
            database.accountDao().getAll()
        ) { posts, likes, accounts ->

            val accountsById = accounts.associateBy {
                it.id
            }

            val postsById = posts.associateBy {
                it.id
            }

            val notifications = mutableListOf<SocialNotificationItem>()

            // -----------------------------------------
            // GROUPED LIKES
            // One notification per post, not one per like.
            // -----------------------------------------

            likes
                .groupBy { it.postId }
                .forEach { (postId, postLikes) ->

                    val post = postsById[postId]
                        ?: return@forEach

                    if (
                        !post.isNotificationRenderable() ||
                        post.authorAccountId != accountId
                    ) {
                        return@forEach
                    }

                    val newestLikes = postLikes
                        .sortedByDescending { it.createdAt }

                    val actors = newestLikes
                        .mapNotNull { like ->
                            accountsById[like.accountId]
                        }

                    val firstActor = actors.firstOrNull()
                    val firstName = firstActor?.displayName
                        ?: "Someone"

                    val count = postLikes.size

                    val message = if (count == 1) {
                        "$firstName liked your post"
                    } else {
                        "$firstName and ${count - 1} others liked your post"
                    }

                    notifications += SocialNotificationItem(
                        id = "likes:$postId",
                        type = "LIKE",
                        actorAccountId = firstActor?.id,
                        actorName = firstName,
                        actorUsername = firstActor?.username.orEmpty(),
                        message = message,
                        preview = post.notificationPreview(),
                        createdAt = newestLikes.firstOrNull()?.createdAt
                            ?: post.createdAt,
                        relatedPostId = postId
                    )
                }

            // -----------------------------------------
            // REPLIES AND MENTIONS
            // -----------------------------------------

            posts.forEach { post ->

                if (
                    !post.isNotificationRenderable() ||
                    post.authorAccountId == accountId ||
                    post.parentPostId.isNullOrBlank()
                ) {
                    return@forEach
                }

                val parent = postsById[post.parentPostId]
                    ?.takeIf { it.isNotificationRenderable() }
                    ?: return@forEach

                val isReplyToYourContent =
                    parent.authorAccountId == accountId

                val mentionsYou =
                    cleanHandle.isNotBlank() &&
                        post.content.contains(
                            "@$cleanHandle",
                            ignoreCase = true
                        )

                if (!isReplyToYourContent && !mentionsYou) {
                    return@forEach
                }

                val actor = accountsById[post.authorAccountId]
                val actorName = actor?.displayName ?: "Someone"

                val type = if (mentionsYou) {
                    "MENTION"
                } else {
                    "REPLY"
                }

                val message = when {
                    mentionsYou ->
                        "$actorName mentioned you in a reply"

                    parent.postType.equals(
                        "COMMENT",
                        ignoreCase = true
                    ) ||
                        parent.postType.equals(
                            "REPLY",
                            ignoreCase = true
                        ) ->
                        "$actorName replied to your comment"

                    else ->
                        "$actorName replied to your post"
                }

                notifications += SocialNotificationItem(
                    id = "post:${post.id}",
                    type = type,
                    actorAccountId = actor?.id,
                    actorName = actorName,
                    actorUsername = actor?.username.orEmpty(),
                    message = message,
                    preview = post.notificationPreview(),
                    createdAt = post.createdAt,
                    relatedPostId = post.id
                )
            }

            // -----------------------------------------
            // TOP-LEVEL POST MENTIONS
            // -----------------------------------------

            if (cleanHandle.isNotBlank()) {
                posts.forEach { post ->

                    if (
                        !post.isNotificationRenderable() ||
                        post.authorAccountId == accountId ||
                        !post.parentPostId.isNullOrBlank()
                    ) {
                        return@forEach
                    }

                    val mentionsYou = post.content.contains(
                        "@$cleanHandle",
                        ignoreCase = true
                    )

                    if (!mentionsYou) {
                        return@forEach
                    }

                    val actor = accountsById[post.authorAccountId]

                    notifications += SocialNotificationItem(
                        id = "post:${post.id}",
                        type = "MENTION",
                        actorAccountId = actor?.id,
                        actorName = actor?.displayName ?: "Someone",
                        actorUsername = actor?.username.orEmpty(),
                        message = "${actor?.displayName ?: "Someone"} mentioned you in a post",
                        preview = post.notificationPreview(),
                        createdAt = post.createdAt,
                        relatedPostId = post.id
                    )
                }
            }

            // A post that both replies to you and mentions you should
            // appear once, as a mention.
            notifications
                .associateBy { it.id }
                .values
                .sortedByDescending { it.createdAt }
        }
    }
}

private fun PostEntity.isNotificationRenderable(): Boolean {
    return !isDeleted &&
        (
            content.isNotBlank() ||
                !mediaReferenceId.isNullOrBlank()
            )
}

private fun PostEntity.notificationPreview(): String {
    return content.takeIf { it.isNotBlank() }
        ?: if (!mediaReferenceId.isNullOrBlank()) {
            "Photo or GIF attachment"
        } else {
            ""
        }
}

/**
 * Global notification mute preference.
 *
 * Muting suppresses SocialSim system notifications, but does not
 * delete or hide notifications inside the app.
 */
object SocialNotificationMuteStore {

    private const val PREFS_NAME =
        "socialsim_notification_preferences"

    private const val KEY_MUTED =
        "social_notifications_muted"

    fun isMuted(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )
            .getBoolean(KEY_MUTED, false)
    }

    fun setMuted(
        context: Context,
        muted: Boolean
    ) {
        context.applicationContext
            .getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )
            .edit()
            .putBoolean(KEY_MUTED, muted)
            .apply()
    }
}
