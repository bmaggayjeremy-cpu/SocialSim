package com.socialsim.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.GroupChatRepository
import com.socialsim.app.data.repository.MajorAIModerationRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.RelationshipRepository
import com.socialsim.app.ui.screens.AIModerationScreen
import com.socialsim.app.ui.screens.CharacterCreatorScreen
import com.socialsim.app.ui.screens.CreateScreen
import com.socialsim.app.ui.screens.ExploreScreen
import com.socialsim.app.ui.screens.HomeScreen
import com.socialsim.app.ui.screens.ManageScreen
import com.socialsim.app.ui.screens.MessagesScreen
import com.socialsim.app.ui.screens.ProfileScreen
import com.socialsim.app.ui.screens.RelationshipManagementScreen
import com.socialsim.app.ui.theme.SocialSimTheme
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val database = AppDatabase.getDatabase(applicationContext)

        setContent {
            SocialSimTheme {
                SocialSimApp(database = database)
            }
        }
    }
}

private enum class SocialTab(
    val title: String,
    val icon: ImageVector
) {
    HOME("Home", Icons.Default.Home),
    EXPLORE("Explore", Icons.Default.Explore),
    CREATE("Create", Icons.Default.AddCircle),
    MESSAGES("Messages", Icons.Default.Mail),
    PROFILE("Profile", Icons.Default.Person),
    MANAGE("Manage", Icons.Default.Settings)
}

@Composable
private fun SocialSimApp(
    database: AppDatabase
) {
    val appContext = LocalContext.current.applicationContext

    val activeIdentityStore = remember(database, appContext) {
        ActiveIdentityStore(
            context = appContext,
            accountDao = database.accountDao()
        )
    }

    val postRepository = remember(database) {
        PostRepository(
            postDao = database.postDao(),
            accountDao = database.accountDao(),
            characterDao = database.characterDao(),
            interactionDao = database.postInteractionDao()
        )
    }

    val followRepository = remember(database) {
        FollowRepository(
            accountDao = database.accountDao(),
            followDao = database.followDao()
        )
    }

    val majorAIModerationRepository = remember(database) {
        MajorAIModerationRepository(
            postDao = database.postDao(),
            accountDao = database.accountDao(),
            characterDao = database.characterDao()
        )
    }

    val relationshipRepository = remember(database) {
        RelationshipRepository(
            characterDao = database.characterDao(),
            relationshipDao = database.relationshipDao(),
            memoryDao = database.memoryDao()
        )
    }

    val directMessageRepository = remember(database) {
        DirectMessageRepository(
            database = database
        )
    }

    val groupChatRepository = remember(database) {
        GroupChatRepository(
            database = database
        )
    }

    LaunchedEffect(activeIdentityStore, database) {
        val savedId = activeIdentityStore.activeAccountId.first()

        val savedAccount = savedId?.let {
            database.accountDao().getById(it)
        }

        if (
            savedAccount == null ||
            !activeIdentityStore.isSelectableIdentity(savedAccount)
        ) {
            val availableIdentities = database.accountDao()
                .getActiveAccounts()
                .first()
                .filter(activeIdentityStore::isSelectableIdentity)

            val preferredIdentity =
                availableIdentities.firstOrNull { it.isMain }
                    ?: availableIdentities.firstOrNull()

            if (preferredIdentity != null) {
                activeIdentityStore.setActiveAccount(preferredIdentity.id)
            } else {
                activeIdentityStore.clearActiveAccount()
            }
        }
    }

    var selectedTab by rememberSaveable {
        mutableStateOf(SocialTab.HOME)
    }

    var showCharacterCreator by rememberSaveable {
        mutableStateOf(false)
    }

    var showAIModeration by rememberSaveable {
        mutableStateOf(false)
    }

    var showRelationshipManagement by rememberSaveable {
        mutableStateOf(false)
    }

    var editingCharacterId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,

        floatingActionButton = {
            if (
                selectedTab == SocialTab.MANAGE &&
                !showCharacterCreator &&
                !showAIModeration &&
                !showRelationshipManagement
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FloatingActionButton(
                        onClick = {
                            showAIModeration = true
                        }
                    ) {
                        Text("AI Moderation")
                    }

                    FloatingActionButton(
                        onClick = {
                            showRelationshipManagement = true
                        }
                    ) {
                        Text("Relationships")
                    }
                }
            }
        },

        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                SocialTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,

                        onClick = {
                            selectedTab = tab

                            if (tab != SocialTab.MANAGE) {
                                showCharacterCreator = false
                                showAIModeration = false
                                showRelationshipManagement = false
                                editingCharacterId = null
                            }
                        },

                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.title
                            )
                        },

                        label = {
                            Text(tab.title)
                        },

                        alwaysShowLabel = true
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier.padding(innerPadding)
        ) {
            when (selectedTab) {
                SocialTab.HOME -> HomeScreen(
                    postRepository = postRepository,
                    activeIdentityStore = activeIdentityStore
                )

                SocialTab.EXPLORE -> ExploreScreen(
                    followRepository = followRepository,
                    activeIdentityStore = activeIdentityStore
                )

                SocialTab.CREATE -> CreateScreen(
                    postRepository = postRepository,
                    activeIdentityStore = activeIdentityStore
                )

                SocialTab.MESSAGES -> MessagesScreen(
                    repository = directMessageRepository,
                    groupChatRepository = groupChatRepository,
                    activeIdentityStore = activeIdentityStore
                )

                SocialTab.PROFILE -> ProfileScreen(
                    activeIdentityStore = activeIdentityStore,
                    activeAccountsFlow = database.accountDao().getActiveAccounts()
                )

                SocialTab.MANAGE -> {
                    when {
                        showRelationshipManagement -> {
                            RelationshipManagementScreen(
                                repository = relationshipRepository,
                                onBack = {
                                    showRelationshipManagement = false
                                }
                            )
                        }

                        showAIModeration -> {
                            AIModerationScreen(
                                repository = majorAIModerationRepository,
                                onBack = {
                                    showAIModeration = false
                                }
                            )
                        }

                        showCharacterCreator -> {
                            CharacterCreatorScreen(
                                characterId = editingCharacterId,
                                onBack = {
                                    showCharacterCreator = false
                                    editingCharacterId = null
                                }
                            )
                        }

                        else -> {
                            ManageScreen(
                                onOpenCharacterCreator = { characterId ->
                                    editingCharacterId = characterId
                                    showCharacterCreator = true
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
