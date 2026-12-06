package com.socialsim.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.model.FeedPost
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.ui.components.CharacterPresenceIndicator
import com.socialsim.app.ui.components.PostBookmarkButton
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

private val ExploreHashtagPattern = Regex("""#[\p{L}0-9_]{2,}""")
private val ExploreMutedTextColor = Color(0xFF71767B)
private val ExploreDividerColor = Color(0xFF2F3336)
private val ExploreRepostGreen = Color(0xFF00BA7C)
private val ExploreLikePink = Color(0xFFF91880)

private enum class ExploreFilter { ALL, ACCOUNTS, POSTS }

@Composable
fun ExploreScreen(
    followRepository: FollowRepository,
    activeIdentityStore: ActiveIdentityStore,
    onOpenProfile: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }
    val presenceStore = remember(context) {
        CharacterPresenceStore(context.applicationContext)
    }
    val postRepository = remember(database) {
        PostRepository(
            postDao = database.postDao(),
            accountDao = database.accountDao(),
            characterDao = database.characterDao(),
            interactionDao = database.postInteractionDao(),
            mediaReferenceDao = database.mediaReferenceDao()
        )
    }
    val postViewStore = remember(context) {
        PostViewStore(context.applicationContext)
    }
    val accounts by followRepository.activeAccounts.collectAsStateWithLifecycle(initialValue = emptyList())
    val feedPosts by postRepository.publicTimeline.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeAccountIdValue by activeIdentityStore.activeAccountId.collectAsStateWithLifecycle(initialValue = null)
    val selectedAccountId = activeAccountIdValue.orEmpty()
    val selectedAccount = accounts.firstOrNull { it.id == selectedAccountId }

    val followingIds by remember(followRepository, selectedAccountId) {
        if (selectedAccountId.isBlank()) flowOf(emptySet())
        else followRepository.followingIds(selectedAccountId)
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val followerCount by remember(followRepository, selectedAccountId) {
        if (selectedAccountId.isBlank()) flowOf(0)
        else followRepository.followerCount(selectedAccountId)
    }.collectAsStateWithLifecycle(initialValue = 0)
    val followingCount by remember(followRepository, selectedAccountId) {
        if (selectedAccountId.isBlank()) flowOf(0)
        else followRepository.followingCount(selectedAccountId)
    }.collectAsStateWithLifecycle(initialValue = 0)

    var selectedCharacterId by remember(selectedAccountId) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedAccountId, selectedAccount?.accountType) {
        selectedCharacterId = null
        if (selectedAccount?.accountType.equals("AI", true)) {
            selectedCharacterId = try {
                val link = database.characterAccountLinkDao().getByAccountId(selectedAccountId)
                link?.characterId?.takeIf { characterId ->
                    val character = database.characterDao().getById(characterId)
                    character?.isActive == true && character.isMajorCharacter
                }
            } catch (_: Exception) { null }
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(ExploreFilter.ALL) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isReposting by remember { mutableStateOf(false) }
    var selectedPostId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    if (selectedPostId != null) {
        BackHandler(enabled = true) { selectedPostId = null }
        PostDetailScreen(
            postId = selectedPostId!!,
            postRepository = postRepository,
            activeIdentityStore = activeIdentityStore,
            onBack = { selectedPostId = null }
        )
        return
    }

    // Match HomeScreen feed hygiene: Explore only renders genuine root posts.
    // Replies stay inside their parent thread (Explore has no inline reply thread),
    // and empty records without attached media never become standalone cards.
    val exploreRootPosts = remember(feedPosts) {
        feedPosts.filter { feedPost ->
            val post = feedPost.post
            post.parentPostId == null &&
                !post.postType.equals("COMMENT", ignoreCase = true) &&
                !post.postType.equals("REPLY", ignoreCase = true) &&
                (
                    post.content.isNotBlank() ||
                        !post.mediaReferenceId.isNullOrBlank()
                )
        }
    }

    val searchNeedle = searchQuery.trim().removePrefix("#").lowercase()
    val trendingTopics = remember(exploreRootPosts) {
        exploreRootPosts.flatMap { feedPost ->
            ExploreHashtagPattern.findAll(feedPost.post.content).map {
                it.value.removePrefix("#").lowercase()
            }.toList()
        }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
            .map { it.key to it.value }
    }
    val visibleTopics = trendingTopics.filter {
        searchNeedle.isBlank() || it.first.contains(searchNeedle)
    }.take(8)
    val matchingAccounts = accounts.filter { account ->
        account.id != selectedAccountId && (searchNeedle.isBlank() ||
            account.displayName.contains(searchNeedle, ignoreCase = true) ||
            account.username.contains(searchNeedle, ignoreCase = true) ||
            account.bio.contains(searchNeedle, ignoreCase = true))
    }
    val visibleAccounts = if (searchNeedle.isBlank()) {
        matchingAccounts.filter { it.id !in followingIds }.take(6)
    } else {
        matchingAccounts.take(15)
    }
    val matchingPosts = exploreRootPosts.filter { feedPost ->
        searchNeedle.isBlank() ||
            feedPost.post.content.contains(searchNeedle, ignoreCase = true) ||
            feedPost.author?.username?.contains(searchNeedle, ignoreCase = true) == true ||
            feedPost.author?.displayName?.contains(searchNeedle, ignoreCase = true) == true ||
            feedPost.authorCharacter?.username?.contains(searchNeedle, ignoreCase = true) == true ||
            feedPost.authorCharacter?.displayName?.contains(searchNeedle, ignoreCase = true) == true
    }
    val visiblePosts = if (searchNeedle.isBlank()) matchingPosts.take(6) else matchingPosts.take(15)

    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Column(
                Modifier.padding(top = 2.dp, bottom = 5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    "Explore",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    "Discover accounts and posts in your SocialSim world.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExploreMutedTextColor
                )
            }
        }
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it; statusMessage = null },
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                placeholder = { Text("Search accounts and posts") }
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExploreFilterButton("All", selectedFilter == ExploreFilter.ALL) {
                    selectedFilter = ExploreFilter.ALL
                }
                ExploreFilterButton("Accounts", selectedFilter == ExploreFilter.ACCOUNTS) {
                    selectedFilter = ExploreFilter.ACCOUNTS
                }
                ExploreFilterButton("Posts", selectedFilter == ExploreFilter.POSTS) {
                    selectedFilter = ExploreFilter.POSTS
                }
            }
        }

        if (selectedFilter == ExploreFilter.ALL) {
            if (selectedAccount == null) {
                item {
                    EmptySectionCard(
                        "No active identity",
                        "Choose an account in the profile drawer to follow people and repost updates."
                    )
                }
            } else {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clickable { onOpenProfile(selectedAccount.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SocialAvatar(
                                selectedAccount.displayName,
                                selectedAccount.id,
                                size = 48.dp
                            )
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    selectedAccount.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "@${selectedAccount.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ExploreMutedTextColor
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("$followerCount", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Followers",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ExploreMutedTextColor
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("$followingCount", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Following",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ExploreMutedTextColor
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedFilter == ExploreFilter.ALL || selectedFilter == ExploreFilter.POSTS) {
            if (searchNeedle.isBlank() && selectedFilter == ExploreFilter.ALL) {
                item {
                    ExploreSectionHeading(
                        "Trending in SocialSim",
                        "Topics appearing in public posts"
                    )
                }
                if (visibleTopics.isEmpty()) {
                    item {
                        EmptySectionCard(
                            if (trendingTopics.isEmpty()) "No trending topics yet"
                            else "No matching topics",
                            if (trendingTopics.isEmpty()) {
                                "Hashtags from public posts will appear here as your world becomes more active."
                            } else {
                                "Try another search to find a topic."
                            }
                        )
                    }
                } else {
                    items(visibleTopics, key = { "topic_${it.first}" }) { topic ->
                        TrendingTopicCard(topic.first, topic.second) {
                            searchQuery = "#${topic.first}"
                            selectedFilter = ExploreFilter.POSTS
                        }
                    }
                }
            }
            item {
                ExploreSectionHeading(
                    if (searchNeedle.isBlank()) "What's happening" else "Matching posts",
                    if (searchNeedle.isBlank()) {
                        "Recent activity from your public timeline"
                    } else {
                        "Public posts matching your search"
                    }
                )
            }
            if (visiblePosts.isEmpty()) {
                item {
                    EmptySectionCard(
                        if (searchNeedle.isBlank()) "Nothing to show yet" else "No matching posts",
                        if (searchNeedle.isBlank()) {
                            "Recent public posts will appear here when accounts share updates."
                        } else {
                            "Try another name, handle, or phrase."
                        }
                    )
                }
            } else {
                items(visiblePosts, key = { "post_${it.post.id}" }) { feedPost ->
                    HappeningPostCard(
                        feedPost = feedPost,
                        activeAccountId = selectedAccountId,
                        postRepository = postRepository,
                        postViewStore = postViewStore,
                        repostEnabled = selectedAccount != null && !isReposting,
                        onOpenPost = { selectedPostId = feedPost.post.id },
                        onOpenProfile = onOpenProfile,
                        onRepost = {
                            val activeAccount = selectedAccount
                            if (activeAccount == null) {
                                statusMessage = "Choose an active account before reposting."
                            } else if (isReposting) {
                                statusMessage = "A repost is already being saved."
                            } else {
                                isReposting = true
                                statusMessage = null
                                scope.launch {
                                    try {
                                        val created = postRepository.repost(
                                            feedPost.post.id,
                                            activeAccount.id,
                                            selectedCharacterId
                                        )
                                        statusMessage = if (created) {
                                            "Reposted to @${activeAccount.username}."
                                        } else {
                                            "This account has already reposted that post."
                                        }
                                    } catch (exception: Exception) {
                                        statusMessage = exception.message
                                            ?: "Unable to repost this update."
                                    } finally {
                                        isReposting = false
                                    }
                                }
                            }
                        },
                        onActionMessage = { statusMessage = it }
                    )
                }
            }
        }

        if (selectedFilter == ExploreFilter.ALL || selectedFilter == ExploreFilter.ACCOUNTS) {
            item {
                ExploreSectionHeading(
                    if (searchNeedle.isBlank()) "Who to follow" else "Matching accounts",
                    if (searchNeedle.isBlank()) {
                        "Accounts you haven't followed yet"
                    } else {
                        "Search across account names, handles, and bios"
                    }
                )
            }
            if (selectedAccount == null) {
                item {
                    Text(
                        "Choose an active identity to follow accounts.",
                        color = ExploreMutedTextColor,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            } else if (visibleAccounts.isEmpty()) {
                item {
                    EmptySectionCard(
                        if (searchNeedle.isBlank()) "You're all caught up"
                        else "No matching accounts",
                        if (searchNeedle.isBlank()) {
                            "There are no new account suggestions right now."
                        } else {
                            "Try searching for another name or handle."
                        }
                    )
                }
            } else {
                items(visibleAccounts, key = { "account_${it.id}" }) { account ->
                    DiscoverAccountRow(
                        account = account,
                        followerAccountId = selectedAccountId,
                        followRepository = followRepository,
                        database = database,
                        presenceStore = presenceStore,
                        isFollowing = account.id in followingIds,
                        onFollowError = { statusMessage = it },
                        onOpenProfile = onOpenProfile
                    )
                }
            }
        }

        if (statusMessage != null) {
            item {
                Text(
                    statusMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
        item { Spacer(Modifier.padding(bottom = 16.dp)) }
    }
}

@Composable
private fun ExploreFilterButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    if (selected) {
        Button(onClick = onClick, shape = RoundedCornerShape(22.dp)) {
            Text(label)
        }
    } else {
        OutlinedButton(onClick = onClick, shape = RoundedCornerShape(22.dp)) {
            Text(label)
        }
    }
}

@Composable
private fun ExploreSectionHeading(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ExploreMutedTextColor
        )
    }
}

@Composable
private fun TrendingTopicCard(
    topic: String,
    postCount: Int,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "Trending topic",
            style = MaterialTheme.typography.labelSmall,
            color = ExploreMutedTextColor
        )
        Text(
            "#$topic",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "$postCount public ${if (postCount == 1) "post" else "posts"}",
            style = MaterialTheme.typography.bodySmall,
            color = ExploreMutedTextColor
        )
    }
    HorizontalDivider(thickness = 1.dp, color = ExploreDividerColor)
}

@Composable
private fun HappeningPostCard(
    feedPost: FeedPost,
    activeAccountId: String,
    postRepository: PostRepository,
    postViewStore: PostViewStore,
    repostEnabled: Boolean,
    onOpenPost: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onRepost: () -> Unit,
    onActionMessage: (String) -> Unit
) {
    val postId = feedPost.post.id
    val scope = rememberCoroutineScope()
    val displayName = feedPost.authorCharacter?.displayName
        ?: feedPost.author?.displayName ?: "Unknown account"
    val username = feedPost.authorCharacter?.username
        ?: feedPost.author?.username ?: "unknown"
    val accountId = feedPost.author?.id
    val isLiked by remember(postId, activeAccountId) {
        if (activeAccountId.isBlank()) flowOf(false)
        else postRepository.isLiked(postId, activeAccountId)
    }.collectAsStateWithLifecycle(initialValue = false)
    val accountReposts by remember(postRepository, activeAccountId) {
        if (activeAccountId.isBlank()) flowOf(emptyList())
        else postRepository.repostsForAccount(activeAccountId)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val isReposted = accountReposts.any { it.quotedPostId == postId }
    val viewCount by remember(postViewStore, postId) {
        postViewStore.observeViewCount(postId)
    }.collectAsStateWithLifecycle(initialValue = 0)

    Column(
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onOpenPost)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(enabled = !accountId.isNullOrBlank()) {
                accountId?.takeIf { it.isNotBlank() }?.let(onOpenProfile)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            SocialAvatar(
                displayName = displayName,
                accountId = accountId,
                characterId = feedPost.authorCharacter?.id,
                size = 36.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "@$username",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExploreMutedTextColor
                )
            }
        }
        Text(
            text = feedPost.post.content.ifBlank { "Shared a media post" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 5
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 0.dp, top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenPost) {
                    Icon(
                        Icons.Default.ChatBubbleOutline,
                        contentDescription = "Reply",
                        tint = ExploreMutedTextColor
                    )
                }
                Text(
                    feedPost.post.replyCount.toString(),
                    color = ExploreMutedTextColor,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = repostEnabled && !isReposted, onClick = onRepost) {
                    Icon(
                        Icons.Default.Repeat,
                        contentDescription = "Repost",
                        tint = if (isReposted) ExploreRepostGreen else ExploreMutedTextColor
                    )
                }
                Text(
                    feedPost.post.repostCount.toString(),
                    color = if (isReposted) ExploreRepostGreen else ExploreMutedTextColor,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = activeAccountId.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                postRepository.toggleLike(postId, activeAccountId)
                            } catch (exception: Exception) {
                                onActionMessage(
                                    exception.message ?: "Could not update like."
                                )
                            }
                        }
                    }
                ) {
                    Icon(
                        if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (isLiked) ExploreLikePink else ExploreMutedTextColor
                    )
                }
                Text(
                    feedPost.post.likeCount.toString(),
                    color = ExploreMutedTextColor,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            PostBookmarkButton(
                postId = postId,
                accountId = activeAccountId
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Visibility,
                    contentDescription = "Views",
                    tint = ExploreMutedTextColor,
                    modifier = Modifier.padding(4.dp)
                )
                Text(
                    viewCount.toString(),
                    color = ExploreMutedTextColor,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = ExploreDividerColor)
}

@Composable
private fun DiscoverAccountRow(
    account: AccountEntity,
    followerAccountId: String,
    followRepository: FollowRepository,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore,
    isFollowing: Boolean,
    onFollowError: (String?) -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val followerCount by followRepository.followerCount(account.id)
        .collectAsStateWithLifecycle(initialValue = 0)
    val coroutineScope = rememberCoroutineScope()
    var isProcessing by remember(account.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.clickable { onOpenProfile(account.id) }) {
                SocialAvatar(
                    displayName = account.displayName,
                    accountId = account.id,
                    size = 44.dp
                )
            }
            Column(
                Modifier.weight(1f).clickable { onOpenProfile(account.id) },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    account.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "@${account.username}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExploreMutedTextColor
                )
                DiscoverAccountPresence(account, database, presenceStore)
                if (account.bio.isNotBlank()) {
                    Text(
                        account.bio,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                Text(
                    "$followerCount followers",
                    style = MaterialTheme.typography.labelSmall,
                    color = ExploreMutedTextColor
                )
            }
            if (isFollowing) {
                OutlinedButton(
                    enabled = !isProcessing,
                    onClick = {
                        isProcessing = true
                        coroutineScope.launch {
                            try {
                                followRepository.toggleFollow(followerAccountId, account.id)
                                onFollowError(null)
                            } catch (exception: Exception) {
                                onFollowError(
                                    exception.message ?: "Unable to update follow."
                                )
                            } finally {
                                isProcessing = false
                            }
                        }
                    }
                ) {
                    Text(if (isProcessing) "Wait…" else "Following")
                }
            } else {
                Button(
                    enabled = !isProcessing,
                    onClick = {
                        isProcessing = true
                        coroutineScope.launch {
                            try {
                                followRepository.toggleFollow(followerAccountId, account.id)
                                onFollowError(null)
                            } catch (exception: Exception) {
                                onFollowError(
                                    exception.message ?: "Unable to update follow."
                                )
                            } finally {
                                isProcessing = false
                            }
                        }
                    }
                ) {
                    Text(if (isProcessing) "Wait…" else "Follow")
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = ExploreDividerColor)
    }
}

/** Shows presence only for a valid, active AI account with an active linked character. */
@Composable
private fun DiscoverAccountPresence(
    account: AccountEntity,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore
) {
    var presence by remember(account.id) {
        mutableStateOf<CharacterPresence?>(null)
    }

    LaunchedEffect(account.id, account.accountType, account.isActive) {
        presence = null

        if (!account.isActive ||
            !account.accountType.equals("AI", ignoreCase = true)
        ) {
            return@LaunchedEffect
        }

        val link = database.characterAccountLinkDao()
            .getByAccountId(account.id)
            ?: return@LaunchedEffect

        val character = database.characterDao()
            .getById(link.characterId)
            ?: return@LaunchedEffect

        if (!character.isActive) return@LaunchedEffect

        presenceStore.observePresence(character.id)
            .onStart { presenceStore.refreshPresence(character.id) }
            .collect { presence = it }
    }

    presence?.let {
        CharacterPresenceIndicator(
            presence = it,
            indicatorSize = 9.dp,
            showLabel = true
        )
    }
}
