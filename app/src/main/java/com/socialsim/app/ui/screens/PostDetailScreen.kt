package com.socialsim.app.ui.screens

import android.net.Uri
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.PostViewStore
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val PostDetailBlue = Color(0xFF1D9BF0)
private val PostDetailMuted = Color(0xFF71767B)
private val PostDetailDivider = Color(0xFF2F3336)
private val PostDetailPink = Color(0xFFF91880)

@Composable
fun PostDetailScreen(
    postId: String,
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }
    val viewStore = remember(context) {
        PostViewStore(context.applicationContext)
    }
    val scope = rememberCoroutineScope()
    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    var post by remember(postId) { mutableStateOf<PostEntity?>(null) }
    var author by remember(postId) { mutableStateOf<AccountEntity?>(null) }
    var authorCharacter by remember(postId) { mutableStateOf<CharacterEntity?>(null) }
    var activeCharacterId by remember(activeAccountId) { mutableStateOf<String?>(null) }
    var replyText by remember(postId) { mutableStateOf("") }
    var statusMessage by remember(postId) { mutableStateOf<String?>(null) }
    var isSending by remember(postId) { mutableStateOf(false) }

    LaunchedEffect(postId) {
        post = database.postDao().getById(postId)?.takeIf { !it.isDeleted }
        val loadedPost = post
        if (loadedPost != null) {
            author = database.accountDao().getById(loadedPost.authorAccountId)
            authorCharacter = loadedPost.authorCharacterId?.let {
                database.characterDao().getById(it)
            }
        }
    }

    LaunchedEffect(activeAccountId) {
        activeCharacterId = null
        val accountId = activeAccountId ?: return@LaunchedEffect
        val link = database.characterAccountLinkDao().getByAccountId(accountId)
        activeCharacterId = link?.characterId?.takeIf {
            database.characterDao().getById(it)?.isActive == true
        }
    }

    LaunchedEffect(postId, activeAccountId) {
        val viewer = activeAccountId ?: return@LaunchedEffect
        try {
            viewStore.recordView(postId, viewer)
        } catch (_: Exception) {
            // The post remains readable if view persistence is temporarily unavailable.
        }
    }

    val comments by postRepository.commentsForPost(postId)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val viewCount by remember(postId) {
        viewStore.observeViewCount(postId)
    }.collectAsStateWithLifecycle(initialValue = 0)
    val isLiked by if (activeAccountId.isNullOrBlank()) {
        remember(postId) { kotlinx.coroutines.flow.flowOf(false) }
            .collectAsStateWithLifecycle(initialValue = false)
    } else {
        remember(postId, activeAccountId) {
            postRepository.isLiked(postId, activeAccountId!!)
        }.collectAsStateWithLifecycle(initialValue = false)
    }
    val mediaUri by remember(post?.mediaReferenceId) {
        postRepository.mediaUriForPost(post?.mediaReferenceId)
    }.collectAsStateWithLifecycle(initialValue = null)

    // The parent Scaffold already accounts for the status and navigation bars.
    // IME padding belongs here so the composer remains above the keyboard.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .background(Color.Black)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = "Post",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        HorizontalDivider(color = PostDetailDivider)

        when {
            post == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("This post is unavailable.", color = Color.White)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onBack) { Text("Go back") }
                    }
                }
            }
            else -> {
                val currentPost = post!!
                val authorName = authorCharacter?.displayName ?: author?.displayName ?: "Unknown account"
                val username = author?.username ?: "unknown"
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF263238)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(authorName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(authorName, color = Color.White, fontWeight = FontWeight.Bold)
                                    Text("@$username", color = PostDetailMuted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (currentPost.content.isNotBlank()) {
                                Text(
                                    currentPost.content,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(top = 16.dp)
                                )
                            }
                            if (!mediaUri.isNullOrBlank()) {
                                Spacer(Modifier.height(12.dp))
                                AndroidView(
                                    modifier = Modifier.fillMaxWidth().height(260.dp).clip(MaterialTheme.shapes.medium),
                                    factory = { viewContext ->
                                        ImageView(viewContext).apply {
                                            scaleType = ImageView.ScaleType.CENTER_CROP
                                        }
                                    },
                                    update = { imageView ->
                                        try {
                                            imageView.setImageURI(Uri.parse(mediaUri))
                                        } catch (_: Exception) {
                                            imageView.setImageDrawable(null)
                                        }
                                    }
                                )
                            }
                            Text(
                                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                    .format(Date(currentPost.createdAt)),
                                color = PostDetailMuted,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 16.dp)
                            )
                            HorizontalDivider(color = PostDetailDivider, modifier = Modifier.padding(top = 14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${currentPost.replyCount} Replies", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${currentPost.repostCount} Reposts", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${currentPost.likeCount} Likes", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                            HorizontalDivider(color = PostDetailDivider)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { statusMessage = "Write a reply below." }) {
                                    Icon(Icons.Default.ChatBubbleOutline, contentDescription = "Reply", tint = PostDetailMuted)
                                }
                                IconButton(
                                    enabled = !activeAccountId.isNullOrBlank(),
                                    onClick = {
                                        val viewer = activeAccountId ?: return@IconButton
                                        scope.launch {
                                            try {
                                                val created = postRepository.repost(postId, viewer, activeCharacterId)
                                                if (created) post = post?.copy(repostCount = (post?.repostCount ?: 0) + 1)
                                                statusMessage = if (created) "Reposted." else "You already reposted this."
                                            } catch (e: Exception) { statusMessage = e.message ?: "Could not repost." }
                                        }
                                    }
                                ) { Icon(Icons.Default.Repeat, contentDescription = "Repost", tint = PostDetailMuted) }
                                IconButton(
                                    enabled = !activeAccountId.isNullOrBlank(),
                                    onClick = {
                                        val viewer = activeAccountId ?: return@IconButton
                                        scope.launch {
                                            try {
                                                postRepository.toggleLike(postId, viewer)
                                                val delta = if (isLiked) -1 else 1
                                                post = post?.copy(likeCount = ((post?.likeCount ?: 0) + delta).coerceAtLeast(0))
                                            } catch (e: Exception) { statusMessage = e.message ?: "Could not update like." }
                                        }
                                    }
                                ) {
                                    Icon(
                                        if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = "Like",
                                        tint = if (isLiked) PostDetailPink else PostDetailMuted
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Visibility, contentDescription = "Views", tint = PostDetailMuted, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(viewCount.toString(), color = PostDetailMuted, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            statusMessage?.let {
                                Text(it, color = PostDetailBlue, style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider(color = PostDetailDivider)
                            Text(
                                "Replies",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                            )
                        }
                    }
                    items(comments, key = { it.post.id }) { comment ->
                        val commentName = comment.authorCharacter?.displayName
                            ?: comment.author?.displayName ?: "Unknown account"
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF263238)), contentAlignment = Alignment.Center) {
                                    Text(commentName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(9.dp))
                                Column {
                                    Text(commentName, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text("@${comment.author?.username ?: "unknown"}", color = PostDetailMuted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text(comment.post.content, color = Color.White, modifier = Modifier.padding(start = 43.dp, top = 7.dp))
                            Text(
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(comment.post.createdAt)),
                                color = PostDetailMuted,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 43.dp, top = 4.dp)
                            )
                        }
                        PostNestedReplies(
                            parentCommentId = comment.post.id,
                            postRepository = postRepository
                        )
                        HorizontalDivider(color = PostDetailDivider)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Post your reply") },
                        maxLines = 4,
                        enabled = !isSending
                    )
                    IconButton(
                        enabled = replyText.isNotBlank() && !activeAccountId.isNullOrBlank() && !isSending,
                        onClick = {
                            val viewer = activeAccountId ?: return@IconButton
                            val content = replyText.trim()
                            isSending = true
                            scope.launch {
                                try {
                                    postRepository.createComment(postId, viewer, activeCharacterId, content)
                                    replyText = ""
                                    post = post?.copy(replyCount = (post?.replyCount ?: 0) + 1)
                                    statusMessage = null
                                } catch (e: Exception) {
                                    statusMessage = e.message ?: "Could not send reply."
                                } finally {
                                    isSending = false
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "Send reply", tint = if (replyText.isNotBlank()) PostDetailBlue else PostDetailMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun PostNestedReplies(
    parentCommentId: String,
    postRepository: PostRepository
) {
    val replies by postRepository.commentsForPost(parentCommentId)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    replies.forEach { reply ->
        val name = reply.authorCharacter?.displayName
            ?: reply.author?.displayName ?: "Unknown account"
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 54.dp, end = 16.dp, top = 5.dp, bottom = 9.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF263238)), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                Text(reply.post.content, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
