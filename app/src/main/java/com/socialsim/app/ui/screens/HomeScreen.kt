package com.socialsim.app.ui.screens

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Visibility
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.ai.autonomy.LiveAutonomyRuntime
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.model.FeedPost
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.FeedComment
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.NotificationRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.PostBookmarkButton
import com.socialsim.app.ui.components.UnreadCountBadge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private val HomeMutedColor = Color(0xFF71767B)
private val HomeLikedColor = Color(0xFFF91880)
private val HomeRepostedColor = Color(0xFF00BA7C)

@Composable
fun HomeScreen(
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore,
    onOpenProfile: (String) -> Unit
) {
    var refreshGeneration by remember { mutableStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }

    // A new mapped Flow instance forces Room's observable timeline to be
    // collected again whenever the user refreshes.
    val timelineFlow = remember(postRepository, refreshGeneration) {
        postRepository.publicTimeline.map { posts -> posts }
    }

    val feedPosts by timelineFlow
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val requestedAccountId = activeAccountIdValue.orEmpty()
    val context = LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val accounts by database.accountDao().getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characterLinks by database.characterAccountLinkDao().observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characters by database.characterDao().getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val majorCharacterAccountIds = remember(characterLinks, characters) {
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
                    charactersById[link.characterId]?.let {
                        it.isActive && it.isMajorCharacter
                    } == true
            }?.characterId
        }
    }

    val notificationRepository = remember(database) {
        NotificationRepository(database)
    }

    val unreadCountRepository = remember(database, context) {
        UnreadCountRepository(
            database,
            context.applicationContext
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

    var selectedPostId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var selectedFeedTab by rememberSaveable {
        mutableStateOf(0)
    }

    val homeListState = rememberLazyListState()
    val refreshScope = rememberCoroutineScope()

    val postViewStore = remember(context) {
        PostViewStore(context.applicationContext)
    }

    val refreshTimeline: () -> Unit = {
        if (!isRefreshing) {
            isRefreshing = true
            refreshGeneration += 1

            // A manual refresh immediately requests a live autonomy batch.
            // The runtime ignores this request if a batch is already running
            // or if Global Autonomy is disabled.
            LiveAutonomyRuntime.requestImmediateCycle()

            refreshScope.launch {
                if (homeListState.layoutInfo.totalItemsCount > 0) {
                    homeListState.animateScrollToItem(0)
                }

                delay(350)
                isRefreshing = false
            }
        }
    }

    val pullDistance = remember {
        mutableFloatStateOf(0f)
    }

    val refreshThresholdPx =
        with(androidx.compose.ui.platform.LocalDensity.current) {
            72.dp.toPx()
        }

    val refreshConnection = remember(
        homeListState,
        refreshThresholdPx,
        isRefreshing,
        refreshTimeline
    ) {
        object : NestedScrollConnection {

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val listIsAtTop =
                    homeListState.firstVisibleItemIndex == 0 &&
                        homeListState.firstVisibleItemScrollOffset == 0

                if (
                    available.y > 0f &&
                    listIsAtTop &&
                    !isRefreshing
                ) {
                    pullDistance.floatValue += available.y
                    return Offset(0f, available.y)
                }

                if (available.y < 0f) {
                    pullDistance.floatValue = 0f
                }

                return Offset.Zero
            }

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity
            ): Velocity {
                val shouldRefresh =
                    pullDistance.floatValue >= refreshThresholdPx &&
                        !isRefreshing

                pullDistance.floatValue = 0f

                if (shouldRefresh) {
                    refreshTimeline()
                }

                return Velocity.Zero
            }
        }
    }

    BackHandler(enabled = selectedPostId != null) {
        selectedPostId = null
    }

    if (selectedPostId != null) {
        PostDetailScreen(
            postId = selectedPostId!!,
            postRepository = postRepository,
            activeIdentityStore = activeIdentityStore,
            onBack = { selectedPostId = null }
        )
        return
    }

    if (showNotifications) {
        NotificationsScreen(
            accountId = selectedAccountId,
            accountHandle = activeAccount?.username.orEmpty(),
            repository = notificationRepository,
            onBack = { showNotifications = false },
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(refreshConnection)
    ) {
        LazyColumn(
            state = homeListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 2.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 16.dp,
                            vertical = 4.dp
                        )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Home",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )

                            Spacer(Modifier.height(3.dp))

                            Text(
                                "Your SocialSim world",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Box {
                            IconButton(onClick = refreshTimeline) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh timeline",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Box {
                            IconButton(
                                onClick = {
                                    if (selectedAccountId.isNotBlank()) {
                                        unreadCountRepository
                                            .markNotificationsRead(selectedAccountId)
                                    }

                                    showNotifications = true
                                }
                            ) {
                                Icon(
                                    Icons.Default.Notifications,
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
                        modifier = Modifier.height(56.dp)
                    ) {
                        Text(
                            "For you",
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }

                    Tab(
                        selected = selectedFeedTab == 1,
                        onClick = { selectedFeedTab = 1 },
                        modifier = Modifier.height(56.dp)
                    ) {
                        Text(
                            "Following",
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                }
            }

            if (visibleFeedPosts.isEmpty()) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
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
                        postViewStore = postViewStore,
                        postInteractionDao = database.postInteractionDao(),
                        selectedAccountId = selectedAccountId,
                        selectedCharacterId = activeCharacterId,
                        onOpenProfile = onOpenProfile,
                        onOpenPost = { selectedPostId = it }
                    )
                }
            }
        }

        if (isRefreshing || pullDistance.floatValue > 0f) {
            Text(
                text = if (isRefreshing) {
                    "Refreshing…"
                } else {
                    "Release to refresh"
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(
                        horizontal = 14.dp,
                        vertical = 7.dp
                    ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun FeedPostCard(
    feedPost: FeedPost,
    postRepository: PostRepository,
    postViewStore: PostViewStore,
    postInteractionDao: com.socialsim.app.data.dao.PostInteractionDao,
    selectedAccountId: String,
    selectedCharacterId: String?,
    onOpenProfile: (String) -> Unit,
    onOpenPost: (String) -> Unit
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

    val viewCount by remember(post.id) {
        postViewStore.observeViewCount(post.id)
    }.collectAsStateWithLifecycle(initialValue = 0)

    var isReposted by remember(
        post.id,
        selectedAccountId
    ) {
        mutableStateOf(false)
    }

    val mediaUri by remember(post.mediaReferenceId) {
        postRepository.mediaUriForPost(post.mediaReferenceId)
    }.collectAsStateWithLifecycle(initialValue = null)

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

    val scope = rememberCoroutineScope()

    var showComments by rememberSaveable(post.id) {
        mutableStateOf(false)
    }

    var statusMessage by remember(post.id) {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(post.id, selectedAccountId) {
        isReposted = if (selectedAccountId.isBlank()) {
            false
        } else {
            postInteractionDao.getRepost(
                originalPostId = post.id,
                accountId = selectedAccountId
            ) != null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onOpenPost(post.id)
            }
            .padding(
                horizontal = 16.dp,
                vertical = 6.dp
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.clickable(
                    enabled = !authorAccountId.isNullOrBlank()
                ) {
                    authorAccountId
                        ?.takeIf { it.isNotBlank() }
                        ?.let(onOpenProfile)
                }
            ) {
                SocialAvatar(
                    displayName = displayName,
                    accountId = authorAccountId,
                    characterId = authorCharacterId,
                    size = 46.dp
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        enabled = !authorAccountId.isNullOrBlank()
                    ) {
                        authorAccountId
                            ?.takeIf { it.isNotBlank() }
                            ?.let(onOpenProfile)
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    "@$username · ${formatRelativePostDate(post.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (post.content.isNotBlank()) {
            Text(
                post.content,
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        showComments = !showComments
                    }
                ) {
                    Icon(
                        Icons.Default.ChatBubbleOutline,
                        contentDescription = "Reply",
                        tint = HomeMutedColor
                    )
                }

                Text(
                    post.replyCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = HomeMutedColor
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = selectedAccountId.isNotBlank() && !isReposted,
                    onClick = {
                        scope.launch {
                            try {
                                val created = postRepository.repost(
                                    postId = post.id,
                                    accountId = selectedAccountId,
                                    characterId = selectedCharacterId
                                )

                                if (created) {
                                    isReposted = true
                                }

                                statusMessage = if (created) {
                                    "Reposted"
                                } else {
                                    "Already reposted"
                                }

                            } catch (exception: Exception) {
                                statusMessage =
                                    exception.message ?: "Unable to repost."
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Default.Repeat,
                        contentDescription = "Repost",
                        tint = if (isReposted) {
                            HomeRepostedColor
                        } else {
                            HomeMutedColor
                        }
                    )
                }

                Text(
                    post.repostCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = HomeMutedColor
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = selectedAccountId.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                postRepository.toggleLike(
                                    post.id,
                                    selectedAccountId
                                )

                                statusMessage = null

                            } catch (exception: Exception) {
                                statusMessage =
                                    exception.message ?: "Unable to update like."
                            }
                        }
                    }
                ) {
                    Icon(
                        if (isLiked) {
                            Icons.Default.Favorite
                        } else {
                            Icons.Default.FavoriteBorder
                        },
                        contentDescription = "Like",
                        tint = if (isLiked) {
                            HomeLikedColor
                        } else {
                            HomeMutedColor
                        }
                    )
                }

                Text(
                    post.likeCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = HomeMutedColor
                )
            }

            PostBookmarkButton(
                postId = post.id,
                accountId = selectedAccountId
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Visibility,
                    contentDescription = "Views",
                    tint = HomeMutedColor,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(Modifier.width(4.dp))

                Text(
                    viewCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = HomeMutedColor
                )
            }
        }

        statusMessage?.let {
            Text(
                it,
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
            val controller = MediaController(viewContext)

            controller.setAnchorView(videoView)
            videoView.setMediaController(controller)
            videoView.setVideoPath(videoPath)
            videoView.tag = videoPath
            videoView.setOnPreparedListener { player ->
                player.isLooping = false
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
    return File(path).extension.lowercase(Locale.ROOT) in setOf(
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
    val comments by postRepository.commentsForPost(parentPostId)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val scope = rememberCoroutineScope()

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
            "Replies",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (comments.isEmpty()) {
            Text(
                "No replies yet. Start the conversation.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }

        comments.forEach { comment ->
            CommentRow(
                comment = comment,
                postRepository = postRepository,
                selectedAccountId = selectedAccountId,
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
                    "Replying to $replyTargetLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(Modifier.width(8.dp))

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

                scope.launch {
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
                        statusMessage =
                            exception.message ?: "Unable to publish reply."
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

        statusMessage?.let {
            Text(
                it,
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
    selectedAccountId: String,
    onReply: () -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val replies by postRepository.commentsForPost(comment.post.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val displayName = comment.authorCharacter?.displayName
        ?: comment.author?.displayName
        ?: "Unknown account"

    val username = comment.authorCharacter?.username
        ?: comment.author?.username
        ?: "unknown"

    val authorAccountId = comment.author?.id

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 10.dp,
                top = 5.dp,
                bottom = 5.dp
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.clickable(
                    enabled = !authorAccountId.isNullOrBlank()
                ) {
                    authorAccountId
                        ?.takeIf { it.isNotBlank() }
                        ?.let(onOpenProfile)
                }
            ) {
                SocialAvatar(
                    displayName = displayName,
                    accountId = authorAccountId,
                    characterId = comment.authorCharacter?.id,
                    size = 34.dp
                )
            }

            Spacer(Modifier.width(8.dp))

            Column(
                modifier = Modifier.clickable(
                    enabled = !authorAccountId.isNullOrBlank()
                ) {
                    authorAccountId
                        ?.takeIf { it.isNotBlank() }
                        ?.let(onOpenProfile)
                },
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.labelLarge
                )

                Text(
                    "@$username",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            comment.post.content,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onReply) {
                Text("Reply")
            }

            PostBookmarkButton(
                postId = comment.post.id,
                accountId = selectedAccountId
            )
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
                    "↳ $replyName · @$replyUsername",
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
                    reply.post.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                PostBookmarkButton(
                    postId = reply.post.id,
                    accountId = selectedAccountId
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
