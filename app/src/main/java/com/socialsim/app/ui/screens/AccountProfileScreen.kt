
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.ui.components.CharacterPresenceIndicator
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val AccountProfileBlue = Color(0xFF1D9BF0)
private val AccountProfileDivider = Color(0xFF2F3336)
private val AccountProfileBlack = Color(0xFF000000)
private val AccountProfileMuted = Color(0xFF71767B)

@Composable
fun AccountProfileScreen(
    accountId: String,
    activeIdentityStore: ActiveIdentityStore,
    followRepository: FollowRepository,
    postRepository: PostRepository,
    screenMode: String = "PROFILE",
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onShowConnections: (String, String) -> Unit,
    onMessageAccount: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val presenceStore = remember(context) {
        CharacterPresenceStore(context.applicationContext)
    }

    val accounts by followRepository.allAccounts
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val account = accounts.firstOrNull {
        it.id == accountId && it.isActive
    }

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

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

    val followerCount by remember(accountId) {
        followRepository.followerCount(accountId)
    }.collectAsStateWithLifecycle(initialValue = 0)

    val followingCount by remember(accountId) {
        followRepository.followingCount(accountId)
    }.collectAsStateWithLifecycle(initialValue = 0)

    val followerIds by remember(accountId) {
        followRepository.followerIds(accountId)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val followedIds by remember(accountId) {
        followRepository.followingIds(accountId).map { it.toList() }
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val connectionIds = when (screenMode.uppercase()) {
        "FOLLOWERS" -> followerIds
        "FOLLOWING" -> followedIds
        else -> emptyList()
    }

    val connectionAccounts = connectionIds.mapNotNull { id ->
        accounts.firstOrNull {
            it.id == id && it.isActive
        }
    }

    var linkedCharacter by remember(accountId) {
        mutableStateOf<CharacterEntity?>(null)
    }

    LaunchedEffect(accountId, account?.accountType) {
        linkedCharacter = null

        if (account?.accountType.equals("AI", ignoreCase = true)) {
            linkedCharacter = try {
                val link = database.characterAccountLinkDao()
                    .getByAccountId(accountId)

                link?.let {
                    database.characterDao().getById(it.characterId)
                }?.takeIf { it.isActive }
            } catch (_: Exception) {
                null
            }
        }
    }

    var isProcessingFollow by remember(accountId, activeAccountId) {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    val isOwnProfile = accountId == activeAccountId
    val isFollowing = accountId in followingIds

    val displayName = linkedCharacter?.displayName
        ?: account?.displayName
        ?: "Account unavailable"

    val username = linkedCharacter?.username
        ?: account?.username
        ?: "unknown"

    val bio = linkedCharacter?.bio
        ?.takeIf { it.isNotBlank() }
        ?: account?.bio.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AccountProfileBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("Back")
            }

            Spacer(Modifier.width(8.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = when (screenMode.uppercase()) {
                        "FOLLOWERS" -> "Followers"
                        "FOLLOWING" -> "Following"
                        else -> displayName
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (screenMode.equals("PROFILE", ignoreCase = true)) {
                    Text(
                        text = "@$username",
                        color = AccountProfileMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = AccountProfileDivider
        )

        if (account == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "This account is unavailable.",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )

                    Button(onClick = onBack) {
                        Text("Go back")
                    }
                }
            }
        } else if (!screenMode.equals("PROFILE", ignoreCase = true)) {
            if (connectionAccounts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (screenMode.equals("FOLLOWERS", true)) {
                            "No followers yet."
                        } else {
                            "Not following anyone yet."
                        },
                        color = AccountProfileMuted
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = connectionAccounts,
                        key = { it.id }
                    ) { connection ->
                        AccountConnectionRow(
                            account = connection,
                            database = database,
                            presenceStore = presenceStore,
                            onClick = {
                                onOpenProfile(connection.id)
                            }
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(145.dp)
                            .background(AccountProfileBlue)
                    ) {
                        Text(
                            text = "SOCIALSIM",
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp),
                            color = Color.White.copy(alpha = 0.8f),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(94.dp)
                                .background(AccountProfileBlack)
                                .padding(4.dp)
                        ) {
                            SocialAvatar(
                                displayName = displayName,
                                accountId = account.id,
                                characterId = linkedCharacter?.id,
                                size = 86.dp
                            )
                        }

                        if (!isOwnProfile && !activeAccountId.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isFollowing) {
                                    OutlinedButton(
                                        enabled = !isProcessingFollow,
                                        onClick = {
                                            isProcessingFollow = true
                                            scope.launch {
                                                try {
                                                    followRepository.toggleFollow(
                                                        activeAccountId!!,
                                                        account.id
                                                    )
                                                    statusMessage = null
                                                } catch (exception: Exception) {
                                                    statusMessage =
                                                        exception.message
                                                            ?: "Could not update follow."
                                                } finally {
                                                    isProcessingFollow = false
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            if (isProcessingFollow) {
                                                "Wait…"
                                            } else {
                                                "Following"
                                            }
                                        )
                                    }
                                } else {
                                    Button(
                                        enabled = !isProcessingFollow,
                                        onClick = {
                                            isProcessingFollow = true
                                            scope.launch {
                                                try {
                                                    followRepository.toggleFollow(
                                                        activeAccountId!!,
                                                        account.id
                                                    )
                                                    statusMessage = null
                                                } catch (exception: Exception) {
                                                    statusMessage =
                                                        exception.message
                                                            ?: "Could not update follow."
                                                } finally {
                                                    isProcessingFollow = false
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            if (isProcessingFollow) {
                                                "Wait…"
                                            } else {
                                                "Follow"
                                            }
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        onMessageAccount(account.id)
                                    }
                                ) {
                                    Text("Message")
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = displayName,
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "@$username",
                            color = AccountProfileMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        AccountPresenceLabel(
                            account = account,
                            database = database,
                            presenceStore = presenceStore
                        )

                        if (bio.isNotBlank()) {
                            Text(
                                text = bio,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 7.dp)
                            )
                        }

                        if (account.accountType.equals("AI", true)) {
                            Text(
                                text = if (linkedCharacter?.isMajorCharacter == true) {
                                    "Major Character"
                                } else {
                                    "AI Account"
                                },
                                color = AccountProfileBlue,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        Row(
                            modifier = Modifier.clickable {
                                onShowConnections(account.id, "FOLLOWING")
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = followingCount.toString(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Following",
                                color = AccountProfileMuted
                            )
                        }

                        Row(
                            modifier = Modifier.clickable {
                                onShowConnections(account.id, "FOLLOWERS")
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = followerCount.toString(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Followers",
                                color = AccountProfileMuted
                            )
                        }
                    }

                    if (statusMessage != null) {
                        Text(
                            text = statusMessage.orEmpty(),
                            color = Color(0xFFFF6B6B),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(
                                horizontal = 16.dp,
                                vertical = 6.dp
                            )
                        )
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = AccountProfileDivider
                    )

                    Text(
                        text = "Posts",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(
                            horizontal = 16.dp,
                            vertical = 15.dp
                        )
                    )
                }

                item {
                    AccountProfileTimeline(
                        account = account,
                        linkedCharacter = linkedCharacter,
                        postRepository = postRepository
                    )
                }
            }
        }
    }
}

/**
 * Displays presence only for a real linked AI account.
 *
 * MAIN and ALT accounts are deliberately excluded even if
 * unexpected or stale link data exists for them.
 */
@Composable
private fun AccountPresenceLabel(
    account: AccountEntity,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore
) {
    var presence by remember(account.id) {
        mutableStateOf<CharacterPresence?>(null)
    }

    LaunchedEffect(account.id, account.accountType) {
        presence = null

        if (!account.accountType.equals("AI", ignoreCase = true)) {
            return@LaunchedEffect
        }

        val linkedCharacterId = try {
            val link = database.characterAccountLinkDao()
                .getByAccountId(account.id)

            link?.characterId?.takeIf { characterId ->
                database.characterDao()
                    .getById(characterId)
                    ?.isActive == true
            }
        } catch (_: Exception) {
            null
        }

        if (linkedCharacterId != null) {
            presenceStore.observePresence(linkedCharacterId).collect {
                presence = it
            }
        }
    }

    presence?.let {
        CharacterPresenceIndicator(
            presence = it,
            showLabel = true,
            indicatorSize = 10.dp,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}

@Composable
private fun AccountConnectionRow(
    account: AccountEntity,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SocialAvatar(
            displayName = account.displayName,
            accountId = account.id,
            size = 48.dp
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = account.displayName,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "@${account.username}",
                color = AccountProfileMuted,
                style = MaterialTheme.typography.bodySmall
            )

            AccountPresenceLabel(
                account = account,
                database = database,
                presenceStore = presenceStore
            )

            if (account.bio.isNotBlank()) {
                Text(
                    text = account.bio,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = AccountProfileDivider
    )
}

@Composable
private fun AccountProfileTimeline(
    account: AccountEntity,
    linkedCharacter: CharacterEntity?,
    postRepository: PostRepository
) {
    val allPosts by postRepository
        .postsForAccount(account.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val posts = allPosts.filter {
        it.parentPostId == null && !it.isDeleted
    }

    if (posts.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "No posts yet",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "When this account posts, its updates will appear here.",
                color = AccountProfileMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    } else {
        Column {
            posts.forEach { post ->
                AccountProfilePostRow(
                    account = account,
                    linkedCharacter = linkedCharacter,
                    post = post
                )
            }
        }
    }
}

@Composable
private fun AccountProfilePostRow(
    account: AccountEntity,
    linkedCharacter: CharacterEntity?,
    post: PostEntity
) {
    val authorName = linkedCharacter?.displayName
        ?: account.displayName

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            SocialAvatar(
                displayName = authorName,
                accountId = account.id,
                characterId = post.authorCharacterId ?: linkedCharacter?.id,
                size = 42.dp
            )

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = authorName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "@${account.username}",
                    color = AccountProfileMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (post.content.isNotBlank()) {
            Text(
                text = post.content,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(
                    start = 52.dp,
                    top = 9.dp
                )
            )
        }
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = AccountProfileDivider
    )
}
