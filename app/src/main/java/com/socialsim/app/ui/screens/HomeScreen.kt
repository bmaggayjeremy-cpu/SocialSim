package com.socialsim.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.model.FeedPost
import com.socialsim.app.data.repository.FeedComment
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.ActiveIdentityStore
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore
) {
    val feedPosts by postRepository.publicTimeline
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val selectedAccountId = activeAccountIdValue.orEmpty()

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

        item {
            Text(
                text = if (selectedAccountId.isBlank()) {
                    "Select a Main or Alt identity in Profile before interacting."
                } else {
                    "Interacting as your selected Main/Alt identity."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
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
                FeedPostCard(
                    feedPost = feedPost,
                    postRepository = postRepository,
                    selectedAccountId = selectedAccountId
                )
            }
        }
    }
}

@Composable
private fun FeedPostCard(
    feedPost: FeedPost,
    postRepository: PostRepository,
    selectedAccountId: String
) {
    val post = feedPost.post

    val displayName = feedPost.authorCharacter?.displayName
        ?: feedPost.author?.displayName
        ?: "Unknown account"

    val username = feedPost.authorCharacter?.username
        ?: feedPost.author?.username
        ?: "unknown"

    val likedFlow = remember(post.id, selectedAccountId) {
        if (selectedAccountId.isBlank()) {
            flowOf(false)
        } else {
            postRepository.isLiked(post.id, selectedAccountId)
        }
    }

    val isLiked by likedFlow.collectAsStateWithLifecycle(
        initialValue = false
    )

    val mediaUriFlow = remember(post.mediaReferenceId) {
        postRepository.mediaUriForPost(post.mediaReferenceId)
    }

    val mediaUri by mediaUriFlow.collectAsStateWithLifecycle(
        initialValue = null
    )

    val mediaBitmap = remember(mediaUri) {
        mediaUri?.let { path ->
            BitmapFactory.decodeFile(path)
        }
    }

    val coroutineScope = rememberCoroutineScope()

    var showComments by rememberSaveable(post.id) {
        mutableStateOf(false)
    }

    var statusMessage by remember(post.id) {
        mutableStateOf<String?>(null)
    }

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
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "@$username",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (post.content.isNotBlank()) {
                Text(
                    text = post.content,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            mediaBitmap?.let { bitmap ->
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Post image",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentScale = ContentScale.Fit
                )
            }

            Text(
                text = "${post.postType} · ${formatPostDate(post.createdAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    enabled = selectedAccountId.isNotBlank(),
                    onClick = {
                        coroutineScope.launch {
                            try {
                                postRepository.toggleLike(
                                    postId = post.id,
                                    accountId = selectedAccountId
                                )
                                statusMessage = null
                            } catch (exception: Exception) {
                                statusMessage = exception.message
                                    ?: "Unable to update like."
                            }
                        }
                    }
                ) {
                    Text(
                        if (isLiked) {
                            "Liked (${post.likeCount})"
                        } else {
                            "Like (${post.likeCount})"
                        }
                    )
                }

                TextButton(
                    onClick = {
                        showComments = !showComments
                    }
                ) {
                    Text("Comments (${post.replyCount})")
                }
            }

            statusMessage?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (showComments) {
                CommentSection(
                    parentPostId = post.id,
                    postRepository = postRepository,
                    selectedAccountId = selectedAccountId
                )
            }
        }
    }
}

@Composable
private fun CommentSection(
    parentPostId: String,
    postRepository: PostRepository,
    selectedAccountId: String
) {
    val comments by postRepository.commentsForPost(parentPostId)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val coroutineScope = rememberCoroutineScope()

    var commentText by rememberSaveable(parentPostId) {
        mutableStateOf("")
    }

    var replyTargetId by rememberSaveable(parentPostId) {
        mutableStateOf(parentPostId)
    }

    var replyTargetLabel by rememberSaveable(parentPostId) {
        mutableStateOf("the post")
    }

    var statusMessage by remember(parentPostId) {
        mutableStateOf<String?>(null)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Comments and replies",
            style = MaterialTheme.typography.titleSmall
        )

        if (comments.isEmpty()) {
            Text(
                text = "No comments yet. Start the conversation.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }

        comments.forEach { comment ->
            CommentRow(
                comment = comment,
                postRepository = postRepository,
                onReply = {
                    replyTargetId = comment.post.id
                    replyTargetLabel =
                        comment.authorCharacter?.displayName
                            ?: comment.author?.displayName
                            ?: "this comment"
                }
            )
        }

        if (replyTargetId != parentPostId) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Replying to $replyTargetLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.width(8.dp))

                TextButton(
                    onClick = {
                        replyTargetId = parentPostId
                        replyTargetLabel = "the post"
                    }
                ) {
                    Text("Cancel")
                }
            }
        }

        OutlinedTextField(
            value = commentText,
            onValueChange = {
                commentText = it
                statusMessage = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = {
                Text(
                    if (replyTargetId == parentPostId) {
                        "Write a comment"
                    } else {
                        "Write a reply"
                    }
                )
            },
            minLines = 2,
            maxLines = 4
        )

        Button(
            enabled = selectedAccountId.isNotBlank() &&
                commentText.isNotBlank(),
            onClick = {
                val textToSend = commentText
                val targetId = replyTargetId

                coroutineScope.launch {
                    try {
                        postRepository.createComment(
                            parentPostId = targetId,
                            accountId = selectedAccountId,
                            characterId = null,
                            content = textToSend
                        )

                        commentText = ""
                        replyTargetId = parentPostId
                        replyTargetLabel = "the post"
                        statusMessage = null
                    } catch (exception: Exception) {
                        statusMessage = exception.message
                            ?: "Unable to publish comment."
                    }
                }
            }
        ) {
            Text(
                if (replyTargetId == parentPostId) {
                    "Post comment"
                } else {
                    "Post reply"
                }
            )
        }

        statusMessage?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun CommentRow(
    comment: FeedComment,
    postRepository: PostRepository,
    onReply: () -> Unit
) {
    val replies by postRepository
        .commentsForPost(comment.post.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val displayName = comment.authorCharacter?.displayName
        ?: comment.author?.displayName
        ?: "Unknown account"

    val username = comment.authorCharacter?.username
        ?: comment.author?.username
        ?: "unknown"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = "$displayName (@$username)",
            style = MaterialTheme.typography.labelMedium
        )

        Text(
            text = comment.post.content,
            style = MaterialTheme.typography.bodyMedium
        )

        TextButton(
            onClick = onReply
        ) {
            Text("Reply")
        }

        replies.forEach { reply ->
            val replyName = reply.authorCharacter?.displayName
                ?: reply.author?.displayName
                ?: "Unknown account"

            Column(
                modifier = Modifier.padding(
                    start = 18.dp,
                    bottom = 6.dp
                ),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "↳ $replyName",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = reply.post.content,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun formatPostDate(timestamp: Long): String {
    return DateFormat.getDateTimeInstance(
        DateFormat.MEDIUM,
        DateFormat.SHORT
    ).format(Date(timestamp))
}
