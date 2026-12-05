package com.socialsim.app.ui.screens

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.model.FeedPost
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.FeedComment
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.NotificationRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.UnreadCountBadge
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun HomeScreen(
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore,
    onOpenProfile: (String) -> Unit
) {
    val feedPosts by postRepository.publicTimeline
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val requestedAccountId = activeAccountIdValue.orEmpty()
    val context = LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val accounts by database.accountDao()
        .getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characterLinks by database.characterAccountLinkDao()
        .observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characters by database.characterDao()
        .getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    /*
     * Only accounts linked to active Major Characters are added
     * to the selectable AI identity set. NPC and unlinked AI
     * accounts are deliberately excluded.
     */
    val majorCharacterAccountIds = remember(
        characterLinks,
        characters
    ) {
        val charactersById = characters.associateBy { it.id }

        characterLinks.mapNotNull { link ->
            val character = charactersById[link.characterId]

            if (
                character != null &&
                character.isActive &&
                character.isMajorCharacter
            ) {
                link.accountId
            } else {
                null
            }
        }.toSet()
    }

    val activeAccount = accounts.firstOrNull { account ->
        account.id == requestedAccountId &&
            activeIdentityStore.isSelectableIdentity(
                account = account,
                majorCharacterAccountIds = majorCharacterAccountIds
            )
    }

    /*
     * An invalid, inactive, NPC, or unlinked AI selection is
     * treated as no active identity by this screen.
     */
    val selectedAccountId = activeAccount?.id.orEmpty()

    val activeCharacterId = remember(
        selectedAccountId,
        characterLinks,
        characters
    ) {
        if (selectedAccountId.isBlank()) {
            null
        } else {
            val charactersById = characters.associateBy { it.id }

            characterLinks.firstOrNull { link ->
                link.accountId == selectedAccountId &&
                    charactersById[link.characterId]?.let { character ->
                        character.isActive && character.isMajorCharacter
                    } == true
            }?.characterId
        }
    }

    val notificationRepository = remember(database) {
        NotificationRepository(database)
    }

    val unreadCountRepository = remember(database, context) {
        UnreadCountRepository(
            database = database,
            context = context.applicationContext
        )
    }

    val unreadNotificationsFlow = remember(
        unreadCountRepository,
        selectedAccountId,
        activeAccount?.username
    ) {
        if (selectedAccountId.isNotBlank()) {
            unreadCountRepository.observeUnreadNotificationCount(
                accountId = selectedAccountId,
                accountHandle = activeAccount?.username.orEmpty()
            )
        } else {
            flowOf(0)
        }
    }

    val unreadNotificationCount by unreadNotificationsFlow
        .collectAsStateWithLifecycle(initialValue = 0)

    var showNotifications by rememberSaveable {
        mutableStateOf(false)
    }

    if (showNotifications) {
        NotificationsScreen(
            accountId = selectedAccountId,
            accountHandle = activeAccount?.username.orEmpty(),
            repository = notificationRepository,
            onBack = {
                showNotifications = false
            },
            onOpenProfile = onOpenProfile
        )
        return
    }

    val followRepository = remember(database) {
        FollowRepository(
            accountDao = database.accountDao(),
            followDao = database.followDao()
        )
    }

    val followingIds by remember(
        followRepository,
        selectedAccountId
    ) {
        if (selectedAccountId.isBlank()) {
            flowOf(emptySet())
        } else {
            followRepository.followingIds(selectedAccountId)
        }
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    var selectedFeedTab by rememberSaveable {
        mutableStateOf(0)
    }

    val visibleFeedPosts = remember(
        feedPosts,
        followingIds,
        selectedFeedTab
    ) {
        if (selectedFeedTab == 0) {
            feedPosts
        } else {
            feedPosts.filter { feedPost ->
                feedPost.author?.id?.let {
                    it in followingIds
                } == true
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = 12.dp,
            bottom = 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Home",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )

                        Spacer(modifier = Modifier.height(5.dp))

                        Text(
                            text = "Your SocialSim world",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Box {
                        IconButton(
                            onClick = {
                                if (selectedAccountId.isNotBlank()) {
                                    unreadCountRepository.markNotificationsRead(
                                        selectedAccountId
                                    )
                                }
                                showNotifications = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "Open notifications",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        UnreadCountBadge(
                            count = unreadNotificationCount,
                            modifier = Modifier.align(Alignment.TopEnd)
                        )
                    }
                }

                Text(
                    text = if (selectedAccountId.isBlank()) {
                        "Choose a MAIN, ALT, or Major Character identity to interact."
                    } else {
                        "Interacting as @${activeAccount?.username.orEmpty()}."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        item {
            TabRow(
                selectedTabIndex = selectedFeedTab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = selectedFeedTab == 0,
                    onClick = { selectedFeedTab = 0 },
                    text = { Text("For you") }
                )

                Tab(
                    selected = selectedFeedTab == 1,
                    onClick = { selectedFeedTab = 1 },
                    text = { Text("Following") }
                )
            }
        }

        if (visibleFeedPosts.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    EmptySectionCard(
                        title = if (selectedFeedTab == 0) {
                            "Your timeline is empty"
                        } else {
                            "No posts from followed accounts yet"
                        },
                        description = if (selectedFeedTab == 0) {
                            "Public posts will appear here as soon as an account shares something."
                        } else if (selectedAccountId.isBlank()) {
                            "Choose a MAIN, ALT, or Major Character identity to see its Following timeline."
                        } else {
                            "Follow accounts in Explore and their public posts will appear here."
                        }
                    )
                }
            }
        } else {
            items(
                items = visibleFeedPosts,
                key = { it.post.id }
            ) { feedPost ->
                FeedPostCard(
                    feedPost = feedPost,
                    postRepository = postRepository,
                    selectedAccountId = selectedAccountId,
                    selectedCharacterId = activeCharacterId,
                    onOpenProfile = onOpenProfile
                )
            }
        }
    }
}

@Composable
private fun FeedPostCard(
    feedPost: FeedPost,
    postRepository: PostRepository,
    selectedAccountId: String,
    selectedCharacterId: String?,
    onOpenProfile: (String) -> Unit
) {
    val post = feedPost.post

    val displayName = feedPost.authorCharacter?.displayName
        ?: feedPost.author?.displayName
        ?: "Unknown account"

    val username = feedPost.authorCharacter?.username
        ?: feedPost.author?.username
        ?: "unknown"

    val authorAccountId = feedPost.author?.id
    val authorCharacterId = feedPost.authorCharacter?.id

    val openAuthorProfile = {
        authorAccountId
            ?.takeIf { it.isNotBlank() }
            ?.let(onOpenProfile)
    }

    val likedFlow = remember(post.id, selectedAccountId) {
        if (selectedAccountId.isBlank()) {
            flowOf(false)
        } else {
            postRepository.isLiked(
                post.id,
                selectedAccountId
            )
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

    val isVideo = remember(mediaUri, post.postType) {
        post.postType.equals("VIDEO", true) ||
            mediaUri?.let(::isVideoFile) == true
    }

    val mediaBitmap = remember(mediaUri, isVideo) {
        if (isVideo) {
            null
        } else {
            mediaUri?.let { path ->
                BitmapFactory.decodeFile(path)
            }
        }
    }

    val coroutineScope = rememberCoroutineScope()

    var showComments by rememberSaveable(post.id) {
        mutableStateOf(false)
    }

    var statusMessage by remember(post.id) {
        mutableStateOf<String?>(null)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.clickable(
                    enabled = !authorAccountId.isNullOrBlank(),
                    onClick = { openAuthorProfile() }
                )
            ) {
                SocialAvatar(
                    displayName = displayName,
                    accountId = authorAccountId,
                    characterId = authorCharacterId,
                    size = 46.dp
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        enabled = !authorAccountId.isNullOrBlank(),
                        onClick = { openAuthorProfile() }
                    ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "@$username · ${formatRelativePostDate(post.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (post.content.isNotBlank()) {
            Text(
                text = post.content,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (!mediaUri.isNullOrBlank()) {
            if (isVideo) {
                VideoPostPlayer(videoPath = mediaUri!!)
            } else if (mediaBitmap != null) {
                Image(
                    bitmap = mediaBitmap.asImageBitmap(),
                    contentDescription = "Photo attached to post",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(
                    "This photo could not be displayed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (post.postType.equals("IMAGE", true)) {
            Text(
                "Photo",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (post.postType.equals("VIDEO", true)) {
            Text(
                "Video",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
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
                        "Liked · ${post.likeCount}"
                    } else {
                        "Like · ${post.likeCount}"
                    }
                )
            }

            TextButton(
                onClick = { showComments = !showComments }
            ) {
                Text(
                    if (showComments) {
                        "Hide replies · ${post.replyCount}"
                    } else {
                        "Reply · ${post.replyCount}"
                    }
                )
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
                selectedAccountId = selectedAccountId,
                selectedCharacterId = selectedCharacterId,
                onOpenProfile = onOpenProfile
            )
        }
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun VideoPostPlayer(
    videoPath: String
) {
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(250.dp)
            .clip(RoundedCornerShape(14.dp)),
        factory = { viewContext ->
            val videoView = VideoView(viewContext)
            val mediaController = MediaController(viewContext)

            mediaController.setAnchorView(videoView)
            videoView.setMediaController(mediaController)
            videoView.setVideoPath(videoPath)
            videoView.tag = videoPath

            videoView.setOnPreparedListener { mediaPlayer ->
                mediaPlayer.isLooping = false
            }

            videoView
        },
        update = { videoView ->
            if (videoView.tag != videoPath) {
                videoView.tag = videoPath
                videoView.setVideoPath(videoPath)
            }
        }
    )
}

private fun isVideoFile(path: String): Boolean {
    val extension = File(path)
        .extension
        .lowercase(Locale.ROOT)

    return extension in setOf(
        "mp4",
        "m4v",
        "mov",
        "3gp",
        "3gpp",
        "webm",
        "mkv",
        "avi"
    )
}

@Composable
private fun CommentSection(
    parentPostId: String,
    postRepository: PostRepository,
    selectedAccountId: String,
    selectedCharacterId: String?,
    onOpenProfile: (String) -> Unit
) {
    val comments by postRepository
        .commentsForPost(parentPostId)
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
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Replies",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (comments.isEmpty()) {
            Text(
                text = "No replies yet. Start the conversation.",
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
                },
                onOpenProfile = onOpenProfile
            )
        }

        if (replyTargetId != parentPostId) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                        "Write a reply"
                    } else {
                        "Write a response"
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
                            characterId = selectedCharacterId,
                            content = textToSend
                        )

                        commentText = ""
                        replyTargetId = parentPostId
                        replyTargetLabel = "the post"
                        statusMessage = null
                    } catch (exception: Exception) {
                        statusMessage = exception.message
                            ?: "Unable to publish reply."
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (replyTargetId == parentPostId) {
                    "Post reply"
                } else {
                    "Send response"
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
    onReply: () -> Unit,
    onOpenProfile: (String) -> Unit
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

    val authorAccountId = comment.author?.id

    val openAuthorProfile = {
        authorAccountId
            ?.takeIf { it.isNotBlank() }
            ?.let(onOpenProfile)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.clickable(
                    enabled = !authorAccountId.isNullOrBlank(),
                    onClick = { openAuthorProfile() }
                )
            ) {
                SocialAvatar(
                    displayName = displayName,
                    accountId = authorAccountId,
                    characterId = comment.authorCharacter?.id,
                    size = 34.dp
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                modifier = Modifier.clickable(
                    enabled = !authorAccountId.isNullOrBlank(),
                    onClick = { openAuthorProfile() }
                ),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.labelLarge
                )

                Text(
                    text = "@$username",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = comment.post.content,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        TextButton(onClick = onReply) {
            Text("Reply")
        }

        replies.forEach { reply ->
            val replyName = reply.authorCharacter?.displayName
                ?: reply.author?.displayName
                ?: "Unknown account"

            val replyUsername = reply.authorCharacter?.username
                ?: reply.author?.username
                ?: "unknown"

            val replyAccountId = reply.author?.id

            Column(
                modifier = Modifier.padding(
                    start = 18.dp,
                    bottom = 6.dp
                ),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "↳ $replyName · @$replyUsername",
                    modifier = Modifier.clickable(
                        enabled = !replyAccountId.isNullOrBlank()
                    ) {
                        replyAccountId
                            ?.takeIf { it.isNotBlank() }
                            ?.let(onOpenProfile)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = reply.post.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun formatRelativePostDate(
    timestamp: Long
): String {
    return DateUtils.getRelativeTimeSpanString(
        timestamp,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS
    ).toString()
}
