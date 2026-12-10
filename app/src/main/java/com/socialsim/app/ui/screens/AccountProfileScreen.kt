package com.socialsim.app.ui.screens

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.ai.AIModelReadiness
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.ProfileAppearanceRepository
import com.socialsim.app.data.repository.ProfileBanner
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.PostBookmarkStore
import com.socialsim.app.ui.components.PostBookmarkButton
import com.socialsim.app.ui.components.CharacterPresenceIndicator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

private val AccountProfileBlue = Color(0xFF1D9BF0)
private val AccountProfileDivider = Color(0xFF2F3336)
private val AccountProfileBlack = Color(0xFF000000)
private val AccountProfileMuted = Color(0xFF71767B)

private enum class AccountProfileTab {
    POSTS,
    REPLIES,
    REPOSTS,
    LIKES,
    FAVORITES
}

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
    onMessageAccount: (String) -> Unit,
    onOpenPost: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val appearanceRepository = remember(context, database) {
        ProfileAppearanceRepository(
            context.applicationContext,
            database
        )
    }

    val presenceStore = remember(context) {
        CharacterPresenceStore(context.applicationContext)
    }

    val modelAssignmentStore = remember(context) {
        ModelAssignmentStore(context.applicationContext)
    }

    val postViewStore = remember(context) {
        PostViewStore(context.applicationContext)
    }

    val scope = rememberCoroutineScope()

    val accounts by followRepository.allAccounts
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var accountLookupTimedOut by remember(accountId) {
        mutableStateOf(false)
    }

    LaunchedEffect(accountId) {
        accountLookupTimedOut = false
        delay(5_000L)
        accountLookupTimedOut = true
    }

    val account = accounts.firstOrNull {
        it.id == accountId && it.isActive
    }

    val isAccountLoading = account == null &&
        accounts.isEmpty() &&
        !accountLookupTimedOut

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val followingIds by remember(followRepository, activeAccountId) {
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
        accounts.firstOrNull { it.id == id && it.isActive }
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

    var aiModelReadiness by remember(accountId) {
        mutableStateOf<AIModelReadiness?>(null)
    }

    LaunchedEffect(accountId, account?.accountType, linkedCharacter?.id) {
        aiModelReadiness = null
        if (account?.accountType.equals("AI", ignoreCase = true)) {
            aiModelReadiness = linkedCharacter?.let { character ->
                try {
                    AIModelReadiness.inspectCharacter(
                        context = context.applicationContext,
                        assignmentStore = modelAssignmentStore,
                        character = character
                    )
                } catch (exception: Exception) {
                    AIModelReadiness.NotConnected(
                        role = if (character.isMajorCharacter) {
                            com.socialsim.app.ai.model.ModelRole.MAJOR_SOCIAL
                        } else {
                            com.socialsim.app.ai.model.ModelRole.NPC_SOCIAL
                        },
                        reason = exception.message
                            ?: "Could not verify this account's AI model."
                    )
                }
            } ?: AIModelReadiness.NotConnected(
                role = com.socialsim.app.ai.model.ModelRole.NPC_SOCIAL,
                reason = "This AI account is not linked to an active character."
            )
        }
    }

    val isHumanProfile =
        account?.accountType.equals("MAIN", true) ||
            account?.accountType.equals("ALT", true)

    var banner by remember(accountId) {
        mutableStateOf<ProfileBanner?>(null)
    }

    var bannerMessage by remember(accountId) {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(
        accountId,
        linkedCharacter?.id,
        linkedCharacter?.updatedAt,
        isHumanProfile
    ) {
        banner = null

        banner = try {
            if (isHumanProfile) {
                appearanceRepository.getAccountBanner(accountId)
            } else {
                linkedCharacter?.let {
                    appearanceRepository.getCharacterBanner(it.id)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    val bannerPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { selectedUri ->
        if (selectedUri != null && isHumanProfile) {
            bannerMessage = null

            scope.launch {
                try {
                    banner = appearanceRepository.saveAccountBanner(
                        accountId = accountId,
                        bannerUri = selectedUri
                    )
                    bannerMessage = "Banner updated."
                } catch (exception: Exception) {
                    bannerMessage = exception.message
                        ?: "SocialSim could not save this banner."
                }
            }
        }
    }

    var showEditProfileDialog by rememberSaveable(accountId) {
        mutableStateOf(false)
    }

    var editDisplayName by rememberSaveable(accountId) {
        mutableStateOf("")
    }

    var editBio by rememberSaveable(accountId) {
        mutableStateOf("")
    }

    var selectedAvatarUri by remember(accountId) {
        mutableStateOf<Uri?>(null)
    }

    var selectedBannerUri by remember(accountId) {
        mutableStateOf<Uri?>(null)
    }

    var isSavingProfile by remember(accountId) {
        mutableStateOf(false)
    }

    var editProfileMessage by remember(accountId) {
        mutableStateOf<String?>(null)
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { selectedUri ->
        if (selectedUri != null) {
            selectedAvatarUri = selectedUri
            editProfileMessage = null
        }
    }

    val editBannerPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { selectedUri ->
        if (selectedUri != null) {
            selectedBannerUri = selectedUri
            editProfileMessage = null
        }
    }

    var selectedTab by rememberSaveable(accountId) {
        mutableStateOf(AccountProfileTab.POSTS)
    }

    var isProcessingFollow by remember(accountId, activeAccountId) {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val isOwnProfile = accountId == activeAccountId
    val canEditOwnProfile = isOwnProfile && isHumanProfile
    val isFollowing = accountId in followingIds

    val displayName = linkedCharacter?.displayName
        ?: account?.displayName
        ?: if (isAccountLoading) "Loading profile…" else "Account unavailable"

    val username = linkedCharacter?.username
        ?: account?.username
        ?: if (isAccountLoading) "loading" else "unknown"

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

            Column(modifier = Modifier.weight(1f)) {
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

                if (screenMode.equals("PROFILE", true)) {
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

        if (account == null && isAccountLoading) {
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
                    CircularProgressIndicator()
                    Text(
                        "Loading profile…",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        } else if (account == null) {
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
        } else if (!screenMode.equals("PROFILE", true)) {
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
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(
                        items = connectionAccounts,
                        key = { it.id }
                    ) { connection ->
                        AccountConnectionRow(
                            account = connection,
                            database = database,
                            presenceStore = presenceStore,
                            onClick = { onOpenProfile(connection.id) }
                        )
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                    ProfileBannerHeader(
                        banner = banner,
                        isHumanProfile = isHumanProfile,
                        character = linkedCharacter,
                        canEdit = canEditOwnProfile,
                        onEdit = {
                            bannerPicker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        }
                    )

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

                        if (canEditOwnProfile) {
                            OutlinedButton(
                                modifier = Modifier.padding(top = 12.dp),
                                onClick = {
                                    editDisplayName = account.displayName
                                    editBio = account.bio
                                    selectedAvatarUri = null
                                    selectedBannerUri = null
                                    editProfileMessage = null
                                    showEditProfileDialog = true
                                }
                            ) {
                                Text("Edit profile")
                            }
                        } else if (!isOwnProfile &&
                            !activeAccountId.isNullOrBlank()
                        ) {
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

                        if (account.accountType.equals("AI", true)) {
                            val connected = aiModelReadiness is AIModelReadiness.Ready
                            Text(
                                text = if (connected) "Online" else "🫥 Not connected",
                                color = if (connected) Color(0xFF2ECC71) else Color(0xFFFF8A80),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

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

                        bannerMessage?.let {
                            Text(
                                text = it,
                                color = AccountProfileBlue,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        statusMessage?.let {
                            Text(
                                text = it,
                                color = Color(0xFFFF6B6B),
                                style = MaterialTheme.typography.bodySmall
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
                            Text("Following", color = AccountProfileMuted)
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
                            Text("Followers", color = AccountProfileMuted)
                        }
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = AccountProfileDivider
                    )
                }

                item {
                    ProfileSubTabs(
                        selectedTab = selectedTab,
                        onSelect = { selectedTab = it }
                    )
                }

                item {
                    AccountProfileTimeline(
                        account = account,
                        linkedCharacter = linkedCharacter,
                        postRepository = postRepository,
                        database = database,
                        selectedTab = selectedTab,
                        activeAccountId = activeAccountId,
                        postViewStore = postViewStore,
                        onOpenPost = onOpenPost,
                        onOpenProfile = onOpenProfile
                    )
                }
            }
        }
    }

    if (showEditProfileDialog && account != null && canEditOwnProfile) {
        AlertDialog(
            onDismissRequest = {
                if (!isSavingProfile) {
                    showEditProfileDialog = false
                }
            },
            title = {
                Text("Edit profile")
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = editDisplayName,
                        onValueChange = {
                            editDisplayName = it
                            editProfileMessage = null
                        },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editBio,
                        onValueChange = {
                            editBio = it
                            editProfileMessage = null
                        },
                        label = { Text("Bio") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        enabled = !isSavingProfile,
                        onClick = {
                            avatarPicker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (selectedAvatarUri == null) {
                                "Choose profile photo"
                            } else {
                                "Profile photo selected"
                            }
                        )
                    }

                    OutlinedButton(
                        enabled = !isSavingProfile,
                        onClick = {
                            editBannerPicker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (selectedBannerUri == null) {
                                "Choose banner"
                            } else {
                                "Banner selected"
                            }
                        )
                    }

                    editProfileMessage?.let {
                        Text(
                            text = it,
                            color = Color(0xFFFF6B6B),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isSavingProfile &&
                        editDisplayName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isSavingProfile = true
                            editProfileMessage = null

                            try {
                                val latestAccount =
                                    database.accountDao().getById(account.id)
                                        ?: throw IllegalStateException(
                                            "This account could not be found."
                                        )

                                val appearanceDescription =
                                    appearanceRepository
                                        .getAccountAppearanceDescription(account.id)

                                val savedProfile =
                                    appearanceRepository.saveAccountProfile(
                                        accountId = account.id,
                                        photoUri = selectedAvatarUri,
                                        appearanceDescription =
                                            appearanceDescription
                                    )

                                database.accountDao().update(
                                    savedProfile.copy(
                                        displayName =
                                            editDisplayName.trim(),
                                        bio = editBio.trim(),
                                        updatedAt =
                                            System.currentTimeMillis()
                                    )
                                )

                                selectedBannerUri?.let { bannerUri ->
                                    banner =
                                        appearanceRepository.saveAccountBanner(
                                            accountId = account.id,
                                            bannerUri = bannerUri
                                        )
                                }

                                bannerMessage = "Profile updated."
                                showEditProfileDialog = false
                            } catch (exception: Exception) {
                                editProfileMessage =
                                    exception.message
                                        ?: "SocialSim could not save your profile."
                            } finally {
                                isSavingProfile = false
                            }
                        }
                    }
                ) {
                    Text(
                        if (isSavingProfile) {
                            "Saving…"
                        } else {
                            "Save"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSavingProfile,
                    onClick = {
                        showEditProfileDialog = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
@Composable
private fun ProfileBannerHeader(
    banner: ProfileBanner?,
    isHumanProfile: Boolean,
    character: CharacterEntity?,
    canEdit: Boolean,
    onEdit: () -> Unit
) {
    val themeSeed = character?.id?.hashCode()
        ?: character?.username?.hashCode()
        ?: 0

    val themes = listOf(
        Color(0xFF152B52) to Color(0xFF386FA4),
        Color(0xFF3D1E48) to Color(0xFF985A83),
        Color(0xFF173F3A) to Color(0xFF438B72),
        Color(0xFF49301A) to Color(0xFFB47A42),
        Color(0xFF28234F) to Color(0xFF7165B5)
    )

    val theme = themes[Math.floorMod(themeSeed, themes.size)]

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(155.dp)
            .clip(
                RoundedCornerShape(
                    bottomStart = 8.dp,
                    bottomEnd = 8.dp
                )
            )
            .then(
                if (banner == null) {
                    Modifier.background(
                        Brush.linearGradient(
                            colors = if (isHumanProfile) {
                                listOf(
                                    Color(0xFF12365A),
                                    AccountProfileBlue
                                )
                            } else {
                                listOf(theme.first, theme.second)
                            }
                        )
                    )
                } else {
                    Modifier
                }
            )
            .clickable(enabled = canEdit, onClick = onEdit)
    ) {
        if (banner != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    ImageView(viewContext).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                },
                update = { imageView ->
                    try {
                        val fileUri = Uri.fromFile(File(banner.localPath))

                        if (Build.VERSION.SDK_INT >= 28) {
                            val source = ImageDecoder.createSource(
                                imageView.context.contentResolver,
                                fileUri
                            )
                            val drawable = ImageDecoder.decodeDrawable(source)
                            imageView.setImageDrawable(drawable)

                            if (drawable is AnimatedImageDrawable) {
                                drawable.start()
                            }
                        } else {
                            imageView.setImageBitmap(
                                BitmapFactory.decodeFile(banner.localPath)
                            )
                        }
                    } catch (_: Exception) {
                        imageView.setImageDrawable(null)
                    }
                }
            )
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (isHumanProfile) {
                        "SOCIALSIM"
                    } else {
                        character?.displayName?.uppercase() ?: "SOCIALSIM"
                    },
                    color = Color.White.copy(alpha = 0.88f),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!isHumanProfile) {
                    Text(
                        text = "A character in your SocialSim world",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        if (canEdit) {
            Text(
                text = if (banner == null) {
                    "Add banner"
                } else {
                    "Change banner"
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun ProfileSubTabs(
    selectedTab: AccountProfileTab,
    onSelect: (AccountProfileTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        AccountProfileTab.values().forEach { tab ->
            val selected = selectedTab == tab

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = when (tab) {
                        AccountProfileTab.POSTS -> "Posts"
                        AccountProfileTab.REPLIES -> "Replies"
                        AccountProfileTab.REPOSTS -> "Reposts"
                        AccountProfileTab.LIKES -> "Likes"
                        AccountProfileTab.FAVORITES -> "Favorites"
                    },
                    color = if (selected) {
                        Color.White
                    } else {
                        AccountProfileMuted
                    },
                    fontWeight = if (selected) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    }
                )

                Spacer(Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            if (selected) {
                                AccountProfileBlue
                            } else {
                                Color.Transparent
                            }
                        )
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

        val characterId = try {
            val link = database.characterAccountLinkDao()
                .getByAccountId(account.id)

            link?.characterId?.takeIf {
                database.characterDao().getById(it)?.isActive == true
            }
        } catch (_: Exception) {
            null
        }

        if (characterId != null) {
            presenceStore.observePresence(characterId).collect {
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
    postRepository: PostRepository,
    database: AppDatabase,
    selectedTab: AccountProfileTab,
    activeAccountId: String?,
    postViewStore: PostViewStore,
    onOpenPost: (String) -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val posts by postRepository
        .postsForAccount(account.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val reposts by postRepository
        .repostsForAccount(account.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val likedPosts by postRepository
        .likedPostsForAccount(account.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val context = androidx.compose.ui.platform.LocalContext.current

    val bookmarkStore = remember(context) {
        PostBookmarkStore(context.applicationContext)
    }

    val favoritePostIds by remember(bookmarkStore, account.id) {
        bookmarkStore.observeFavoritePostIds(account.id)
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    // Observe all non-archived posts so bookmarked replies and repost targets
    // can be resolved and refreshed when their content changes.
    val allAvailablePosts by database.postDao()
        .getTimeline()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val postsById = remember(allAvailablePosts) {
        allAvailablePosts.associateBy { it.id }
    }

    fun isRenderable(post: PostEntity): Boolean {
        return !post.isDeleted &&
            (
                post.content.isNotBlank() ||
                    !post.mediaReferenceId.isNullOrBlank()
                )
    }

    val visiblePosts = when (selectedTab) {
        AccountProfileTab.POSTS -> posts.filter { post ->
            post.parentPostId == null &&
                !post.postType.equals("REPOST", true) &&
                isRenderable(post)
        }

        AccountProfileTab.REPLIES -> posts.filter { post ->
            post.parentPostId != null &&
                !post.postType.equals("REPOST", true) &&
                isRenderable(post)
        }

        AccountProfileTab.REPOSTS -> reposts.filter { repost ->
            if (repost.isDeleted) {
                false
            } else {
                val original = repost.quotedPostId
                    ?.let { postsById[it] }

                original?.let { isRenderable(it) }
                    ?: isRenderable(repost)
            }
        }

        AccountProfileTab.LIKES -> likedPosts.filter { post ->
            post.parentPostId == null &&
                !post.postType.equals("REPOST", true) &&
                isRenderable(post)
        }

        AccountProfileTab.FAVORITES -> allAvailablePosts.filter { post ->
            post.id in favoritePostIds &&
                !post.postType.equals("REPOST", true) &&
                isRenderable(post)
        }.sortedByDescending { it.createdAt }
    }

    if (visiblePosts.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (selectedTab) {
                    AccountProfileTab.POSTS -> "No posts yet"
                    AccountProfileTab.REPLIES -> "No replies yet"
                    AccountProfileTab.REPOSTS -> "No reposts yet"
                    AccountProfileTab.LIKES -> "No liked posts yet"
                    AccountProfileTab.FAVORITES -> "No favorites yet"
                },
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = when (selectedTab) {
                    AccountProfileTab.POSTS ->
                        "When this account posts, its updates will appear here."
                    AccountProfileTab.REPLIES ->
                        "Replies written by this account will appear here."
                    AccountProfileTab.REPOSTS ->
                        "Posts shared again by this account will appear here."
                    AccountProfileTab.LIKES ->
                        "Posts liked by this account will appear here."
                    AccountProfileTab.FAVORITES ->
                        "Posts and replies bookmarked by this account will appear here."
                },
                color = AccountProfileMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    } else {
        Column {
            visiblePosts.forEach { post ->
                AccountProfilePostRow(
                    account = account,
                    linkedCharacter = linkedCharacter,
                    post = post,
                    database = database,
                    isRepost = selectedTab == AccountProfileTab.REPOSTS,
                    isReply = selectedTab == AccountProfileTab.REPLIES ||
                        (
                            selectedTab == AccountProfileTab.FAVORITES &&
                                post.parentPostId != null
                            ),
                    showActualAuthor =
                        selectedTab == AccountProfileTab.LIKES ||
                            selectedTab == AccountProfileTab.REPOSTS ||
                            selectedTab == AccountProfileTab.FAVORITES,
                    activeAccountId = activeAccountId,
                    postRepository = postRepository,
                    postViewStore = postViewStore,
                    onOpenPost = onOpenPost,
                    onOpenProfile = onOpenProfile
                )
            }
        }
    }
}
@Composable
private fun AccountProfilePostRow(
    account: AccountEntity,
    linkedCharacter: CharacterEntity?,
    post: PostEntity,
    database: AppDatabase,
    isRepost: Boolean,
    isReply: Boolean,
    showActualAuthor: Boolean,
    activeAccountId: String?,
    postRepository: PostRepository,
    postViewStore: PostViewStore,
    onOpenPost: (String) -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    var originalPost by remember(post.id) {
        mutableStateOf<PostEntity?>(null)
    }

    var actionMessage by remember(post.id) {
        mutableStateOf<String?>(null)
    }

    val viewedPostId = if (isRepost) {
        post.quotedPostId ?: post.id
    } else {
        post.id
    }

    val displayPost = if (isRepost) originalPost else post

    var resolvedAuthor by remember(viewedPostId) {
        mutableStateOf<AccountEntity?>(null)
    }

    var resolvedCharacter by remember(viewedPostId) {
        mutableStateOf<CharacterEntity?>(null)
    }

    LaunchedEffect(
        displayPost?.authorAccountId,
        displayPost?.authorCharacterId
    ) {
        resolvedAuthor = null
        resolvedCharacter = null

        val authorAccountId = displayPost?.authorAccountId

        if (!authorAccountId.isNullOrBlank()) {
            resolvedAuthor =
                database.accountDao().getById(authorAccountId)
        }

        val authorCharacterId = displayPost?.authorCharacterId

        if (!authorCharacterId.isNullOrBlank()) {
            resolvedCharacter =
                database.characterDao().getById(authorCharacterId)
        }
    }

    val isLiked by if (activeAccountId.isNullOrBlank()) {
        remember(post.id) {
            flowOf(false)
        }.collectAsStateWithLifecycle(initialValue = false)
    } else {
        remember(post.id, activeAccountId) {
            postRepository.isLiked(viewedPostId, activeAccountId)
        }.collectAsStateWithLifecycle(initialValue = false)
    }

    val activeReposts by if (activeAccountId.isNullOrBlank()) {
        remember(post.id) {
            flowOf<List<PostEntity>>(emptyList())
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    } else {
        remember(postRepository, activeAccountId) {
            postRepository.repostsForAccount(activeAccountId)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    }

    val isReposted = activeReposts.any {
        it.quotedPostId == viewedPostId
    }

    val viewCount by remember(viewedPostId) {
        postViewStore.observeViewCount(viewedPostId)
    }.collectAsStateWithLifecycle(initialValue = 0)

    val mediaUri by postRepository
        .mediaUriForPost(displayPost?.mediaReferenceId)
        .collectAsStateWithLifecycle(initialValue = null)

    var parentUsername by remember(post.id) {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(post.parentPostId, isReply) {
        parentUsername = null

        if (isReply && !post.parentPostId.isNullOrBlank()) {
            val parent =
                database.postDao().getById(post.parentPostId!!)

            parentUsername = parent?.let {
                database.accountDao()
                    .getById(it.authorAccountId)
                    ?.username
            } ?: "unknown"
        }
    }

    LaunchedEffect(post.quotedPostId, isRepost) {
        originalPost = null

        if (isRepost && !post.quotedPostId.isNullOrBlank()) {
            originalPost = database.postDao()
                .getById(post.quotedPostId!!)
                ?.takeIf { !it.isDeleted }
        }
    }

    val authorName = if (showActualAuthor) {
        resolvedCharacter?.displayName
            ?: resolvedAuthor?.displayName
            ?: "Unknown account"
    } else {
        linkedCharacter?.displayName ?: account.displayName
    }

    val authorUsername = if (showActualAuthor) {
        resolvedCharacter?.username
            ?: resolvedAuthor?.username
            ?: "unknown"
    } else {
        linkedCharacter?.username ?: account.username
    }

    val originalAuthorAccountId =
        displayPost?.authorAccountId
            ?: post.authorAccountId

    val originalAuthorCharacterId =
        displayPost?.authorCharacterId
            ?: post.authorCharacterId

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onOpenPost(viewedPostId)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (isRepost) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Repeat,
                    contentDescription = null,
                    tint = AccountProfileBlue,
                    modifier = Modifier.size(15.dp)
                )

                Text(
                    " Reposted",
                    color = AccountProfileBlue,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = showActualAuthor &&
                        !originalAuthorAccountId.isNullOrBlank()
                ) {
                    originalAuthorAccountId?.let(onOpenProfile)
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            SocialAvatar(
                displayName = authorName,
                accountId = if (showActualAuthor) {
                    resolvedAuthor?.id ?: originalAuthorAccountId
                } else {
                    displayPost?.authorAccountId ?: account.id
                },
                characterId = if (showActualAuthor) {
                    resolvedCharacter?.id ?: originalAuthorCharacterId
                } else {
                    displayPost?.authorCharacterId ?: linkedCharacter?.id
                },
                size = 42.dp
            )

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    authorName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    "@$authorUsername",
                    color = AccountProfileMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isReply && !parentUsername.isNullOrBlank()) {
            Text(
                text = "Replying to @$parentUsername",
                color = AccountProfileBlue,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(
                    start = 52.dp,
                    top = 7.dp
                )
            )
        }

        val displayContent = if (isRepost) {
            originalPost?.content.orEmpty()
        } else {
            post.content
        }

        if (displayContent.isNotBlank()) {
            Text(
                displayContent,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(
                    start = 52.dp,
                    top = 8.dp
                )
            )
        }

        if (!mediaUri.isNullOrBlank()) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 52.dp,
                        top = 9.dp,
                        end = 4.dp
                    )
                    .height(220.dp)
                    .clip(RoundedCornerShape(12.dp)),
                factory = { viewContext ->
                    ImageView(viewContext).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                },
                update = { imageView ->
                    try {
                        val file = File(mediaUri!!)

                        if (
                            Build.VERSION.SDK_INT >= 28 &&
                            file.extension.equals(
                                "gif",
                                ignoreCase = true
                            )
                        ) {
                            val source = ImageDecoder.createSource(file)
                            val drawable =
                                ImageDecoder.decodeDrawable(source)

                            imageView.setImageDrawable(drawable)

                            if (drawable is AnimatedImageDrawable) {
                                drawable.start()
                            }
                        } else {
                            imageView.setImageURI(Uri.fromFile(file))
                        }
                    } catch (_: Exception) {
                        imageView.setImageDrawable(null)
                    }
                }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 44.dp, top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        onOpenPost(viewedPostId)
                    }
                ) {
                    Icon(
                        Icons.Default.ChatBubbleOutline,
                        contentDescription = "Reply",
                        tint = AccountProfileMuted
                    )
                }

                Text(
                    (displayPost?.replyCount ?: post.replyCount).toString(),
                    color = AccountProfileMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = !activeAccountId.isNullOrBlank() && !isRepost,
                    onClick = {
                        val viewer =
                            activeAccountId ?: return@IconButton

                        scope.launch {
                            try {
                                val created = postRepository.repost(
                                    viewedPostId,
                                    viewer,
                                    null
                                )

                                actionMessage = if (created) {
                                    "Reposted"
                                } else {
                                    "Already reposted"
                                }
                            } catch (exception: Exception) {
                                actionMessage =
                                    exception.message ?: "Could not repost"
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Default.Repeat,
                        contentDescription = "Repost",
                        tint = if (isReposted) {
                            Color(0xFF00BA7C)
                        } else {
                            AccountProfileMuted
                        }
                    )
                }

                Text(
                    (displayPost?.repostCount ?: post.repostCount).toString(),
                    color = AccountProfileMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = !activeAccountId.isNullOrBlank(),
                    onClick = {
                        val viewer =
                            activeAccountId ?: return@IconButton

                        scope.launch {
                            try {
                                postRepository.toggleLike(
                                    viewedPostId,
                                    viewer
                                )
                            } catch (exception: Exception) {
                                actionMessage =
                                    exception.message
                                        ?: "Could not update like"
                            }
                        }
                    }
                ) {
                    Icon(
                        if (isLiked) {
                            Icons.Default.Favorite
                        } else {
                            Icons.Default.FavoriteBorder
                        },
                        contentDescription = "Like",
                        tint = if (isLiked) {
                            Color(0xFFF91880)
                        } else {
                            AccountProfileMuted
                        }
                    )
                }

                Text(
                    (displayPost?.likeCount ?: post.likeCount).toString(),
                    color = AccountProfileMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            PostBookmarkButton(
                postId = viewedPostId,
                accountId = activeAccountId.orEmpty()
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Visibility,
                    contentDescription = "Views",
                    tint = AccountProfileMuted,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(Modifier.width(4.dp))

                Text(
                    viewCount.toString(),
                    color = AccountProfileMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        actionMessage?.let {
            Text(
                it,
                color = AccountProfileBlue,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 52.dp)
            )
        }
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = AccountProfileDivider
    )
}
