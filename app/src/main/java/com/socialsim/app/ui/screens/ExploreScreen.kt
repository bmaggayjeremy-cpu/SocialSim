
package com.socialsim.app.ui.screens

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
import com.socialsim.app.ui.components.CharacterPresenceIndicator
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

private val ExploreHashtagPattern =
    Regex("""#[\p{L}0-9_]{2,}""")

private val ExploreMutedTextColor =
    androidx.compose.ui.graphics.Color(0xFF71767B)

private val ExploreDividerColor =
    androidx.compose.ui.graphics.Color(0xFF2F3336)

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

    val accounts by followRepository.activeAccounts
        .collectAsStateWithLifecycle(
            initialValue = emptyList()
        )

    val feedPosts by postRepository.publicTimeline
        .collectAsStateWithLifecycle(
            initialValue = emptyList()
        )

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(
            initialValue = null
        )

    val selectedAccountId = activeAccountIdValue.orEmpty()

    val selectedAccount = accounts.firstOrNull {
        it.id == selectedAccountId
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
    }.collectAsStateWithLifecycle(
        initialValue = emptySet()
    )

    val followerCount by remember(
        followRepository,
        selectedAccountId
    ) {
        if (selectedAccountId.isBlank()) {
            flowOf(0)
        } else {
            followRepository.followerCount(selectedAccountId)
        }
    }.collectAsStateWithLifecycle(
        initialValue = 0
    )

    val followingCount by remember(
        followRepository,
        selectedAccountId
    ) {
        if (selectedAccountId.isBlank()) {
            flowOf(0)
        } else {
            followRepository.followingCount(selectedAccountId)
        }
    }.collectAsStateWithLifecycle(
        initialValue = 0
    )

    var searchQuery by remember {
        mutableStateOf("")
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val searchNeedle = searchQuery
        .trim()
        .removePrefix("#")
        .lowercase()

    val trendingTopics = remember(feedPosts) {
        feedPosts
            .flatMap { feedPost ->
                ExploreHashtagPattern
                    .findAll(feedPost.post.content)
                    .map { match ->
                        match.value
                            .removePrefix("#")
                            .lowercase()
                    }
                    .toList()
            }
            .groupingBy {
                it
            }
            .eachCount()
            .entries
            .sortedByDescending {
                it.value
            }
            .map {
                it.key to it.value
            }
    }

    val visibleTopics = trendingTopics
        .filter { topic ->
            searchNeedle.isBlank() ||
                topic.first.contains(searchNeedle)
        }
        .take(8)

    val matchingAccounts = accounts
        .filter { account ->
            account.id != selectedAccountId &&
                (
                    searchNeedle.isBlank() ||
                        account.displayName.contains(
                            searchNeedle,
                            ignoreCase = true
                        ) ||
                        account.username.contains(
                            searchNeedle,
                            ignoreCase = true
                        ) ||
                        account.bio.contains(
                            searchNeedle,
                            ignoreCase = true
                        )
                    )
        }

    val suggestedAccounts = if (searchNeedle.isBlank()) {
        matchingAccounts
            .filter {
                it.id !in followingIds
            }
            .take(5)
    } else {
        matchingAccounts.take(10)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Column(
                modifier = Modifier.padding(
                    top = 16.dp,
                    bottom = 14.dp
                ),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "Explore",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Text(
                    text = "Discover what's happening in your SocialSim world.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExploreMutedTextColor
                )
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    statusMessage = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                placeholder = {
                    Text("Search people and topics")
                }
            )
        }

        if (selectedAccount == null) {
            item {
                EmptySectionCard(
                    title = "No active identity",
                    description = "Choose a Main or Alt identity in Profile to follow accounts and build connections."
                )
            }
        } else {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp)
                        .clickable {
                            onOpenProfile(selectedAccount.id)
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SocialAvatar(
                            displayName = selectedAccount.displayName,
                            accountId = selectedAccount.id,
                            size = 48.dp
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = selectedAccount.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Text(
                                text = "@${selectedAccount.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ExploreMutedTextColor
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "$followerCount",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(
                                text = "Followers",
                                style = MaterialTheme.typography.labelSmall,
                                color = ExploreMutedTextColor
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "$followingCount",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(
                                text = "Following",
                                style = MaterialTheme.typography.labelSmall,
                                color = ExploreMutedTextColor
                            )
                        }
                    }
                }
            }
        }

        item {
            ExploreSectionHeading(
                title = "Trending in SocialSim",
                subtitle = "Topics appearing in public posts"
            )
        }

        if (visibleTopics.isEmpty()) {
            item {
                EmptySectionCard(
                    title = if (trendingTopics.isEmpty()) {
                        "No trending topics yet"
                    } else {
                        "No matching topics"
                    },
                    description = if (trendingTopics.isEmpty()) {
                        "Hashtags from public posts will appear here as your world becomes more active."
                    } else {
                        "Try another search to find a topic."
                    }
                )
            }
        } else {
            items(
                items = visibleTopics,
                key = {
                    "topic_${it.first}"
                }
            ) { topic ->
                TrendingTopicCard(
                    topic = topic.first,
                    postCount = topic.second,
                    onClick = {
                        searchQuery = "#${topic.first}"
                    }
                )
            }
        }

        item {
            ExploreSectionHeading(
                title = "What's happening",
                subtitle = "Recent activity from your public timeline"
            )
        }

        val latestPosts = if (searchNeedle.isBlank()) {
            feedPosts.take(4)
        } else {
            feedPosts.filter { feedPost ->
                feedPost.post.content.contains(
                    searchNeedle,
                    ignoreCase = true
                ) ||
                    feedPost.author?.username?.contains(
                        searchNeedle,
                        ignoreCase = true
                    ) == true ||
                    feedPost.author?.displayName?.contains(
                        searchNeedle,
                        ignoreCase = true
                    ) == true
            }.take(6)
        }

        if (latestPosts.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "Nothing to show yet",
                    description = "Recent public posts will appear here when accounts share updates."
                )
            }
        } else {
            items(
                items = latestPosts,
                key = {
                    "happening_${it.post.id}"
                }
            ) { feedPost ->
                HappeningPostCard(
                    feedPost = feedPost,
                    onOpenProfile = onOpenProfile
                )
            }
        }

        item {
            ExploreSectionHeading(
                title = if (searchNeedle.isBlank()) {
                    "Who to follow"
                } else {
                    "People"
                },
                subtitle = if (searchNeedle.isBlank()) {
                    "Accounts you haven't followed yet"
                } else {
                    "Matching accounts in your SocialSim world"
                }
            )
        }

        if (selectedAccount == null) {
            item {
                Text(
                    text = "Choose a Main or Alt identity to follow accounts.",
                    color = ExploreMutedTextColor,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else if (suggestedAccounts.isEmpty()) {
            item {
                EmptySectionCard(
                    title = if (searchNeedle.isBlank()) {
                        "You're all caught up"
                    } else {
                        "No matching accounts"
                    },
                    description = if (searchNeedle.isBlank()) {
                        "There are no new account suggestions right now."
                    } else {
                        "Try searching for another name or handle."
                    }
                )
            }
        } else {
            items(
                items = suggestedAccounts,
                key = {
                    "account_${it.id}"
                }
            ) { account ->
                DiscoverAccountRow(
                    account = account,
                    followerAccountId = selectedAccountId,
                    followRepository = followRepository,
                    database = database,
                    presenceStore = presenceStore,
                    isFollowing = account.id in followingIds,
                    onFollowError = {
                        statusMessage = it
                    },
                    onOpenProfile = onOpenProfile
                )
            }
        }

        if (statusMessage != null) {
            item {
                Text(
                    text = statusMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }

        item {
            Spacer(
                modifier = Modifier.padding(bottom = 24.dp)
            )
        }
    }
}

@Composable
private fun ExploreSectionHeading(
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = 16.dp,
                bottom = 8.dp
            ),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        Text(
            text = subtitle,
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(
                horizontal = 12.dp,
                vertical = 12.dp
            ),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Trending topic",
            style = MaterialTheme.typography.labelSmall,
            color = ExploreMutedTextColor
        )

        Text(
            text = "#$topic",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Text(
            text = "$postCount public ${if (postCount == 1) "post" else "posts"}",
            style = MaterialTheme.typography.bodySmall,
            color = ExploreMutedTextColor
        )
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = ExploreDividerColor
    )
}

@Composable
private fun HappeningPostCard(
    feedPost: FeedPost,
    onOpenProfile: (String) -> Unit
) {
    val displayName = feedPost.authorCharacter?.displayName
        ?: feedPost.author?.displayName
        ?: "Unknown account"

    val username = feedPost.authorCharacter?.username
        ?: feedPost.author?.username
        ?: "unknown"

    val accountId = feedPost.author?.id

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                enabled = !accountId.isNullOrBlank()
            ) {
                accountId
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?.let(onOpenProfile)
            }
            .padding(
                horizontal = 12.dp,
                vertical = 12.dp
            ),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            SocialAvatar(
                displayName = displayName,
                accountId = accountId,
                characterId = feedPost.authorCharacter?.id,
                size = 36.dp
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "@$username",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExploreMutedTextColor
                )
            }
        }

        Text(
            text = feedPost.post.content.ifBlank {
                "Shared a media post"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3
        )
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = ExploreDividerColor
    )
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
    val followerCount by followRepository
        .followerCount(account.id)
        .collectAsStateWithLifecycle(
            initialValue = 0
        )

    val coroutineScope = rememberCoroutineScope()

    var isProcessing by remember(account.id) {
        mutableStateOf(false)
    }

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.clickable {
                    onOpenProfile(account.id)
                }
            ) {
                SocialAvatar(
                    displayName = account.displayName,
                    accountId = account.id,
                    size = 44.dp
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        onOpenProfile(account.id)
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = account.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "@${account.username}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExploreMutedTextColor
                )

                DiscoverAccountPresence(
                    account = account,
                    database = database,
                    presenceStore = presenceStore
                )

                if (account.bio.isNotBlank()) {
                    Text(
                        text = account.bio,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }

                Text(
                    text = "$followerCount followers",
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
                                followRepository.toggleFollow(
                                    followerAccountId,
                                    account.id
                                )

                                onFollowError(null)
                            } catch (exception: Exception) {
                                onFollowError(
                                    exception.message
                                        ?: "Unable to update follow."
                                )
                            } finally {
                                isProcessing = false
                            }
                        }
                    }
                ) {
                    Text(
                        if (isProcessing) {
                            "Wait…"
                        } else {
                            "Following"
                        }
                    )
                }
            } else {
                Button(
                    enabled = !isProcessing,
                    onClick = {
                        isProcessing = true

                        coroutineScope.launch {
                            try {
                                followRepository.toggleFollow(
                                    followerAccountId,
                                    account.id
                                )

                                onFollowError(null)
                            } catch (exception: Exception) {
                                onFollowError(
                                    exception.message
                                        ?: "Unable to update follow."
                                )
                            } finally {
                                isProcessing = false
                            }
                        }
                    }
                ) {
                    Text(
                        if (isProcessing) {
                            "Wait…"
                        } else {
                            "Follow"
                        }
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = ExploreDividerColor
        )
    }
}

/**
 * Shows presence only for a valid, active AI account that has
 * an active linked character.
 *
 * MAIN and ALT accounts are deliberately excluded before
 * looking up any character link.
 */
@Composable
private fun DiscoverAccountPresence(
    account: AccountEntity,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore
) {
    var presence by remember(account.id) {
        mutableStateOf<CharacterPresence?>(null)
    }

    LaunchedEffect(
        account.id,
        account.accountType,
        account.isActive
    ) {
        presence = null

        // Human identities must never receive AI presence.
        if (
            !account.isActive ||
            !account.accountType.equals("AI", ignoreCase = true)
        ) {
            return@LaunchedEffect
        }

        // Resolve the linked character using the existing
        // Room v4 relationship table.
        val link = database.characterAccountLinkDao()
            .getByAccountId(account.id)
            ?: return@LaunchedEffect

        val character = database.characterDao()
            .getById(link.characterId)
            ?: return@LaunchedEffect

        if (!character.isActive) {
            return@LaunchedEffect
        }

        // Refresh once, then observe DataStore updates.
        presenceStore.observePresence(character.id)
            .onStart {
                presenceStore.refreshPresence(character.id)
            }
            .collect { currentPresence ->
                presence = currentPresence
            }
    }

    presence?.let { currentPresence ->
        CharacterPresenceIndicator(
            presence = currentPresence,
            indicatorSize = 9.dp,
            showLabel = true
        )
    }
}
