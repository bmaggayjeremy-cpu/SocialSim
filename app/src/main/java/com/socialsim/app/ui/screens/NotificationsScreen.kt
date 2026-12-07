
package com.socialsim.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.repository.NotificationRepository
import com.socialsim.app.data.repository.SocialNotificationItem
import com.socialsim.app.data.repository.SocialNotificationMuteStore
import com.socialsim.app.data.repository.UnreadCountRepository

@Composable
fun NotificationsScreen(
    accountId: String,
    accountHandle: String,
    repository: NotificationRepository,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenPost: (String) -> Unit
) {
    val context = LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val unreadCountRepository = remember(database, context) {
        UnreadCountRepository(
            database = database,
            context = context.applicationContext
        )
    }

    /*
     * Reading the notification screen marks only this account's
     * notifications as read. Re-entering under another identity
     * performs a separate account-specific read update.
     */
    LaunchedEffect(accountId) {
        if (accountId.isNotBlank()) {
            unreadCountRepository.markNotificationsRead(accountId)
        }
    }

    val notifications by repository
        .observeNotifications(
            accountId = accountId,
            accountHandle = accountHandle
        )
        .collectAsStateWithLifecycle(
            initialValue = emptyList()
        )

    /*
     * The live timeline contains only non-archived posts.
     * Using it here prevents stale notification data from making
     * deleted, archived, or missing posts appear clickable.
     */
    val availablePosts by database.postDao()
        .getTimeline()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val postsById = remember(availablePosts) {
        availablePosts.associateBy { it.id }
    }

    var isMuted by remember(context) {
        mutableStateOf(
            SocialNotificationMuteStore.isMuted(context)
        )
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onBack
            ) {
                Text("Back")
            }

            Spacer(
                modifier = Modifier.width(8.dp)
            )

            Text(
                text = "Notifications",
                style = MaterialTheme.typography.titleLarge
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 16.dp,
                    vertical = 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Mute notifications",
                    style = MaterialTheme.typography.titleSmall
                )

                Text(
                    text = if (isMuted) {
                        "System notifications are muted. In-app alerts remain visible."
                    } else {
                        "SocialSim can show system notifications."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Switch(
                checked = isMuted,
                onCheckedChange = { muted ->
                    isMuted = muted
                    SocialNotificationMuteStore.setMuted(
                        context = context,
                        muted = muted
                    )
                }
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant
        )

        if (notifications.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Nothing to see yet",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = "Likes, replies, and mentions for this account will appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = notifications,
                    key = { it.id }
                ) { notification ->
                    val relatedPost = notification.relatedPostId
                        .takeIf { it.isNotBlank() }
                        ?.let { postsById[it] }

                    NotificationRow(
                        notification = notification,
                        relatedPost = relatedPost,
                        onOpenProfile = onOpenProfile,
                        onOpenPost = onOpenPost
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(
    notification: SocialNotificationItem,
    relatedPost: PostEntity?,
    onOpenProfile: (String) -> Unit,
    onOpenPost: (String) -> Unit
) {
    val symbol = when (notification.type) {
        "LIKE" -> "♥"
        "MENTION" -> "@"
        else -> "↩"
    }

    val hasValidRelatedPost = relatedPost != null &&
        !relatedPost.isDeleted &&
        (
            relatedPost.content.isNotBlank() ||
                !relatedPost.mediaReferenceId.isNullOrBlank()
            )

    val postPreview = relatedPost?.let { post ->
        when {
            post.content.isNotBlank() -> post.content
            !post.mediaReferenceId.isNullOrBlank() ->
                "Photo or GIF attachment"
            else -> ""
        }
    }.orEmpty()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clickable(
                enabled = hasValidRelatedPost
            ) {
                relatedPost?.id
                    ?.takeIf { it.isNotBlank() }
                    ?.let(onOpenPost)
            }
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = symbol,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleLarge
                )

                Spacer(
                    modifier = Modifier.width(12.dp)
                )

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = notification.message,
                        style = MaterialTheme.typography.bodyLarge
                    )

                    Text(
                        text = DateUtils.getRelativeTimeSpanString(
                            notification.createdAt,
                            System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS
                        ).toString(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            if (postPreview.isNotBlank()) {
                Text(
                    text = postPreview,
                    modifier = Modifier.padding(
                        start = 32.dp,
                        top = 8.dp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (!notification.relatedPostId.isBlank()) {
                Text(
                    text = "This post is no longer available.",
                    modifier = Modifier.padding(
                        start = 32.dp,
                        top = 8.dp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (!notification.actorAccountId.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        onOpenProfile(
                            notification.actorAccountId
                        )
                    }
                ) {
                    Text(
                        text = "@${notification.actorUsername.ifBlank { "account" }}"
                    )
                }
            }
        }
    }
}
