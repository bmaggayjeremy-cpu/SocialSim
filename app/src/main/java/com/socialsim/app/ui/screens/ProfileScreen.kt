
package com.socialsim.app.ui.screens

import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.repository.AccountOnboardingRepository
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.FollowRepository
import com.socialsim.app.data.repository.PostRepository
import com.socialsim.app.data.repository.ProfileAppearanceRepository
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.ProfilePicturePreview
import com.socialsim.app.ui.components.UnreadCountBadge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private val ProfileBlue = Color(0xFF1D9BF0)
private val ProfileDivider = Color(0xFF2F3336)
private val ProfileBlack = Color(0xFF000000)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    activeIdentityStore: ActiveIdentityStore,
    activeAccountsFlow: Flow<List<AccountEntity>>
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val accountRepository = remember(database) {
        AccountOnboardingRepository(database)
    }

    val appearanceRepository = remember(database, context) {
        ProfileAppearanceRepository(
            context = context.applicationContext,
            database = database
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

    val accounts by activeAccountsFlow.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )

    val selectableAccounts = activeIdentityStore.selectableAccounts(accounts)

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val selectedAccount = selectableAccounts.firstOrNull {
        it.id == activeAccountId
    }

    /*
     * Observe unread counts for every enabled Main and Alt account.
     *
     * The repository filters out:
     * - disabled accounts (isActive == false)
     * - AI accounts
     *
     * Counts are independent per account, not tied to the
     * currently selected activeAccountId.
     */
    val unreadCountRepository = remember(database, context) {
        UnreadCountRepository(
            database = database,
            context = context.applicationContext
        )
    }

    val accountUnreadCountsFlow = remember(
        unreadCountRepository,
        selectableAccounts
    ) {
        unreadCountRepository.observeUnreadCounts(
            selectableAccounts
        )
    }

    val accountUnreadCounts by accountUnreadCountsFlow
        .collectAsStateWithLifecycle(
            initialValue = emptyMap()
        )

    val majorCharacters by database.characterDao()
        .getMajorCharacters()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var majorAiAccountIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }

    LaunchedEffect(majorCharacters) {
        majorAiAccountIds = majorCharacters.mapNotNull { character ->
            database.characterAccountLinkDao()
                .getByCharacterId(character.id)
                ?.accountId
        }.toSet()
    }

    val majorAiAccounts = accounts.filter {
        it.id in majorAiAccountIds &&
            it.accountType.equals("AI", ignoreCase = true)
    }

    var showAccountSwitcher by remember {
        mutableStateOf(false)
    }

    var showEditProfile by remember {
        mutableStateOf(false)
    }

    var showCreateAlt by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    var isSaving by remember {
        mutableStateOf(false)
    }

    var profileImagePath by remember {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(
        selectedAccount?.id,
        selectedAccount?.profileMediaId
    ) {
        profileImagePath = selectedAccount?.let {
            appearanceRepository.getAccountProfileImagePath(it.id)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ProfileBlack),
        verticalArrangement = Arrangement.Top
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Profile",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )

                    Text(
                        text = selectedAccount?.let { "@${it.username}" }
                            ?: "No active account",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF71767B)
                    )
                }

                IconButton(
                    onClick = {
                        showAccountSwitcher = true
                    }
                ) {
                    ProfilePicturePreview(
                        displayName = selectedAccount?.displayName ?: "Profile",
                        imagePath = profileImagePath,
                        size = 42.dp
                    )
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = ProfileDivider
            )
        }

        if (selectedAccount == null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "No active profile",
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge
                    )

                    Text(
                        text = "Choose a Main or Alt account to view its profile.",
                        color = Color(0xFF71767B)
                    )

                    Button(
                        onClick = {
                            showAccountSwitcher = true
                        }
                    ) {
                        Text("Choose account")
                    }
                }
            }
        } else {
            val account = selectedAccount

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(ProfileBlue)
                ) {
                    Text(
                        text = "SOCIALSIM",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp),
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.titleMedium,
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
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(ProfileBlack)
                            .padding(4.dp)
                    ) {
                        ProfilePicturePreview(
                            displayName = account.displayName,
                            imagePath = profileImagePath,
                            size = 84.dp
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            showEditProfile = true
                        },
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Edit profile")
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = account.displayName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = "@${account.username}",
                        color = Color(0xFF71767B),
                        style = MaterialTheme.typography.bodyMedium
                    )

                    if (account.bio.isNotBlank()) {
                        Text(
                            text = account.bio,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    Text(
                        text = if (account.isMain) "Main account" else "Alt account",
                        color = ProfileBlue,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                ProfileStatistics(
                    accountId = account.id,
                    followRepository = followRepository
                )

                HorizontalDivider(
                    thickness = 1.dp,
                    color = ProfileDivider
                )

                Text(
                    text = "Posts",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(
                        horizontal = 16.dp,
                        vertical = 16.dp
                    )
                )
            }

            item {
                AccountTimeline(
                    account = account,
                    postRepository = postRepository
                )
            }
        }

        item {
            statusMessage?.let { message ->
                Text(
                    text = message,
                    color = ProfileBlue,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        item {
            Spacer(
                modifier = Modifier.height(24.dp)
            )
        }
    }

    if (showAccountSwitcher) {
        ModalBottomSheet(
            onDismissRequest = {
                showAccountSwitcher = false
            },
            containerColor = Color(0xFF16181C),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Switch account",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    IconButton(
                        onClick = {
                            showAccountSwitcher = false
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close"
                        )
                    }
                }

                selectableAccounts.forEach { account ->
                    SwitcherAccountRow(
                        account = account,
                        selected = account.id == activeAccountId,
                        appearanceRepository = appearanceRepository,
                        unreadCount = accountUnreadCounts[
                            account.id
                        ]?.totalCount ?: 0,
                        onClick = {
                            scope.launch {
                                try {
                                    activeIdentityStore.setActiveAccount(account.id)
                                    showAccountSwitcher = false
                                    statusMessage = "Switched to ${account.displayName}."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Could not switch accounts."
                                }
                            }
                        }
                    )
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = ProfileDivider
                )

                OutlinedButton(
                    onClick = {
                        showCreateAlt = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.PersonAdd,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Create an Alt account")
                }

                Text(
                    text = "Major AI accounts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "These accounts belong to your AI characters. They are visible here but cannot be selected as your personal identity.",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.bodySmall
                )

                if (majorAiAccounts.isEmpty()) {
                    Text(
                        text = "No Major AI accounts yet.",
                        color = Color(0xFF71767B)
                    )
                } else {
                    majorAiAccounts.forEach { account ->
                        SwitcherAccountRow(
                            account = account,
                            selected = false,
                            appearanceRepository = appearanceRepository,
                            readOnly = true,
                            unreadCount = 0,
                            onClick = {}
                        )
                    }
                }
            }
        }
    }

    if (showEditProfile && selectedAccount != null) {
        EditProfileDialog(
            account = selectedAccount,
            appearanceRepository = appearanceRepository,
            onDismiss = {
                if (!isSaving) {
                    showEditProfile = false
                }
            },
            onSave = { displayName, bio, appearance, photoUri ->
                scope.launch {
                    isSaving = true

                    try {
                        val saved = appearanceRepository.saveAccountProfile(
                            accountId = selectedAccount.id,
                            photoUri = photoUri,
                            appearanceDescription = appearance
                        )

                        database.accountDao().update(
                            saved.copy(
                                displayName = displayName.trim(),
                                bio = bio.trim(),
                                updatedAt = System.currentTimeMillis()
                            )
                        )

                        profileImagePath =
                            appearanceRepository.getAccountProfileImagePath(
                                selectedAccount.id
                            )

                        statusMessage = "Your profile has been updated."
                        showEditProfile = false
                    } catch (exception: Exception) {
                        statusMessage = exception.message
                            ?: "Could not save your profile."
                    } finally {
                        isSaving = false
                    }
                }
            },
            isSaving = isSaving
        )
    }

    if (showCreateAlt) {
        CreateAltAccountDialog(
            onDismiss = {
                showCreateAlt = false
            },
            onCreate = { displayName, handle, bio ->
                scope.launch {
                    try {
                        val account = accountRepository.createUserAccount(
                            displayName = displayName,
                            rawHandle = handle,
                            bio = bio,
                            requestedType = "ALT"
                        )

                        activeIdentityStore.setActiveAccount(account.id)
                        showCreateAlt = false
                        showAccountSwitcher = false
                        statusMessage = "Your Alt account is ready."
                    } catch (exception: Exception) {
                        statusMessage = exception.message
                            ?: "Could not create the Alt account."
                    }
                }
            }
        )
    }
}

@Composable
private fun ProfileStatistics(
    accountId: String,
    followRepository: FollowRepository
) {
    val followingCount by followRepository
        .followingCount(accountId)
        .collectAsStateWithLifecycle(initialValue = 0)

    val followerCount by followRepository
        .followerCount(accountId)
        .collectAsStateWithLifecycle(initialValue = 0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = followingCount.toString(),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Following",
                color = Color(0xFF71767B)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = followerCount.toString(),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Followers",
                color = Color(0xFF71767B)
            )
        }
    }
}

@Composable
private fun AccountTimeline(
    account: AccountEntity,
    postRepository: PostRepository
) {
    val allPosts by postRepository
        .postsForAccount(account.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val posts = allPosts.filter { post ->
        post.parentPostId == null &&
            !post.isDeleted &&
            (
                post.content.isNotBlank() ||
                    !post.mediaReferenceId.isNullOrBlank()
                )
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
                color = Color(0xFF71767B),
                style = MaterialTheme.typography.bodySmall
            )
        }
    } else {
        Column {
            posts.forEach { post ->
                ProfilePostRow(
                    account = account,
                    post = post
                )
            }
        }
    }
}

@Composable
private fun ProfilePostRow(
    account: AccountEntity,
    post: PostEntity
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            SocialAvatar(
                displayName = account.displayName,
                accountId = account.id,
                size = 42.dp
            )

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = account.displayName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "@${account.username} · ${
                        DateUtils.getRelativeTimeSpanString(
                            post.createdAt,
                            System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS
                        )
                    }",
                    color = Color(0xFF71767B),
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
        } else if (!post.mediaReferenceId.isNullOrBlank()) {
            Text(
                text = "Photo or GIF attachment",
                color = Color(0xFF71767B),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(
                    start = 52.dp,
                    top = 9.dp
                )
            )
        }
    }

    HorizontalDivider(
        thickness = 1.dp,
        color = ProfileDivider
    )
}

@Composable
private fun SwitcherAccountRow(
    account: AccountEntity,
    selected: Boolean,
    appearanceRepository: ProfileAppearanceRepository,
    readOnly: Boolean = false,
    unreadCount: Int = 0,
    onClick: () -> Unit
) {
    val imagePath by produceState<String?>(
        initialValue = null,
        account.id,
        account.profileMediaId
    ) {
        value = appearanceRepository.getAccountProfileImagePath(account.id)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                enabled = !readOnly,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            ProfilePicturePreview(
                displayName = account.displayName,
                imagePath = imagePath,
                size = 48.dp
            )

            UnreadCountBadge(
                count = unreadCount,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = account.displayName,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "@${account.username}",
                color = Color(0xFF71767B),
                style = MaterialTheme.typography.bodySmall
            )
        }

        Text(
            text = when {
                readOnly -> "AI · View only"
                selected -> "Active"
                account.isMain -> "Main"
                else -> "Alt"
            },
            color = if (selected) ProfileBlue else Color(0xFF71767B),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun EditProfileDialog(
    account: AccountEntity,
    appearanceRepository: ProfileAppearanceRepository,
    onDismiss: () -> Unit,
    onSave: (
        displayName: String,
        bio: String,
        appearance: String,
        photoUri: Uri?
    ) -> Unit,
    isSaving: Boolean
) {
    var displayName by remember(account.id) {
        mutableStateOf(account.displayName)
    }

    var bio by remember(account.id) {
        mutableStateOf(account.bio)
    }

    var appearance by remember(account.id) {
        mutableStateOf("")
    }

    var selectedPhotoUri by remember(account.id) {
        mutableStateOf<Uri?>(null)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        selectedPhotoUri = uri
    }

    LaunchedEffect(account.id) {
        appearance = appearanceRepository
            .getAccountAppearanceDescription(account.id)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Edit profile")
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (selectedPhotoUri == null) {
                            "Choose profile picture"
                        } else {
                            "Picture selected"
                        }
                    )
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = {
                        displayName = it.take(40)
                    },
                    label = {
                        Text("Display name")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = bio,
                    onValueChange = {
                        bio = it.take(160)
                    },
                    label = {
                        Text("Bio")
                    },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = appearance,
                    onValueChange = {
                        appearance = it.take(1200)
                    },
                    label = {
                        Text("Written visual appearance")
                    },
                    placeholder = {
                        Text("Describe the appearance to use in roleplay scene images")
                    },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        displayName,
                        bio,
                        appearance,
                        selectedPhotoUri
                    )
                },
                enabled = !isSaving &&
                    displayName.isNotBlank() &&
                    bio.length <= 160
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun CreateAltAccountDialog(
    onDismiss: () -> Unit,
    onCreate: (
        displayName: String,
        handle: String,
        bio: String
    ) -> Unit
) {
    var displayName by remember {
        mutableStateOf("")
    }

    var handle by remember {
        mutableStateOf("")
    }

    var bio by remember {
        mutableStateOf("")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Create Alt account")
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = {
                        displayName = it.take(40)
                    },
                    label = {
                        Text("Display name")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = handle,
                    onValueChange = {
                        handle = it.take(30)
                    },
                    label = {
                        Text("@handle")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = bio,
                    onValueChange = {
                        bio = it.take(160)
                    },
                    label = {
                        Text("Bio (optional)")
                    },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Handles are automatically normalized and must be unique across user and AI accounts.",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(
                        displayName,
                        handle,
                        bio
                    )
                },
                enabled = displayName.isNotBlank() &&
                    handle.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text("Cancel")
            }
        }
    )
}
