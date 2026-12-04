package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.model.FeedPost
import com.socialsim.app.data.repository.PostRepository
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(
    postRepository: PostRepository
) {
    val feedPosts by postRepository.publicTimeline.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(
            top = 20.dp,
            bottom = 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScreenHeading(
                title = "Home",
                subtitle = "Public posts from your SocialSim world"
            )
        }

        if (feedPosts.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "Your timeline is empty",
                    description = "Public posts will appear here as soon as an account shares something."
                )
            }
        } else {
            items(
                items = feedPosts,
                key = { it.post.id }
            ) { feedPost ->
                FeedPostCard(feedPost = feedPost)
            }
        }
    }
}

@Composable
private fun FeedPostCard(
    feedPost: FeedPost
) {
    val post = feedPost.post
    val characterAuthor = feedPost.authorCharacter
    val accountAuthor = feedPost.author

    val displayName = characterAuthor?.displayName
        ?: accountAuthor?.displayName
        ?: "Unknown account"

    val username = characterAuthor?.username
        ?: accountAuthor?.username
        ?: "unknown"

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "@$username",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (post.content.isNotBlank()) {
                Text(
                    text = post.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            } else {
                Text(
                    text = "This post has no text content.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "${post.postType} · ${formatPostDate(post.createdAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "♥ ${post.likeCount}    ↻ ${post.repostCount}    Replies ${post.replyCount}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatPostDate(timestamp: Long): String {
    return DateFormat.getDateTimeInstance(
        DateFormat.MEDIUM,
        DateFormat.SHORT
    ).format(Date(timestamp))
}
