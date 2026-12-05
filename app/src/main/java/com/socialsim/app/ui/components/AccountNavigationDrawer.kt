
package com.socialsim.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.model.CharacterPresence

/**
 * A validated Major Character account and its linked character.
 *
 * MainActivity must only place active AI accounts linked to active
 * Major Characters in this list. NPC accounts must never be included.
 *
 * imagePath is optional. It should contain a resolved local image path,
 * not the Room profileMediaId.
 */
data class MajorCharacterAccountItem(
    val account: AccountEntity,
    val character: CharacterEntity,
    val presence: CharacterPresence,
    val imagePath: String? = null
)

/**
 * X-style account navigation drawer.
 *
 * The drawer itself does not change account state or navigate directly.
 * It reports the user's selection through callbacks so MainActivity
 * remains responsible for validating and applying those actions.
 *
 * shortcut values:
 * HOME, EXPLORE, CREATE, MESSAGES, MANAGE
 */
@Composable
fun AccountNavigationDrawer(
    drawerState: DrawerState,
    humanAccounts: List<AccountEntity>,
    majorCharacterAccounts: List<MajorCharacterAccountItem>,
    activeAccountId: String?,
    activeAccountImagePath: String? = null,
    onAccountSelected: (AccountEntity) -> Unit,
    onMajorCharacterSelected: (MajorCharacterAccountItem) -> Unit,
    onProfileSelected: () -> Unit,
    onShortcutSelected: (String) -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    val activeHumanAccount = humanAccounts.firstOrNull {
        it.id == activeAccountId
    }

    val activeMajorCharacter = majorCharacterAccounts.firstOrNull {
        it.account.id == activeAccountId
    }

    val activeDisplayName = when {
        activeMajorCharacter != null ->
            activeMajorCharacter.character.displayName

        activeHumanAccount != null ->
            activeHumanAccount.displayName

        else -> "SocialSim"
    }

    val activeUsername = when {
        activeMajorCharacter != null ->
            "@${activeMajorCharacter.character.username}"

        activeHumanAccount != null ->
            "@${activeHumanAccount.username}"

        else -> "Choose an account"
    }

    val activeImagePath = when {
        activeMajorCharacter != null ->
            activeMajorCharacter.imagePath

        else -> activeAccountImagePath
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SocialSim",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )

                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close drawer",
                            modifier = Modifier
                                .size(24.dp)
                                .clickable { onClose() }
                        )
                    }

                    Spacer(modifier = Modifier.size(20.dp))

                    Text(
                        text = "ACTIVE ACCOUNT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfilePicturePreview(
                            displayName = activeDisplayName,
                            imagePath = activeImagePath,
                            size = 52.dp
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp)
                        ) {
                            Text(
                                text = activeDisplayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = activeUsername,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (activeMajorCharacter != null) {
                                CharacterPresenceIndicator(
                                    presence = activeMajorCharacter.presence,
                                    showLabel = true,
                                    indicatorSize = 8.dp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Spacer(modifier = Modifier.size(12.dp))

                    NavigationDrawerItem(
                        label = { Text("Profile") },
                        selected = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null
                            )
                        },
                        onClick = onProfileSelected
                    )

                    Spacer(modifier = Modifier.size(12.dp))

                    Text(
                        text = "SWITCH ACCOUNT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(
                            start = 12.dp,
                            bottom = 6.dp
                        )
                    )

                    if (humanAccounts.isNotEmpty()) {
                        Text(
                            text = "Your accounts",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                start = 12.dp,
                                top = 4.dp,
                                bottom = 4.dp
                            )
                        )

                        humanAccounts.forEach { account ->
                            val accountType =
                                account.accountType.trim().uppercase()

                            NavigationDrawerItem(
                                label = {
                                    Column {
                                        Text(
                                            text = account.displayName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Text(
                                            text = "@${account.username} · $accountType",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                selected = account.id == activeAccountId,
                                icon = {
                                    ProfilePicturePreview(
                                        displayName = account.displayName,
                                        size = 36.dp
                                    )
                                },
                                onClick = {
                                    onAccountSelected(account)
                                }
                            )
                        }
                    }

                    if (majorCharacterAccounts.isNotEmpty()) {
                        Spacer(modifier = Modifier.size(8.dp))

                        Text(
                            text = "Major Characters",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                start = 12.dp,
                                top = 4.dp,
                                bottom = 4.dp
                            )
                        )

                        majorCharacterAccounts.forEach { item ->
                            NavigationDrawerItem(
                                label = {
                                    Column {
                                        Text(
                                            text = item.character.displayName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Text(
                                            text = "@${item.character.username}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        CharacterPresenceIndicator(
                                            presence = item.presence,
                                            showLabel = true,
                                            indicatorSize = 8.dp,
                                            modifier = Modifier.padding(top = 3.dp)
                                        )
                                    }
                                },
                                selected = item.account.id == activeAccountId,
                                icon = {
                                    ProfilePicturePreview(
                                        displayName = item.character.displayName,
                                        imagePath = item.imagePath,
                                        size = 38.dp
                                    )
                                },
                                onClick = {
                                    onMajorCharacterSelected(item)
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.size(12.dp))

                    HorizontalDivider()

                    Spacer(modifier = Modifier.size(12.dp))

                    Text(
                        text = "QUICK SHORTCUTS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(
                            start = 12.dp,
                            bottom = 6.dp
                        )
                    )

                    NavigationDrawerItem(
                        label = { Text("Home") },
                        selected = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onShortcutSelected("HOME")
                        }
                    )

                    NavigationDrawerItem(
                        label = { Text("Explore") },
                        selected = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Explore,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onShortcutSelected("EXPLORE")
                        }
                    )

                    NavigationDrawerItem(
                        label = { Text("Create") },
                        selected = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.AddCircle,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onShortcutSelected("CREATE")
                        }
                    )

                    NavigationDrawerItem(
                        label = { Text("Messages") },
                        selected = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Mail,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onShortcutSelected("MESSAGES")
                        }
                    )

                    NavigationDrawerItem(
                        label = { Text("Manage") },
                        selected = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onShortcutSelected("MANAGE")
                        }
                    )

                    Spacer(modifier = Modifier.size(16.dp))
                }
            }
        }
    ) {
        content()
    }
}
