package com.socialsim.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.FollowRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun ExploreScreen(
    followRepository: FollowRepository,
    activeIdentityStore: ActiveIdentityStore,
    onOpenProfile: (String) -> Unit
) {
    val accounts by followRepository.activeAccounts
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val selectedAccountId = activeAccountIdValue.orEmpty()

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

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
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    val followerCount by remember(
        followRepository,
        selectedAccountId
    ) {
        if (selectedAccountId.isBlank()) {
            flowOf(0)
        } else {
            followRepository.followerCount(selectedAccountId)
        }
    }.collectAsStateWithLifecycle(initialValue = 0)

    val followingCount by remember(
        followRepository,
        selectedAccountId
    ) {
        if (selectedAccountId.isBlank()) {
            flowOf(0)
        } else {
            followRepository.followingCount(selectedAccountId)
        }
    }.collectAsStateWithLifecycle(initialValue = 0)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Column(
                modifier = Modifier.padding(
                    top = 16.dp,
                    bottom = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "Explore",
                    style = MaterialTheme.typography.headlineMedium
                )

                Text(
                    "Discover accounts and build social connections",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            if (selectedAccount == null) {
                EmptySectionCard(
                    title = "No active identity",
                    description = "Choose a Main or Alt identity in Profile before following other accounts."
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier.clickable {
                            onOpenProfile(selectedAccount.id)
                        }
                    ) {
                        SocialAvatar(
                            displayName = selectedAccount.displayName,
                            accountId = selectedAccount.id,
                            size = 54.dp
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                onOpenProfile(selectedAccount.id)
                            },
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            selectedAccount.displayName,
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            "@${selectedAccount.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "$followerCount",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            "Followers",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "$followingCount",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            "Following",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Text(
                "Discover accounts",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(
                    top = 12.dp,
                    bottom = 8.dp
                )
            )
        }

        if (selectedAccount == null) {
            item {
                Text(
                    "Select a Main or Alt account to see follow suggestions.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else {
            val discoverableAccounts = accounts.filter {
                it.id != selectedAccountId
            }

            if (discoverableAccounts.isEmpty()) {
                item {
                    EmptySectionCard(
                        title = "No other accounts yet",
                        description = "Create or activate another account to discover it here."
                    )
                }
            } else {
                items(
                    items = discoverableAccounts,
                    key = { it.id }
                ) { account ->
                    DiscoverAccountRow(
                        account = account,
                        followerAccountId = selectedAccountId,
                        followRepository = followRepository,
                        isFollowing = account.id in followingIds,
                        onFollowError = {
                            statusMessage = it
                        },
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
    }
}

@Composable
private fun DiscoverAccountRow(
    account: AccountEntity,
    followerAccountId: String,
    followRepository: FollowRepository,
    isFollowing: Boolean,
    onFollowError: (String?) -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val followerCount by followRepository
        .followerCount(account.id)
        .collectAsStateWithLifecycle(initialValue = 0)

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
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.clickable {
                    onOpenProfile(account.id)
                }
            ) {
                SocialAvatar(
                    displayName = account.displayName,
                    accountId = account.id,
                    size = 50.dp
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        onOpenProfile(account.id)
                    },
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    account.displayName,
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    "@${account.username} · ${account.accountType.replace('_', ' ')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (account.bio.isNotBlank()) {
                    Text(
                        account.bio,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Text(
                    "$followerCount followers",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        if (isProcessing) "Wait…" else "Following"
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
                        if (isProcessing) "Wait…" else "Follow"
                    )
                }
            }
        }

        ExploreHairline()
    }
}

@Composable
private fun ExploreHairline() {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 62.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}
