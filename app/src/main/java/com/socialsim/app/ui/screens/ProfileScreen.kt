package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.repository.ActiveIdentityStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    activeIdentityStore: ActiveIdentityStore,
    activeAccountsFlow: Flow<List<AccountEntity>>
) {
    val accounts by activeAccountsFlow.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )

    val selectableAccounts = activeIdentityStore.selectableAccounts(accounts)

    val aiAccounts = accounts.filter {
        !activeIdentityStore.isSelectableIdentity(it)
    }

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val activeAccountId = activeAccountIdValue.orEmpty()

    val selectedAccount = selectableAccounts.firstOrNull {
        it.id == activeAccountId
    }

    var accountMenuExpanded by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(selectableAccounts, activeAccountId) {
        if (
            selectableAccounts.isNotEmpty() &&
            selectableAccounts.none { it.id == activeAccountId }
        ) {
            val preferred = selectableAccounts.firstOrNull { it.isMain }
                ?: selectableAccounts.first()

            try {
                activeIdentityStore.setActiveAccount(preferred.id)
            } catch (exception: Exception) {
                statusMessage = exception.message
                    ?: "Unable to select the default identity."
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeading(
                title = "Profile",
                subtitle = "Switch between your personal identities"
            )
        }

        item {
            Text(
                text = "Active identity",
                style = MaterialTheme.typography.titleMedium
            )

            OutlinedButton(
                onClick = {
                    accountMenuExpanded = true
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = selectableAccounts.isNotEmpty()
            ) {
                Text(
                    selectedAccount?.let {
                        "${it.displayName} (@${it.username})"
                    } ?: "No Main or Alt identity available"
                )
            }

            DropdownMenu(
                expanded = accountMenuExpanded,
                onDismissRequest = {
                    accountMenuExpanded = false
                }
            ) {
                selectableAccounts.forEach { account ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                "${account.displayName} (@${account.username})" +
                                    if (account.isMain) " · Main" else " · Alt"
                            )
                        },
                        onClick = {
                            accountMenuExpanded = false

                            coroutineScope.launch {
                                try {
                                    activeIdentityStore.setActiveAccount(account.id)
                                    statusMessage =
                                        "Switched to ${account.displayName}."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Unable to switch identity."
                                }
                            }
                        }
                    )
                }
            }

            selectedAccount?.let { account ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = account.displayName,
                            style = MaterialTheme.typography.titleLarge
                        )

                        Text(
                            text = "@${account.username}",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            text = if (account.isMain) {
                                "Main account"
                            } else {
                                "Alt account"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        if (account.bio.isNotBlank()) {
                            Text(
                                text = account.bio,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            statusMessage?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        item {
            Text(
                text = "Your switchable identities",
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "Only active Main and Alt accounts can be selected. Your posts, likes, comments, and follows remain attached to the account that created them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (selectableAccounts.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "No switchable accounts",
                    description = "Create or activate a Main or Alt account to use the identity switcher."
                )
            }
        } else {
            items(
                items = selectableAccounts,
                key = { it.id }
            ) { account ->
                IdentityAccountCard(
                    account = account,
                    isSelected = account.id == activeAccountId
                )
            }
        }

        item {
            Text(
                text = "Autonomous AI accounts",
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "AI accounts remain independent and cannot be selected as your active login. Their posts and activity stay under their own account identities.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (aiAccounts.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "No AI accounts yet",
                    description = "Autonomous AI accounts will appear here when they are created."
                )
            }
        } else {
            items(
                items = aiAccounts,
                key = { it.id }
            ) { account ->
                IdentityAccountCard(
                    account = account,
                    isSelected = false
                )
            }
        }
    }
}

@Composable
private fun IdentityAccountCard(
    account: AccountEntity,
    isSelected: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = account.displayName,
                    style = MaterialTheme.typography.titleSmall
                )

                Text(
                    text = if (isSelected) {
                        "Active"
                    } else {
                        account.accountType
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Text(
                text = "@${account.username}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (account.bio.isNotBlank()) {
                Text(
                    text = account.bio,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
