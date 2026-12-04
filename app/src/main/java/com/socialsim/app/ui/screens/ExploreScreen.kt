package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.repository.FollowRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun ExploreScreen(
    followRepository: FollowRepository
) {
    val accounts by followRepository.activeAccounts
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedAccountId by rememberSaveable {
        mutableStateOf("")
    }

    var accountMenuExpanded by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(accounts) {
        if (accounts.none { it.id == selectedAccountId }) {
            selectedAccountId = accounts.firstOrNull { it.isMain }?.id
                ?: accounts.firstOrNull()?.id.orEmpty()
        }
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
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeading(
                title = "Explore",
                subtitle = "Discover accounts and build social connections"
            )
        }

        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Explore as",
                    style = MaterialTheme.typography.labelMedium
                )

                OutlinedButton(
                    onClick = {
                        accountMenuExpanded = true
                    },
                    enabled = accounts.isNotEmpty()
                ) {
                    Text(
                        selectedAccount?.let {
                            "${it.displayName} (@${it.username})"
                        } ?: "No active account"
                    )
                }

                DropdownMenu(
                    expanded = accountMenuExpanded,
                    onDismissRequest = {
                        accountMenuExpanded = false
                    }
                ) {
                    accounts.forEach { account ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${account.displayName} (@${account.username})"
                                )
                            },
                            onClick = {
                                selectedAccountId = account.id
                                accountMenuExpanded = false
                                statusMessage = null
                            }
                        )
                    }
                }

                if (selectedAccount != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column {
                                Text(
                                    text = followerCount.toString(),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Followers",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Column {
                                Text(
                                    text = followingCount.toString(),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Following",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Discover accounts",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (selectedAccount == null) {
            item {
                EmptySectionCard(
                    title = "No active account",
                    description = "Create or activate an account before following other accounts."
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
                    DiscoverAccountCard(
                        account = account,
                        followerAccountId = selectedAccountId,
                        followRepository = followRepository,
                        isFollowing = account.id in followingIds,
                        onFollowError = { message ->
                            statusMessage = message
                        }
                    )
                }
            }
        }

        if (statusMessage != null) {
            item {
                Text(
                    text = statusMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun DiscoverAccountCard(
    account: AccountEntity,
    followerAccountId: String,
    followRepository: FollowRepository,
    isFollowing: Boolean,
    onFollowError: (String?) -> Unit
) {
    val followerCount by followRepository.followerCount(account.id)
        .collectAsStateWithLifecycle(initialValue = 0)

    val coroutineScope = rememberCoroutineScope()

    var isProcessing by remember(account.id) {
        mutableStateOf(false)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = account.displayName,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "@${account.username}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = account.accountType.replace('_', ' '),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )

            if (account.bio.isNotBlank()) {
                Text(
                    text = account.bio,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Text(
                text = "$followerCount followers",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isFollowing) {
                OutlinedButton(
                    enabled = !isProcessing,
                    onClick = {
                        isProcessing = true

                        coroutineScope.launch {
                            try {
                                followRepository.toggleFollow(
                                    followerAccountId = followerAccountId,
                                    followedAccountId = account.id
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
                        if (isProcessing) "Please wait..." else "Following"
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
                                    followerAccountId = followerAccountId,
                                    followedAccountId = account.id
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
                        if (isProcessing) "Please wait..." else "Follow"
                    )
                }
            }
        }
    }
}
