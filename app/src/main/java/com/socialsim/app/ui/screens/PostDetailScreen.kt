// Part 1 of 3
package com.socialsim.app.ui.screens

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.runtime.mutableStateListOf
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
import com.socialsim.app.data.repository.PostMediaRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.ui.components.PostBookmarkButton
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date

private val PostDetailBlue = Color(0xFF1D9BF0)
private val PostDetailMuted = Color(0xFF71767B)
private val PostDetailDivider = Color(0xFF2F3336)
private val PostDetailPink = Color(0xFFF91880)
private val PostDetailGreen = Color(0xFF00BA7C)

@Composable
fun PostDetailScreen(
    postId: String,
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore,
    onBack: () -> Unit,
    postMediaRepository: PostMediaRepository? = null,
    onOpenPost: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }
    val mediaRepository = remember(context, database, postMediaRepository) {
        postMediaRepository
            ?: PostMediaRepository(context.applicationContext, database)
    }
    val viewStore = remember(context) {
        PostViewStore(context.applicationContext)
    }

    var currentPostId by remember(postId) {
        mutableStateOf(postId)
    }

    val internalThreadStack = remember(postId) {
        mutableStateListOf<String>()
    }

    fun openThread(targetPostId: String) {
        if (targetPostId.isBlank()) return

        if (onOpenPost != null) {
            onOpenPost(targetPostId)
        } else {
            internalThreadStack.add(currentPostId)
            currentPostId = targetPostId
        }
    }

    fun handleBack() {
        if (onOpenPost == null && internalThreadStack.isNotEmpty()) {
            currentPostId = internalThreadStack.removeAt(
                internalThreadStack.lastIndex
            )
        } else {
            onBack()
        }
    }

    BackHandler(
        enabled = onOpenPost == null &&
            internalThreadStack.isNotEmpty()
    ) {
        handleBack()
    }

    val scope = rememberCoroutineScope()

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val followRepository = remember(database) {
        FollowRepository(
            accountDao = database.accountDao(),
            followDao = database.followDao()
        )
    }

    val followingIds by remember(
        followRepository,
        activeAccountId
    ) {
        if (activeAccountId.isNullOrBlank()) {
            flowOf(emptySet())
        } else {
            followRepository.followingIds(activeAccountId!!)
        }
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    var post by remember(currentPostId) {
        mutableStateOf<PostEntity?>(null)
    }

    var author by remember(currentPostId) {
        mutableStateOf<AccountEntity?>(null)
    }

    var authorCharacter by remember(currentPostId) {
        mutableStateOf<CharacterEntity?>(null)
    }

    var activeCharacterId by remember(activeAccountId) {
        mutableStateOf<String?>(null)
    }

    var replyText by remember(currentPostId) {
        mutableStateOf("")
    }

    var selectedMediaUri by remember(currentPostId) {
        mutableStateOf<Uri?>(null)
    }

    var statusMessage by remember(currentPostId) {
        mutableStateOf<String?>(null)
    }

    var isSending by remember(currentPostId) {
        mutableStateOf(false)
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        selectedMediaUri = uri
        if (uri != null) {
            statusMessage = null
        }
    }

    LaunchedEffect(currentPostId) {
        post = database.postDao()
            .getById(currentPostId)
            ?.takeIf { candidate ->
                !candidate.isDeleted &&
                    (
                        candidate.content.isNotBlank() ||
                            !candidate.mediaReferenceId.isNullOrBlank()
                    )
            }

        val current = post

        author = current?.let {
            database.accountDao().getById(it.authorAccountId)
        }

        authorCharacter = current?.authorCharacterId?.let {
            database.characterDao().getById(it)
        }
    }

    LaunchedEffect(activeAccountId) {
        activeCharacterId = null

        val accountId = activeAccountId
            ?: return@LaunchedEffect

        val link = database.characterAccountLinkDao()
            .getByAccountId(accountId)

        activeCharacterId = link?.characterId?.takeIf {
            database.characterDao().getById(it)?.isActive == true
        }
    }

    LaunchedEffect(currentPostId, activeAccountId) {
        val viewer = activeAccountId
            ?: return@LaunchedEffect

        try {
            viewStore.recordView(currentPostId, viewer)
        } catch (_: Exception) {
            // A view-count write must never block reading the post.
        }
    }

    val comments by postRepository
        .commentsForPost(currentPostId)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val visibleComments = remember(
        comments,
        followingIds,
        activeAccountId,
        currentPostId
    ) {
        comments.filter { comment ->
            val reply = comment.post

            reply.parentPostId == currentPostId &&
                (
                    reply.content.isNotBlank() ||
                        !reply.mediaReferenceId.isNullOrBlank()
                ) &&
                (
                    comment.author?.id?.let { it in followingIds } == true ||
                        reply.likeCount > 0 ||
                        reply.authorAccountId == activeAccountId
                )
        }
    }

    val viewCount by viewStore
        .observeViewCount(currentPostId)
        .collectAsStateWithLifecycle(initialValue = 0)

    val isLiked by if (activeAccountId.isNullOrBlank()) {
        remember(currentPostId) {
            flowOf(false)
        }.collectAsStateWithLifecycle(initialValue = false)
    } else {
        remember(currentPostId, activeAccountId) {
            postRepository.isLiked(
                currentPostId,
                activeAccountId!!
            )
        }.collectAsStateWithLifecycle(initialValue = false)
    }

    val accountReposts by if (activeAccountId.isNullOrBlank()) {
        remember(currentPostId) {
            flowOf<List<PostEntity>>(emptyList())
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    } else {
        remember(postRepository, activeAccountId) {
            postRepository.repostsForAccount(activeAccountId!!)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    }

    val isReposted = accountReposts.any {
        it.quotedPostId == currentPostId
    }

    val mediaUri by postRepository
        .mediaUriForPost(post?.mediaReferenceId)
        .collectAsStateWithLifecycle(initialValue = null)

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
            IconButton(
                onClick = { handleBack() }
            ) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }

            Text(
                "Post",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        HorizontalDivider(color = PostDetailDivider)

        when {
            post == null -> {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "This post is unavailable.",
                            color = Color.White
                        )

                        Spacer(Modifier.height(10.dp))

                        Button(
                            onClick = { handleBack() }
                        ) {
                            Text("Go back")
                        }
                    }
                }
            }

            else -> {
                val currentPost = post!!

                val authorName =
                    authorCharacter?.displayName
                        ?: author?.displayName
                        ?: "Unknown account"

                val username =
                    authorCharacter?.username
                        ?: author?.username
                        ?: "unknown"

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AvatarCircle(authorName, 44)

                                Spacer(Modifier.width(10.dp))

                                Column {
                                    Text(
                                        authorName,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Text(
                                        "@$username",
                                        color = PostDetailMuted,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            if (currentPost.content.isNotBlank()) {
                                Text(
                                    currentPost.content,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(top = 15.dp)
                                )
                            }

                            if (!mediaUri.isNullOrBlank()) {
                                PostMediaPreview(
                                    mediaUri!!,
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .height(260.dp)
                                )
                            }

                            Text(
                                DateFormat.getDateTimeInstance(
                                    DateFormat.MEDIUM,
                                    DateFormat.SHORT
                                ).format(Date(currentPost.createdAt)),
                                color = PostDetailMuted,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 15.dp)
                            )

                            HorizontalDivider(
                                color = PostDetailDivider,
                                modifier = Modifier.padding(top = 13.dp)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${currentPost.replyCount} Replies",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    "${currentPost.repostCount} Reposts",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    "${currentPost.likeCount} Likes",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            HorizontalDivider(color = PostDetailDivider)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ActionCount(
                                    Icons.Default.ChatBubbleOutline,
                                    currentPost.replyCount,
                                    "Reply",
                                    PostDetailMuted
                                ) {
                                    statusMessage = "Write a reply below."
                                }

                                ActionCount(
                                    Icons.Default.Repeat,
                                    currentPost.repostCount,
                                    "Repost",
                                    if (isReposted) {
                                        PostDetailGreen
                                    } else {
                                        PostDetailMuted
                                    }
                                ) {
                                    val viewer = activeAccountId
                                        ?: return@ActionCount

                                    scope.launch {
                                        try {
                                            val created = postRepository.repost(
                                                currentPostId,
                                                viewer,
                                                activeCharacterId
                                            )

                                            if (created) {
                                                post = post?.copy(
                                                    repostCount =
                                                        (post?.repostCount ?: 0) + 1
                                                )
                                            }

                                            statusMessage =
                                                if (created) {
                                                    "Reposted."
                                                } else {
                                                    "You already reposted this."
                                                }
                                        } catch (e: Exception) {
                                            statusMessage =
                                                e.message ?: "Could not repost."
                                        }
                                    }
                                }

                                ActionCount(
                                    if (isLiked) {
                                        Icons.Default.Favorite
                                    } else {
                                        Icons.Default.FavoriteBorder
                                    },
                                    currentPost.likeCount,
                                    "Like",
                                    if (isLiked) {
                                        PostDetailPink
                                    } else {
                                        PostDetailMuted
                                    }
                                ) {
                                    val viewer = activeAccountId
                                        ?: return@ActionCount

                                    scope.launch {
                                        try {
                                            postRepository.toggleLike(
                                                currentPostId,
                                                viewer
                                            )

                                            val delta =
                                                if (isLiked) -1 else 1

                                            post = post?.copy(
                                                likeCount = (
                                                    (post?.likeCount ?: 0) + delta
                                                ).coerceAtLeast(0)
                                            )
                                        } catch (e: Exception) {
                                            statusMessage =
                                                e.message ?: "Could not update like."
                                        }
                                    }
                                }

                                PostBookmarkButton(
                                    postId = currentPostId,
                                    accountId = activeAccountId.orEmpty()
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Visibility,
                                        contentDescription = "Views",
                                        tint = PostDetailMuted,
                                        modifier = Modifier.size(19.dp)
                                    )

                                    Spacer(Modifier.width(4.dp))

                                    Text(
                                        viewCount.toString(),
                                        color = PostDetailMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }

                            statusMessage?.let {
                                Text(
                                    it,
                                    color = PostDetailBlue,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            HorizontalDivider(color = PostDetailDivider)

                            Text(
                                "Replies",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(
                                    top = 10.dp,
                                    bottom = 5.dp
                                )
                            )
                        }
                    }

                    items(
                        visibleComments,
                        key = { it.post.id }
                    ) { comment ->
                        ReplyPostCard(
                            comment = comment,
                            parentHandle = username,
                            activeAccountId = activeAccountId,
                            activeCharacterId = activeCharacterId,
                            postRepository = postRepository,
                            viewStore = viewStore,
                            onOpenPost = { openThread(it) },
                            onMessage = { statusMessage = it }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (selectedMediaUri != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Image/GIF attached",
                                color = PostDetailBlue,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )

                            Text(
                                "Remove",
                                color = PostDetailMuted,
                                modifier = Modifier
                                    .clickable {
                                        selectedMediaUri = null
                                    }
                                    .padding(8.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            enabled = !isSending,
                            onClick = {
                                mediaPicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            }
                        ) {
                            Icon(
                                Icons.Default.Image,
                                contentDescription = "Attach image or GIF",
                                tint = PostDetailBlue
                            )
                        }

                        OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text("Post your reply")
                            },
                            maxLines = 4,
                            enabled = !isSending
                        )

                        IconButton(
                            enabled = (
                                replyText.isNotBlank() ||
                                    selectedMediaUri != null
                                ) &&
                                !activeAccountId.isNullOrBlank() &&
                                !isSending,
                            onClick = {
                                val viewer = activeAccountId
                                    ?: return@IconButton

                                val content = replyText.trim()
                                val attachment = selectedMediaUri

                                isSending = true

                                scope.launch {
                                    try {
                                        val mediaId = attachment?.let {
                                            mediaRepository.createReplyMediaReference(
                                                accountId = viewer,
                                                characterId = activeCharacterId,
                                                selectedMediaUri = it
                                            )
                                        }

                                        postRepository.createComment(
                                            parentPostId = currentPostId,
                                            accountId = viewer,
                                            characterId = activeCharacterId,
                                            content = content,
                                            mediaReferenceId = mediaId
                                        )

                                        replyText = ""
                                        selectedMediaUri = null

                                        post = post?.copy(
                                            replyCount =
                                                (post?.replyCount ?: 0) + 1
                                        )

                                        statusMessage = null
                                    } catch (e: Exception) {
                                        statusMessage =
                                            e.message ?: "Could not send reply."
                                    } finally {
                                        isSending = false
                                    }
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.Send,
                                contentDescription = "Send reply",
                                tint = if (
                                    replyText.isNotBlank() ||
                                    selectedMediaUri != null
                                ) {
                                    PostDetailBlue
                                } else {
                                    PostDetailMuted
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
// Part 2 of 3
@Composable
private fun ReplyPostCard(
    comment: com.socialsim.app.data.repository.FeedComment,
    parentHandle: String,
    activeAccountId: String?,
    activeCharacterId: String?,
    postRepository: PostRepository,
    viewStore: PostViewStore,
    onOpenPost: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    val reply = comment.post

    val name =
        comment.authorCharacter?.displayName
            ?: comment.author?.displayName
            ?: "Unknown account"

    val handle =
        comment.authorCharacter?.username
            ?: comment.author?.username
            ?: "unknown"

    val isLiked by if (activeAccountId.isNullOrBlank()) {
        remember(reply.id) {
            flowOf(false)
        }.collectAsStateWithLifecycle(initialValue = false)
    } else {
        remember(reply.id, activeAccountId) {
            postRepository.isLiked(
                reply.id,
                activeAccountId!!
            )
        }.collectAsStateWithLifecycle(initialValue = false)
    }

    val reposts by if (activeAccountId.isNullOrBlank()) {
        remember(reply.id) {
            flowOf<List<PostEntity>>(emptyList())
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    } else {
        remember(postRepository, activeAccountId) {
            postRepository.repostsForAccount(activeAccountId!!)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    }

    val isReposted = reposts.any {
        it.quotedPostId == reply.id
    }

    val viewCount by viewStore
        .observeViewCount(reply.id)
        .collectAsStateWithLifecycle(initialValue = 0)

    val mediaUri by postRepository
        .mediaUriForPost(reply.mediaReferenceId)
        .collectAsStateWithLifecycle(initialValue = null)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onOpenPost(reply.id)
            }
            .padding(horizontal = 16.dp, vertical = 11.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarCircle(name, 36)

            Spacer(Modifier.width(9.dp))

            Column {
                Text(
                    name,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    "@$handle",
                    color = PostDetailMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Text(
            "Replying to @$parentHandle",
            color = PostDetailBlue,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(
                start = 45.dp,
                top = 7.dp
            )
        )

        if (reply.content.isNotBlank()) {
            Text(
                reply.content,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(
                    start = 45.dp,
                    top = 7.dp
                )
            )
        }

        if (!mediaUri.isNullOrBlank()) {
            PostMediaPreview(
                mediaUri!!,
                Modifier
                    .fillMaxWidth()
                    .padding(start = 45.dp, top = 9.dp)
                    .height(210.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 38.dp, top = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionCount(
                Icons.Default.ChatBubbleOutline,
                reply.replyCount,
                "Reply",
                PostDetailMuted
            ) {
                onOpenPost(reply.id)
            }

            ActionCount(
                Icons.Default.Repeat,
                reply.repostCount,
                "Repost",
                if (isReposted) {
                    PostDetailGreen
                } else {
                    PostDetailMuted
                }
            ) {
                val viewer = activeAccountId
                    ?: return@ActionCount

                scope.launch {
                    try {
                        val created = postRepository.repost(
                            reply.id,
                            viewer,
                            activeCharacterId
                        )

                        onMessage(
                            if (created) {
                                "Reply reposted."
                            } else {
                                "You already reposted this reply."
                            }
                        )
                    } catch (e: Exception) {
                        onMessage(
                            e.message ?: "Could not repost reply."
                        )
                    }
                }
            }

            ActionCount(
                if (isLiked) {
                    Icons.Default.Favorite
                } else {
                    Icons.Default.FavoriteBorder
                },
                reply.likeCount,
                "Like",
                if (isLiked) {
                    PostDetailPink
                } else {
                    PostDetailMuted
                }
            ) {
                val viewer = activeAccountId
                    ?: return@ActionCount

                scope.launch {
                    try {
                        postRepository.toggleLike(
                            reply.id,
                            viewer
                        )
                    } catch (e: Exception) {
                        onMessage(
                            e.message ?: "Could not update like."
                        )
                    }
                }
            }

            PostBookmarkButton(
                postId = reply.id,
                accountId = activeAccountId.orEmpty()
            )

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Visibility,
                    contentDescription = "Views",
                    tint = PostDetailMuted,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(Modifier.width(3.dp))

                Text(
                    viewCount.toString(),
                    color = PostDetailMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }

    HorizontalDivider(color = PostDetailDivider)
}
// Part 1 of 3
package com.socialsim.app.ui.screens

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.runtime.mutableStateListOf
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
import com.socialsim.app.data.repository.PostMediaRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.ui.components.PostBookmarkButton
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date

private val PostDetailBlue = Color(0xFF1D9BF0)
private val PostDetailMuted = Color(0xFF71767B)
private val PostDetailDivider = Color(0xFF2F3336)
private val PostDetailPink = Color(0xFFF91880)
private val PostDetailGreen = Color(0xFF00BA7C)

@Composable
fun PostDetailScreen(
    postId: String,
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore,
    onBack: () -> Unit,
    postMediaRepository: PostMediaRepository? = null,
    onOpenPost: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }
    val mediaRepository = remember(context, database, postMediaRepository) {
        postMediaRepository
            ?: PostMediaRepository(context.applicationContext, database)
    }
    val viewStore = remember(context) {
        PostViewStore(context.applicationContext)
    }

    var currentPostId by remember(postId) {
        mutableStateOf(postId)
    }

    val internalThreadStack = remember(postId) {
        mutableStateListOf<String>()
    }

    fun openThread(targetPostId: String) {
        if (targetPostId.isBlank()) return

        if (onOpenPost != null) {
            onOpenPost(targetPostId)
        } else {
            internalThreadStack.add(currentPostId)
            currentPostId = targetPostId
        }
    }

    fun handleBack() {
        if (onOpenPost == null && internalThreadStack.isNotEmpty()) {
            currentPostId = internalThreadStack.removeAt(
                internalThreadStack.lastIndex
            )
        } else {
            onBack()
        }
    }

    BackHandler(
        enabled = onOpenPost == null &&
            internalThreadStack.isNotEmpty()
    ) {
        handleBack()
    }

    val scope = rememberCoroutineScope()

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val followRepository = remember(database) {
        FollowRepository(
            accountDao = database.accountDao(),
            followDao = database.followDao()
        )
    }

    val followingIds by remember(
        followRepository,
        activeAccountId
    ) {
        if (activeAccountId.isNullOrBlank()) {
            flowOf(emptySet())
        } else {
            followRepository.followingIds(activeAccountId!!)
        }
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    var post by remember(currentPostId) {
        mutableStateOf<PostEntity?>(null)
    }

    var author by remember(currentPostId) {
        mutableStateOf<AccountEntity?>(null)
    }

    var authorCharacter by remember(currentPostId) {
        mutableStateOf<CharacterEntity?>(null)
    }

    var activeCharacterId by remember(activeAccountId) {
        mutableStateOf<String?>(null)
    }

    var replyText by remember(currentPostId) {
        mutableStateOf("")
    }

    var selectedMediaUri by remember(currentPostId) {
        mutableStateOf<Uri?>(null)
    }

    var statusMessage by remember(currentPostId) {
        mutableStateOf<String?>(null)
    }

    var isSending by remember(currentPostId) {
        mutableStateOf(false)
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        selectedMediaUri = uri
        if (uri != null) {
            statusMessage = null
        }
    }

    LaunchedEffect(currentPostId) {
        post = database.postDao()
            .getById(currentPostId)
            ?.takeIf { candidate ->
                !candidate.isDeleted &&
                    (
                        candidate.content.isNotBlank() ||
                            !candidate.mediaReferenceId.isNullOrBlank()
                    )
            }

        val current = post

        author = current?.let {
            database.accountDao().getById(it.authorAccountId)
        }

        authorCharacter = current?.authorCharacterId?.let {
            database.characterDao().getById(it)
        }
    }

    LaunchedEffect(activeAccountId) {
        activeCharacterId = null

        val accountId = activeAccountId
            ?: return@LaunchedEffect

        val link = database.characterAccountLinkDao()
            .getByAccountId(accountId)

        activeCharacterId = link?.characterId?.takeIf {
            database.characterDao().getById(it)?.isActive == true
        }
    }

    LaunchedEffect(currentPostId, activeAccountId) {
        val viewer = activeAccountId
            ?: return@LaunchedEffect

        try {
            viewStore.recordView(currentPostId, viewer)
        } catch (_: Exception) {
            // A view-count write must never block reading the post.
        }
    }

    val comments by postRepository
        .commentsForPost(currentPostId)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val visibleComments = remember(
        comments,
        followingIds,
        activeAccountId,
        currentPostId
    ) {
        comments.filter { comment ->
            val reply = comment.post

            reply.parentPostId == currentPostId &&
                (
                    reply.content.isNotBlank() ||
                        !reply.mediaReferenceId.isNullOrBlank()
                ) &&
                (
                    comment.author?.id?.let { it in followingIds } == true ||
                        reply.likeCount > 0 ||
                        reply.authorAccountId == activeAccountId
                )
        }
    }

    val viewCount by viewStore
        .observeViewCount(currentPostId)
        .collectAsStateWithLifecycle(initialValue = 0)

    val isLiked by if (activeAccountId.isNullOrBlank()) {
        remember(currentPostId) {
            flowOf(false)
        }.collectAsStateWithLifecycle(initialValue = false)
    } else {
        remember(currentPostId, activeAccountId) {
            postRepository.isLiked(
                currentPostId,
                activeAccountId!!
            )
        }.collectAsStateWithLifecycle(initialValue = false)
    }

    val accountReposts by if (activeAccountId.isNullOrBlank()) {
        remember(currentPostId) {
            flowOf<List<PostEntity>>(emptyList())
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    } else {
        remember(postRepository, activeAccountId) {
            postRepository.repostsForAccount(activeAccountId!!)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    }

    val isReposted = accountReposts.any {
        it.quotedPostId == currentPostId
    }

    val mediaUri by postRepository
        .mediaUriForPost(post?.mediaReferenceId)
        .collectAsStateWithLifecycle(initialValue = null)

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
            IconButton(
                onClick = { handleBack() }
            ) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }

            Text(
                "Post",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        HorizontalDivider(color = PostDetailDivider)

        when {
            post == null -> {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "This post is unavailable.",
                            color = Color.White
                        )

                        Spacer(Modifier.height(10.dp))

                        Button(
                            onClick = { handleBack() }
                        ) {
                            Text("Go back")
                        }
                    }
                }
            }

            else -> {
                val currentPost = post!!

                val authorName =
                    authorCharacter?.displayName
                        ?: author?.displayName
                        ?: "Unknown account"

                val username =
                    authorCharacter?.username
                        ?: author?.username
                        ?: "unknown"

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AvatarCircle(authorName, 44)

                                Spacer(Modifier.width(10.dp))

                                Column {
                                    Text(
                                        authorName,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Text(
                                        "@$username",
                                        color = PostDetailMuted,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            if (currentPost.content.isNotBlank()) {
                                Text(
                                    currentPost.content,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(top = 15.dp)
                                )
                            }

                            if (!mediaUri.isNullOrBlank()) {
                                PostMediaPreview(
                                    mediaUri!!,
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .height(260.dp)
                                )
                            }

                            Text(
                                DateFormat.getDateTimeInstance(
                                    DateFormat.MEDIUM,
                                    DateFormat.SHORT
                                ).format(Date(currentPost.createdAt)),
                                color = PostDetailMuted,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 15.dp)
                            )

                            HorizontalDivider(
                                color = PostDetailDivider,
                                modifier = Modifier.padding(top = 13.dp)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${currentPost.replyCount} Replies",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    "${currentPost.repostCount} Reposts",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    "${currentPost.likeCount} Likes",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            HorizontalDivider(color = PostDetailDivider)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ActionCount(
                                    Icons.Default.ChatBubbleOutline,
                                    currentPost.replyCount,
                                    "Reply",
                                    PostDetailMuted
                                ) {
                                    statusMessage = "Write a reply below."
                                }

                                ActionCount(
                                    Icons.Default.Repeat,
                                    currentPost.repostCount,
                                    "Repost",
                                    if (isReposted) {
                                        PostDetailGreen
                                    } else {
                                        PostDetailMuted
                                    }
                                ) {
                                    val viewer = activeAccountId
                                        ?: return@ActionCount

                                    scope.launch {
                                        try {
                                            val created = postRepository.repost(
                                                currentPostId,
                                                viewer,
                                                activeCharacterId
                                            )

                                            if (created) {
                                                post = post?.copy(
                                                    repostCount =
                                                        (post?.repostCount ?: 0) + 1
                                                )
                                            }

                                            statusMessage =
                                                if (created) {
                                                    "Reposted."
                                                } else {
                                                    "You already reposted this."
                                                }
                                        } catch (e: Exception) {
                                            statusMessage =
                                                e.message ?: "Could not repost."
                                        }
                                    }
                                }

                                ActionCount(
                                    if (isLiked) {
                                        Icons.Default.Favorite
                                    } else {
                                        Icons.Default.FavoriteBorder
                                    },
                                    currentPost.likeCount,
                                    "Like",
                                    if (isLiked) {
                                        PostDetailPink
                                    } else {
                                        PostDetailMuted
                                    }
                                ) {
                                    val viewer = activeAccountId
                                        ?: return@ActionCount

                                    scope.launch {
                                        try {
                                            postRepository.toggleLike(
                                                currentPostId,
                                                viewer
                                            )

                                            val delta =
                                                if (isLiked) -1 else 1

                                            post = post?.copy(
                                                likeCount = (
                                                    (post?.likeCount ?: 0) + delta
                                                ).coerceAtLeast(0)
                                            )
                                        } catch (e: Exception) {
                                            statusMessage =
                                                e.message ?: "Could not update like."
                                        }
                                    }
                                }

                                PostBookmarkButton(
                                    postId = currentPostId,
                                    accountId = activeAccountId.orEmpty()
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Visibility,
                                        contentDescription = "Views",
                                        tint = PostDetailMuted,
                                        modifier = Modifier.size(19.dp)
                                    )

                                    Spacer(Modifier.width(4.dp))

                                    Text(
                                        viewCount.toString(),
                                        color = PostDetailMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }

                            statusMessage?.let {
                                Text(
                                    it,
                                    color = PostDetailBlue,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            HorizontalDivider(color = PostDetailDivider)

                            Text(
                                "Replies",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(
                                    top = 10.dp,
                                    bottom = 5.dp
                                )
                            )
                        }
                    }

                    items(
                        visibleComments,
                        key = { it.post.id }
                    ) { comment ->
                        ReplyPostCard(
                            comment = comment,
                            parentHandle = username,
                            activeAccountId = activeAccountId,
                            activeCharacterId = activeCharacterId,
                            postRepository = postRepository,
                            viewStore = viewStore,
                            onOpenPost = { openThread(it) },
                            onMessage = { statusMessage = it }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (selectedMediaUri != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Image/GIF attached",
                                color = PostDetailBlue,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )

                            Text(
                                "Remove",
                                color = PostDetailMuted,
                                modifier = Modifier
                                    .clickable {
                                        selectedMediaUri = null
                                    }
                                    .padding(8.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            enabled = !isSending,
                            onClick = {
                                mediaPicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            }
                        ) {
                            Icon(
                                Icons.Default.Image,
                                contentDescription = "Attach image or GIF",
                                tint = PostDetailBlue
                            )
                        }

                        OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text("Post your reply")
                            },
                            maxLines = 4,
                            enabled = !isSending
                        )

                        IconButton(
                            enabled = (
                                replyText.isNotBlank() ||
                                    selectedMediaUri != null
                                ) &&
                                !activeAccountId.isNullOrBlank() &&
                                !isSending,
                            onClick = {
                                val viewer = activeAccountId
                                    ?: return@IconButton

                                val content = replyText.trim()
                                val attachment = selectedMediaUri

                                isSending = true

                                scope.launch {
                                    try {
                                        val mediaId = attachment?.let {
                                            mediaRepository.createReplyMediaReference(
                                                accountId = viewer,
                                                characterId = activeCharacterId,
                                                selectedMediaUri = it
                                            )
                                        }

                                        postRepository.createComment(
                                            parentPostId = currentPostId,
                                            accountId = viewer,
                                            characterId = activeCharacterId,
                                            content = content,
                                            mediaReferenceId = mediaId
                                        )

                                        replyText = ""
                                        selectedMediaUri = null

                                        post = post?.copy(
                                            replyCount =
                                                (post?.replyCount ?: 0) + 1
                                        )

                                        statusMessage = null
                                    } catch (e: Exception) {
                                        statusMessage =
                                            e.message ?: "Could not send reply."
                                    } finally {
                                        isSending = false
                                    }
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.Send,
                                contentDescription = "Send reply",
                                tint = if (
                                    replyText.isNotBlank() ||
                                    selectedMediaUri != null
                                ) {
                                    PostDetailBlue
                                } else {
                                    PostDetailMuted
                                }
                            )
                        }
                    }
                }
            }
        }
    }
} 
