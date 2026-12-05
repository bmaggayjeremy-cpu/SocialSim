
package com.socialsim.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.roleplay.InvitationDecisionEngine
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.AccountOnboardingRepository
import com.socialsim.app.data.repository.AccountUnreadCount
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.GroupChatRepository
import com.socialsim.app.data.repository.MajorAIModerationRepository
import com.socialsim.app.data.repository.MemoryRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.RelationshipRepository
import com.socialsim.app.data.repository.RoleplayImageRepository
import com.socialsim.app.data.repository.RoleplaySceneRepository
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.UnreadCountBadge
import com.socialsim.app.ui.screens.AIModerationScreen
import com.socialsim.app.ui.screens.AccountProfileScreen
import com.socialsim.app.ui.screens.BackupRestoreScreen
import com.socialsim.app.ui.screens.StorageManagementScreen
import com.socialsim.app.ui.screens.CharacterCreatorScreen
import com.socialsim.app.ui.screens.CreateScreen
import com.socialsim.app.ui.screens.ExploreScreen
import com.socialsim.app.ui.screens.HomeScreen
import com.socialsim.app.ui.screens.ManageScreen
import com.socialsim.app.ui.screens.MessagesScreen
import com.socialsim.app.ui.screens.ProfileScreen
import com.socialsim.app.ui.screens.RelationshipManagementScreen
import com.socialsim.app.ui.screens.RoleplaySceneScreen
import com.socialsim.app.ui.screens.WelcomeScreen
import com.socialsim.app.ui.theme.SocialSimTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {
            // The app continues normally if permission is denied.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestNotificationPermissionIfNeeded()

        val database = AppDatabase.getDatabase(
            applicationContext
        )

        setContent {
            SocialSimTheme {
                SocialSimApp(database = database)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < 33) return

        if (
            checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val preferences = getSharedPreferences(
            "socialsim_notification_permissions",
            MODE_PRIVATE
        )

        val alreadyRequested = preferences.getBoolean(
            "requested",
            false
        )

        if (alreadyRequested) return

        preferences.edit()
            .putBoolean("requested", true)
            .apply()

        notificationPermissionLauncher.launch(
            Manifest.permission.POST_NOTIFICATIONS
        )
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

    /*
     * One shared presence store is used by roleplay and the
     * presence-aware UI screens. It stores presence in DataStore,
     * not in Room.
     */
    val characterPresenceStore = remember(appContext) {
        CharacterPresenceStore(appContext)
    }

    val onboardingRepository = remember(database) {
        AccountOnboardingRepository(database)
    }

    val allAccounts by database.accountDao()
        .getAll()
        .collectAsState(initial = emptyList())

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsState(initial = null)

    val activeAccount = allAccounts.firstOrNull {
        it.id == activeAccountId &&
            activeIdentityStore.isSelectableIdentity(it)
    }

    var onboardingMessage by remember {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(onboardingRepository) {
        try {
            onboardingRepository.ensureStarterWorld()
            onboardingMessage = null
        } catch (exception: Exception) {
            onboardingMessage = exception.message
                ?: "Starter NPC setup could not finish. You can retry by continuing from the welcome screen."
        }
    }

    if (activeAccount == null) {
        WelcomeScreen(
            accounts = allAccounts,
            repository = onboardingRepository,
            activeIdentityStore = activeIdentityStore,
            startupMessage = onboardingMessage,
            onAccountReady = {
                onboardingMessage = null
            }
        )
        return
    }

    /*
     * One unread-count repository is observed by the bottom
     * navigation. Its message count belongs to the active
     * Main or Alt account only.
     */
    val unreadCountRepository = remember(
        database,
        appContext
    ) {
        UnreadCountRepository(
            database = database,
            context = appContext
        )
    }

    val activeUnreadCountFlow = remember(
        unreadCountRepository,
        activeAccount.id,
        activeAccount.username
    ) {
        unreadCountRepository.observeUnreadCount(
            accountId = activeAccount.id,
            accountHandle = activeAccount.username
        )
    }

    val activeUnreadCount by activeUnreadCountFlow.collectAsState(
        initial = AccountUnreadCount(
            accountId = activeAccount.id,
            unreadMessageCount = 0,
            unreadNotificationCount = 0
        )
    )

    val modelAssignmentStore = remember(appContext) {
        ModelAssignmentStore(appContext)
    }

    val llamaModelSwapper = remember(
        appContext,
        modelAssignmentStore
    ) {
        LlamaModelSwapper(
            context = appContext,
            assignmentStore = modelAssignmentStore
        )
    }

    val localDreamBridge = remember(appContext) {
        LocalDreamBridge()
    }

    val roleplayImageRepository = remember(
        database,
        appContext
    ) {
        RoleplayImageRepository(
            context = appContext,
            database = database
        )
    }

    val memoryRepository = remember(database) {
        MemoryRepository(
            memoryDao = database.memoryDao(),
            characterDao = database.characterDao()
        )
    }

    val characterMemoryManager = remember(memoryRepository) {
        CharacterMemoryManager(memoryRepository)
    }

    val characterPromptBuilder = remember(
        database,
        characterMemoryManager
    ) {
        CharacterPromptBuilder(
            characterDao = database.characterDao(),
            relationshipDao = database.relationshipDao(),
            memoryManager = characterMemoryManager
        )
    }

    val invitationDecisionEngine = remember(
        database,
        characterPromptBuilder,
        llamaModelSwapper
    ) {
        InvitationDecisionEngine(
            database = database,
            promptBuilder = characterPromptBuilder,
            modelSwapper = llamaModelSwapper
        )
    }

    /*
     * The shared CharacterPresenceStore is injected here.
     * RoleplaySceneRepository can now mark the linked AI character
     * Away when a scene starts and when another user turn is sent.
     */
    val roleplaySceneRepository = remember(
        database,
        characterPromptBuilder,
        llamaModelSwapper,
        characterPresenceStore
    ) {
        RoleplaySceneRepository(
            database = database,
            promptBuilder = characterPromptBuilder,
            modelSwapper = llamaModelSwapper,
            presenceStore = characterPresenceStore
        )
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

    val directMessageRepository = remember(
        database,
        invitationDecisionEngine
    ) {
        DirectMessageRepository(
            database = database,
            invitationDecisionEngine = invitationDecisionEngine
        )
    }

    val groupChatRepository = remember(database) {
        GroupChatRepository(
            database = database
        )
    }

    DisposableEffect(llamaModelSwapper) {
        onDispose {
            CoroutineScope(Dispatchers.IO).launch {
                llamaModelSwapper.shutdown()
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

    var showRoleplayScene by rememberSaveable {
        mutableStateOf(false)
    }

    var showBackupRestore by rememberSaveable {
        mutableStateOf(false)
    }

    var showStorageManagement by rememberSaveable {
        mutableStateOf(false)
    }

    var editingCharacterId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    // -----------------------------
    // ACCOUNT PROFILE NAVIGATION
    // -----------------------------

    var showAccountProfile by rememberSaveable {
        mutableStateOf(false)
    }

    var profileAccountId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var profileScreenMode by rememberSaveable {
        mutableStateOf("PROFILE")
    }

    val profileNavigationStack = remember {
        mutableStateListOf<Pair<String, String>>()
    }

    // Recipient selected from an account's Profile Message button.
    var pendingMessageRecipientId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    fun openAccountProfile(accountId: String) {
        if (accountId.isBlank()) return

        if (showAccountProfile && profileAccountId != null) {
            profileNavigationStack.add(
                profileAccountId!! to profileScreenMode
            )
        } else {
            profileNavigationStack.clear()
        }

        profileAccountId = accountId
        profileScreenMode = "PROFILE"
        showAccountProfile = true
    }

    fun openAccountConnections(
        accountId: String,
        mode: String
    ) {
        if (accountId.isBlank()) return

        if (showAccountProfile && profileAccountId != null) {
            profileNavigationStack.add(
                profileAccountId!! to profileScreenMode
            )
        }

        profileAccountId = accountId
        profileScreenMode = mode.uppercase()
        showAccountProfile = true
    }

    fun closeAccountProfile() {
        if (profileNavigationStack.isNotEmpty()) {
            val previous = profileNavigationStack.removeAt(
                profileNavigationStack.lastIndex
            )

            profileAccountId = previous.first
            profileScreenMode = previous.second
        } else {
            showAccountProfile = false
            profileAccountId = null
            profileScreenMode = "PROFILE"
        }
    }

    BackHandler(
        enabled = showAccountProfile
    ) {
        closeAccountProfile()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,

        floatingActionButton = {
            if (
                selectedTab == SocialTab.MESSAGES &&
                !showRoleplayScene &&
                !showAccountProfile
            ) {
                FloatingActionButton(
                    onClick = {
                        showRoleplayScene = true
                    }
                ) {
                    Text("Roleplay")
                }
            }
        },

        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                SocialTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab &&
                            !showAccountProfile,
                        onClick = {
                            selectedTab = tab
                            showRoleplayScene = false
                            showBackupRestore = false
                            showStorageManagement = false
                            showAccountProfile = false
                            profileAccountId = null
                            profileScreenMode = "PROFILE"
                            profileNavigationStack.clear()

                            if (tab != SocialTab.MESSAGES) {
                                pendingMessageRecipientId = null
                            }

                            if (tab != SocialTab.MANAGE) {
                                showCharacterCreator = false
                                showAIModeration = false
                                showRelationshipManagement = false
                                editingCharacterId = null
                            }
                        },
                        icon = {
                            Box {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.title
                                )

                                if (tab == SocialTab.MESSAGES) {
                                    UnreadCountBadge(
                                        count = activeUnreadCount.unreadMessageCount,
                                        modifier = Modifier.align(
                                            Alignment.TopEnd
                                        )
                                    )
                                }
                            }
                        },
                        label = {
                            Text(
                                text = tab.title,
                                fontSize = 9.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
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
            when {
                showAccountProfile && !profileAccountId.isNullOrBlank() -> {
                    AccountProfileScreen(
                        accountId = profileAccountId!!,
                        activeIdentityStore = activeIdentityStore,
                        followRepository = followRepository,
                        postRepository = postRepository,
                        screenMode = profileScreenMode,
                        onBack = {
                            closeAccountProfile()
                        },
                        onOpenProfile = { accountId ->
                            openAccountProfile(accountId)
                        },
                        onShowConnections = { accountId, mode ->
                            openAccountConnections(accountId, mode)
                        },
                        onMessageAccount = { recipientAccountId ->
                            pendingMessageRecipientId = recipientAccountId

                            showAccountProfile = false
                            profileAccountId = null
                            profileScreenMode = "PROFILE"
                            profileNavigationStack.clear()

                            showRoleplayScene = false
                            selectedTab = SocialTab.MESSAGES
                        }
                    )
                }

                showStorageManagement -> {
                    StorageManagementScreen(
                        onBack = {
                            showStorageManagement = false
                        }
                    )
                }

                showBackupRestore -> {
                    BackupRestoreScreen(
                        onBack = {
                            showBackupRestore = false
                        }
                    )
                }

                showRoleplayScene -> {
                    RoleplaySceneScreen(
                        repository = roleplaySceneRepository,
                        imageRepository = roleplayImageRepository,
                        localDreamBridge = localDreamBridge,
                        onBack = {
                            showRoleplayScene = false
                        }
                    )
                }

                else -> {
                    when (selectedTab) {
                        SocialTab.HOME -> HomeScreen(
                            postRepository = postRepository,
                            activeIdentityStore = activeIdentityStore,
                            onOpenProfile = { accountId ->
                                openAccountProfile(accountId)
                            }
                        )

                        SocialTab.EXPLORE -> ExploreScreen(
                            followRepository = followRepository,
                            activeIdentityStore = activeIdentityStore,
                            onOpenProfile = { accountId ->
                                openAccountProfile(accountId)
                            }
                        )

                        SocialTab.CREATE -> CreateScreen(
                            postRepository = postRepository,
                            activeIdentityStore = activeIdentityStore
                        )

                        SocialTab.MESSAGES -> MessagesScreen(
                            repository = directMessageRepository,
                            groupChatRepository = groupChatRepository,
                            activeIdentityStore = activeIdentityStore,
                            initialRecipientAccountId = pendingMessageRecipientId,
                            onRecipientHandled = {
                                pendingMessageRecipientId = null
                            },
                            onOpenProfile = { accountId ->
                                openAccountProfile(accountId)
                            }
                        )

                        SocialTab.PROFILE -> ProfileScreen(
                            activeIdentityStore = activeIdentityStore,
                            activeAccountsFlow =
                                database.accountDao().getActiveAccounts()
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
                                    Column(
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        ManageQuickActionGrid(
                                            onOpenAIModeration = {
                                                showAIModeration = true
                                            },
                                            onOpenRelationships = {
                                                showRelationshipManagement = true
                                            },
                                            onOpenBackupRestore = {
                                                showBackupRestore = true
                                            },
                                            onOpenStorageManagement = {
                                                showStorageManagement = true
                                            }
                                        )

                                        Box(
                                            modifier = Modifier.weight(1f)
                                        ) {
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
            }
        }
    }
}

@Composable
private fun ManageQuickActionGrid(
    onOpenAIModeration: () -> Unit,
    onOpenRelationships: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenStorageManagement: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 8.dp
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "MANAGE SHORTCUTS",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ManageActionCard(
                title = "AI Moderation",
                description = "Review AI moderation activity",
                onClick = onOpenAIModeration,
                modifier = Modifier.weight(1f)
            )

            ManageActionCard(
                title = "Relationships",
                description = "View and manage character bonds",
                onClick = onOpenRelationships,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ManageActionCard(
                title = "Backup & Restore",
                description = "Protect or restore your world",
                onClick = onOpenBackupRestore,
                modifier = Modifier.weight(1f)
            )

            ManageActionCard(
                title = "Storage Management",
                description = "Review app storage usage",
                onClick = onOpenStorageManagement,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ManageActionCard(
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            OutlinedButton(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Open",
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
