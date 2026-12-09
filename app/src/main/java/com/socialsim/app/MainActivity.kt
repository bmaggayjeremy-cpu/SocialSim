
// Part 1 of 3
// File: app/src/main/java/com/socialsim/app/MainActivity.kt

package com.socialsim.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.repository.AccountOnboardingRepository
import com.socialsim.app.data.repository.AccountUnreadCount
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.CharacterAppearanceGenerationQueue
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.GroupChatRepository
import com.socialsim.app.data.repository.MajorAIModerationRepository
import com.socialsim.app.data.repository.MemoryRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.PostMediaRepository
import com.socialsim.app.data.repository.ProfileAppearanceRepository
import com.socialsim.app.data.repository.RelationshipRepository
import com.socialsim.app.data.repository.RoleplayImageRepository
import com.socialsim.app.data.repository.RoleplaySceneRepository
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.AccountNavigationDrawer
import com.socialsim.app.ui.components.MajorCharacterAccountItem
import com.socialsim.app.ui.components.ProfilePicturePreview
import com.socialsim.app.ui.components.UnreadCountBadge
import com.socialsim.app.ui.screens.AIModerationScreen
import com.socialsim.app.ui.screens.AccountProfileScreen
import com.socialsim.app.ui.screens.PostDetailScreen
import com.socialsim.app.ui.screens.BackupRestoreScreen
import com.socialsim.app.ui.screens.StorageManagementScreen
import com.socialsim.app.ui.screens.CharacterCreatorScreen
import com.socialsim.app.ui.screens.CreateScreen
import com.socialsim.app.ui.screens.ExploreScreen
import com.socialsim.app.ui.screens.HomeScreen
import com.socialsim.app.ui.screens.ManageScreen
import com.socialsim.app.ui.screens.MessagesScreen
import com.socialsim.app.ui.screens.RelationshipManagementScreen
import com.socialsim.app.ui.screens.RoleplaySceneScreen
import com.socialsim.app.ui.screens.WelcomeScreen
import com.socialsim.app.ui.theme.SocialSimTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
     * One shared presence store is used by roleplay and
     * presence-aware UI components.
     *
     * Presence is stored in DataStore, not Room.
     */
    val characterPresenceStore = remember(appContext) {
        CharacterPresenceStore(appContext)
    }

    val onboardingRepository = remember(database) {
        AccountOnboardingRepository(database)
    }

    val profileAppearanceRepository = remember(
        database,
        appContext
    ) {
        ProfileAppearanceRepository(
            context = appContext,
            database = database
        )
    }

    val allAccounts by database.accountDao()
        .getAll()
        .collectAsState(initial = emptyList())

    val appearanceCharacters by database.characterDao()
        .getAll()
        .collectAsState(initial = emptyList())

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsState(initial = null)

    /*
     * Build the switchable Major Character account list.
     *
     * Only accounts satisfying all of these conditions are included:
     * - Account type is AI.
     * - Account is active.
     * - It has a character-account link.
     * - The linked character exists.
     * - The linked character is active.
     * - The linked character is a Major Character.
     *
     * NPC accounts and unlinked AI accounts are excluded.
     *
     * Presence is observed separately for each linked character.
     */
    val majorCharacterAccountsFlow = remember(
        database,
        characterPresenceStore
    ) {
        combine(
            database.accountDao().getAll(),
            database.characterAccountLinkDao().observeAll(),
            database.characterDao().getAll()
        ) { accounts, links, characters ->

            val accountsById = accounts.associateBy {
                it.id
            }

            val charactersById = characters.associateBy {
                it.id
            }

            links.mapNotNull { link ->
                val account = accountsById[link.accountId]
                    ?: return@mapNotNull null

                val character = charactersById[link.characterId]
                    ?: return@mapNotNull null

                val isValidMajorAccount =
                    account.isActive &&
                        account.accountType.trim().uppercase() == "AI" &&
                        character.isActive &&
                        character.isMajorCharacter

                if (isValidMajorAccount) {
                    MajorCharacterAccountItem(
                        account = account,
                        character = character,
                        presence = com.socialsim.app.data.model.CharacterPresence.ACTIVE,
                        imagePath = null
                    )
                } else {
                    null
                }
            }
        }.flatMapLatest { validatedItems ->

            if (validatedItems.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(
                    validatedItems.map { item ->
                        characterPresenceStore.observePresence(
                            item.character.id
                        )
                    }
                ) { presenceValues ->

                    validatedItems.mapIndexed { index, item ->
                        item.copy(
                            presence = presenceValues[index]
                        )
                    }
                }
            }
        }
    }

    val majorCharacterAccounts by majorCharacterAccountsFlow
        .collectAsState(initial = emptyList())

    val majorCharacterAccountIds = remember(
        majorCharacterAccounts
    ) {
        majorCharacterAccounts
            .map { it.account.id }
            .toSet()
    }

    /*
     * Main and Alt accounts remain available as human identities.
     * The validated Major Character account IDs are handled separately.
     */
    val humanAccounts = remember(
        allAccounts,
        activeIdentityStore
    ) {
        activeIdentityStore.selectableAccounts(allAccounts)
    }

    /*
     * Resolve the active identity from either:
     * - A valid Main or Alt account.
     * - A validated Major Character AI account.
     *
     * An NPC account can never pass this resolution.
     */
    val activeAccount = allAccounts.firstOrNull { account ->
        account.id == activeAccountId &&
            activeIdentityStore.isSelectableIdentity(
                account = account,
                majorCharacterAccountIds = majorCharacterAccountIds
            )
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
     * Resolve the active account's existing local profile image.
     *
     * The repository follows the account's profileMediaId to its
     * MediaReference and returns the existing local file path.
     * This works for human accounts and linked Major Character accounts.
     */
    var activeAccountImagePath by remember(activeAccount.id) {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(
        profileAppearanceRepository,
        activeAccount.id,
        activeAccount.profileMediaId
    ) {
        activeAccountImagePath =
            profileAppearanceRepository.getAccountProfileImagePath(
                activeAccount.id
            )
    }

    /*
     * One unread-count repository is observed by navigation.
     * The count is scoped to the currently active identity.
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
            modelSwapper = llamaModelSwapper,
            presenceStore = characterPresenceStore
        )
    }

    /*
     * The shared CharacterPresenceStore is injected here.
     * RoleplaySceneRepository can mark the linked AI character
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

    val postMediaRepository = remember(database, appContext) {
        PostMediaRepository(
            context = appContext,
            database = database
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
            characterDao = database.characterDao(),
            postInteractionDao = database.postInteractionDao()
        )
    }
    // Part 2 of 3
// File: app/src/main/java/com/socialsim/app/MainActivity.kt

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

    var showMessageInvitation by rememberSaveable {
        mutableStateOf(false)
    }

    var isMessagesConversationOpen by rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(
        appearanceCharacters,
        isMessagesConversationOpen,
        showRoleplayScene,
        showCharacterCreator
    ) {
        if (
            !isMessagesConversationOpen &&
            !showRoleplayScene &&
            !showCharacterCreator
        ) {
            appearanceCharacters.filter { it.isActive && !it.isPaused }.forEach { character ->
                launch {
                    characterPresenceStore.observePresence(character.id).collect { presence ->
                        if (
                            presence == CharacterPresence.ACTIVE &&
                            !isMessagesConversationOpen &&
                            !showRoleplayScene
                        ) {
                            CharacterAppearanceGenerationQueue.enqueue(
                                context = appContext,
                                database = database,
                                characterId = character.id
                            )
                        }
                    }
                }
            }
        }
    }

    var showBackupRestore by rememberSaveable {
        mutableStateOf(false)
    }

    var showStorageManagement by rememberSaveable {
        mutableStateOf(false)
    }

    var showFullResetUnavailable by rememberSaveable {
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

    // Post detail is layered over the current destination so Back returns
    // to the exact profile/tab state that opened the post.
    var selectedPostId by rememberSaveable { mutableStateOf<String?>(null) }
    var showPostDetail by rememberSaveable { mutableStateOf(false) }
    val postDetailNavigationStack = remember { mutableStateListOf<String>() }

    fun openPostDetail(postId: String) {
        if (postId.isBlank()) return
        val current = selectedPostId
        if (showPostDetail && !current.isNullOrBlank() && current != postId) {
            postDetailNavigationStack.add(current)
        } else if (!showPostDetail) {
            postDetailNavigationStack.clear()
        }
        selectedPostId = postId
        showPostDetail = true
    }

    fun closePostDetail() {
        if (postDetailNavigationStack.isNotEmpty()) {
            selectedPostId = postDetailNavigationStack.removeAt(
                postDetailNavigationStack.lastIndex
            )
        } else {
            showPostDetail = false
            selectedPostId = null
        }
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

    /*
     * Shared tab-navigation reset behavior.
     *
     * This is used by both the bottom navigation and the drawer
     * quick shortcuts so both navigation methods behave consistently.
     */
    fun navigateToTab(tab: SocialTab) {
        showPostDetail = false
        selectedPostId = null
        postDetailNavigationStack.clear()
        selectedTab = tab
        if (tab != SocialTab.MESSAGES) {
            showMessageInvitation = false
            isMessagesConversationOpen = false
        }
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
    }

    val drawerState = rememberDrawerState(
        initialValue = DrawerValue.Closed
    )

    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val saveableStateHolder = rememberSaveableStateHolder()

    BackHandler(
        enabled = drawerState.isOpen
    ) {
        coroutineScope.launch {
            drawerState.close()
        }
    }

    BackHandler(
        enabled = showPostDetail
    ) {
        closePostDetail()
    }

    BackHandler(
        enabled = showAccountProfile && !showPostDetail
    ) {
        closeAccountProfile()
    }

        /*
     * The drawer wraps the main scaffold so the active avatar
     * can open it from the top-left of the app.
     */
    AccountNavigationDrawer(
        drawerState = drawerState,
        humanAccounts = humanAccounts,
        majorCharacterAccounts = majorCharacterAccounts,
        activeAccountId = activeAccount.id,
        activeAccountImagePath = activeAccountImagePath,

        onAccountSelected = { account ->
            coroutineScope.launch {
                try {
                    activeIdentityStore.setActiveAccount(account.id)
                    drawerState.close()
                } catch (exception: Exception) {
                    onboardingMessage = exception.message
                        ?: "The selected account could not be activated."
                }
            }
        },

        onMajorCharacterSelected = { item ->
            coroutineScope.launch {
                try {
                    activeIdentityStore.setActiveMajorCharacterAccount(
                        accountId = item.account.id,
                        characterAccountLinkDao =
                            database.characterAccountLinkDao(),
                        characterDao = database.characterDao()
                    )

                    drawerState.close()
                } catch (exception: Exception) {
                    onboardingMessage = exception.message
                        ?: "The Major Character account could not be activated."
                }
            }
        },

        onProfileSelected = {
            openAccountProfile(activeAccount.id)

            coroutineScope.launch {
                drawerState.close()
            }
        },

        onShortcutSelected = { shortcut ->
            val destination = when (shortcut) {
                "HOME" -> SocialTab.HOME
                "EXPLORE" -> SocialTab.EXPLORE
                "CREATE" -> SocialTab.CREATE
                "MESSAGES" -> SocialTab.MESSAGES
                "MANAGE" -> SocialTab.MANAGE
                else -> null
            }

            if (destination != null) {
                navigateToTab(destination)
            }

            coroutineScope.launch {
                drawerState.close()
            }
        },

        onClose = {
            coroutineScope.launch {
                drawerState.close()
            }
        }

    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),

            topBar = {
                if (!showPostDetail) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(
                            start = 8.dp,
                            end = 16.dp,
                            top = if (selectedTab == SocialTab.MESSAGES) {
                                0.dp
                            } else {
                                4.dp
                            },
                            bottom = if (selectedTab == SocialTab.MESSAGES) {
                                0.dp
                            } else {
                                4.dp
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            coroutineScope.launch {
                                drawerState.open()
                            }
                        }
                    ) {
                        ProfilePicturePreview(
                            displayName = activeAccount.displayName,
                            imagePath = activeAccountImagePath,
                            size = 38.dp
                        )
                    }

                    Spacer(modifier = Modifier.size(8.dp))

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "SocialSim",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "@${activeAccount.username}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    /*
                     * MessagesScreen owns the inbox compose FAB.
                     * Keep the Roleplay shortcut in the top bar so
                     * the two actions never overlap.
                     */
                    if (
                        selectedTab == SocialTab.MESSAGES &&
                        isMessagesConversationOpen &&
                        !showRoleplayScene &&
                        !showAccountProfile
                    ) {
                        IconButton(
                            onClick = {
                                showMessageInvitation = !showMessageInvitation
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mail,
                                contentDescription = if (showMessageInvitation) {
                                    "Close event invitation"
                                } else {
                                    "Open event invitation"
                                },
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                showMessageInvitation = false
                                showRoleplayScene = true
                            }
                        ) {
                            Text("Roleplay")
                        }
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
                            selected = selectedTab == tab &&
                                !showAccountProfile,
                            onClick = {
                                navigateToTab(tab)
                            },
                            icon = {
                                // Part 3 of 3
// File: app/src/main/java/com/socialsim/app/MainActivity.kt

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

            /*
             * Apply Scaffold's content padding once and mark those
             * insets as consumed so nested screens do not apply them
             * a second time.
             */
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                if (showFullResetUnavailable) {
                    AlertDialog(
                        onDismissRequest = {
                            showFullResetUnavailable = false
                        },
                        title = {
                            Text("Full Reset Not Available Yet")
                        },
                        text = {
                            Text(
                                "The current project does not contain a separate full-reset workflow. " +
                                    "Your character snapshot reset remains available from each character's admin detail. " +
                                    "No data has been changed."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showFullResetUnavailable = false
                                }
                            ) {
                                Text("Okay")
                            }
                        }
                    )
                }

                when {
                    showPostDetail && !selectedPostId.isNullOrBlank() -> {
                        PostDetailScreen(
                            postId = selectedPostId!!,
                            postRepository = postRepository,
                            postMediaRepository = postMediaRepository,
                            activeIdentityStore = activeIdentityStore,
                            onOpenPost = { replyPostId ->
                                openPostDetail(replyPostId)
                            },
                            onBack = { closePostDetail() }
                        )
                    }

                    showAccountProfile &&
                        !profileAccountId.isNullOrBlank() -> {

                        saveableStateHolder.SaveableStateProvider("account-profile") {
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
                            onOpenPost = { postId ->
                                openPostDetail(postId)
                            },
                            onMessageAccount = { recipientAccountId ->
                                pendingMessageRecipientId =
                                    recipientAccountId

                                showAccountProfile = false
                                profileAccountId = null
                                profileScreenMode = "PROFILE"
                                profileNavigationStack.clear()

                                showRoleplayScene = false
                                selectedTab = SocialTab.MESSAGES
                            }
                        )
                        }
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
                                initialRecipientAccountId =
                                    pendingMessageRecipientId,
                                onRecipientHandled = {
                                    pendingMessageRecipientId = null
                                },
                                onOpenProfile = { accountId ->
                                    openAccountProfile(accountId)
                                },
                                showInvitationForm = showMessageInvitation,
                                onInvitationFormChange = { visible ->
                                    showMessageInvitation = visible
                                },
                                onConversationVisibilityChanged = { isOpen ->
                                    isMessagesConversationOpen = isOpen
                                    if (!isOpen) showMessageInvitation = false
                                }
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
                                            ManageAdminShortcuts(
                                                onOpenAIModeration = {
                                                    showAIModeration = true
                                                },
                                                onOpenRelationships = {
                                                    showRelationshipManagement = true
                                                }
                                            )

                                            Box(
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                ManageScreen(
                                                    localDreamBridge = localDreamBridge,
                                                    modelSwapper = llamaModelSwapper,
                                                    onOpenCharacterCreator = { characterId ->
                                                        editingCharacterId =
                                                            characterId

                                                        showCharacterCreator = true
                                                    },
                                                    onOpenBackupRestore = {
                                                        showBackupRestore = true
                                                    },
                                                    onOpenStorageManagement = {
                                                        showStorageManagement = true
                                                    },
                                                    onOpenFullReset = {
                                                        showFullResetUnavailable = true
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
}

@Composable
private fun ManageAdminShortcuts(
    onOpenAIModeration: () -> Unit,
    onOpenRelationships: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 16.dp,
                vertical = 6.dp
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onOpenAIModeration,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "AI Moderation",
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false
            )
        }

        OutlinedButton(
            onClick = onOpenRelationships,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "Relationships",
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
