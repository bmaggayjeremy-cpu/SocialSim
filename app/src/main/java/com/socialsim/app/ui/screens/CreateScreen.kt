
package com.socialsim.app.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.PostMediaRepository
import com.socialsim.app.data.repository.PostRepository
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun CreateScreen(
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore
) {
    val context = LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val postMediaRepository = remember(context, database) {
        PostMediaRepository(
            context = context.applicationContext,
            database = database
        )
    }

    val allAccounts by postRepository.activeAccounts
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val accounts = activeIdentityStore.selectableAccounts(allAccounts)

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val selectedAccountId = activeAccountIdValue.orEmpty()

    val characters by postRepository.characters
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedCharacterId by remember {
        mutableStateOf("")
    }

    var content by remember {
        mutableStateOf("")
    }

    var editingPostId by remember {
        mutableStateOf<String?>(null)
    }

    var characterMenuExpanded by remember {
        mutableStateOf(false)
    }

    var pendingDeletePostId by remember {
        mutableStateOf<String?>(null)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    var isSaving by remember {
        mutableStateOf(false)
    }

    var selectedMediaUri by remember {
        mutableStateOf<Uri?>(null)
    }

    var selectedMediaType by remember {
        mutableStateOf<String?>(null)
    }

    var selectedMediaName by remember {
        mutableStateOf<String?>(null)
    }

    val coroutineScope = rememberCoroutineScope()

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val mimeType = context.contentResolver.getType(uri)
                ?.lowercase()
                .orEmpty()

            if (
                mimeType.startsWith("image/") ||
                mimeType.startsWith("video/")
            ) {
                selectedMediaUri = uri
                selectedMediaType = if (
                    mimeType.startsWith("video/")
                ) {
                    "VIDEO"
                } else {
                    "IMAGE"
                }
                selectedMediaName = getSelectedFileName(context, uri)
                statusMessage = null
            } else {
                statusMessage = "Please select an image or video."
            }
        }
    }

    LaunchedEffect(selectedAccountId) {
        editingPostId = null
        content = ""
        selectedCharacterId = ""
        pendingDeletePostId = null
        selectedMediaUri = null
        selectedMediaType = null
        selectedMediaName = null
        statusMessage = null
    }

    val accountPosts by postRepository
        .postsForAccount(selectedAccountId)
        .collectAsState(initial = emptyList())

    val selectedAccount = accounts.firstOrNull {
        it.id == selectedAccountId
    }

    val selectedCharacter = characters.firstOrNull {
        it.id == selectedCharacterId
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "Create",
                    style = MaterialTheme.typography.headlineMedium
                )

                Text(
                    "Share a thought, photo, or video with your SocialSim world.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        item {
            if (selectedAccount != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SocialAvatar(
                        displayName = selectedAccount.displayName,
                        accountId = selectedAccount.id,
                        size = 46.dp
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "Posting as ${selectedAccount.displayName}",
                            style = MaterialTheme.typography.titleSmall
                        )

                        Text(
                            "@${selectedAccount.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    "Select a Main or Alt identity in Profile before creating posts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                "This account owns the post. AI accounts cannot be selected here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Post as character (optional)",
                        style = MaterialTheme.typography.titleSmall
                    )

                    Box {
                        OutlinedButton(
                            onClick = {
                                characterMenuExpanded = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                selectedCharacter?.let {
                                    "${it.displayName}  @${it.username}"
                                } ?: "Post as account"
                            )
                        }

                        DropdownMenu(
                            expanded = characterMenuExpanded,
                            onDismissRequest = {
                                characterMenuExpanded = false
                            }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text("Post as account")
                                },
                                onClick = {
                                    selectedCharacterId = ""
                                    characterMenuExpanded = false
                                }
                            )

                            characters.forEach { character ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "${character.displayName}  @${character.username}"
                                        )
                                    },
                                    onClick = {
                                        selectedCharacterId = character.id
                                        characterMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = content,
                        onValueChange = {
                            content = it
                            statusMessage = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text("What's happening?")
                        },
                        placeholder = {
                            Text("Write a caption or describe your media...")
                        },
                        minLines = 4,
                        maxLines = 10,
                        enabled = !isSaving
                    )

                    OutlinedButton(
                        onClick = {
                            galleryPicker.launch(
                                arrayOf("image/*", "video/*")
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving && editingPostId == null
                    ) {
                        Text(
                            if (selectedMediaUri == null) {
                                "Add photo or video"
                            } else {
                                "Change photo or video"
                            }
                        )
                    }

                    if (selectedMediaUri != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    if (selectedMediaType == "VIDEO") {
                                        "Video selected"
                                    } else {
                                        "Photo selected"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )

                                Text(
                                    selectedMediaName ?: "Selected gallery file",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                TextButton(
                                    onClick = {
                                        selectedMediaUri = null
                                        selectedMediaType = null
                                        selectedMediaName = null
                                    },
                                    enabled = !isSaving
                                ) {
                                    Text("Remove attachment")
                                }
                            }
                        }

                        Text(
                            "Add a caption or describe what the photo or video shows. SocialSim's local text models use your description and the media type as context.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        "Posts are published with PUBLIC visibility. Images up to 30 MB and videos up to 150 MB are supported.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            val accountId = selectedAccountId
                            val characterId = selectedCharacterId
                                .takeIf { it.isNotBlank() }

                            val postContent = content
                            val mediaUri = selectedMediaUri
                            val postIdToEdit = editingPostId

                            coroutineScope.launch {
                                isSaving = true
                                statusMessage = null

                                try {
                                    if (postIdToEdit != null) {
                                        postRepository.updateTextPost(
                                            postId = postIdToEdit,
                                            accountId = accountId,
                                            characterId = characterId,
                                            content = postContent
                                        )

                                        statusMessage = "Post updated successfully."
                                    } else if (mediaUri != null) {
                                        postMediaRepository.createMediaPost(
                                            accountId = accountId,
                                            characterId = characterId,
                                            caption = postContent,
                                            selectedMediaUri = mediaUri
                                        )

                                        statusMessage = "Photo or video published successfully."
                                    } else {
                                        postRepository.createTextPost(
                                            accountId = accountId,
                                            characterId = characterId,
                                            content = postContent
                                        )

                                        statusMessage = "Post published successfully."
                                    }

                                    content = ""
                                    selectedCharacterId = ""
                                    editingPostId = null
                                    selectedMediaUri = null
                                    selectedMediaType = null
                                    selectedMediaName = null
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "The post could not be saved."
                                } finally {
                                    isSaving = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = selectedAccountId.isNotBlank() &&
                            !isSaving &&
                            (
                                content.isNotBlank() ||
                                    selectedMediaUri != null
                                )
                    ) {
                        Text(
                            when {
                                isSaving -> "Saving…"
                                editingPostId != null -> "Save changes"
                                selectedMediaUri != null -> "Publish media post"
                                else -> "Publish post"
                            }
                        )
                    }

                    if (editingPostId != null) {
                        TextButton(
                            onClick = {
                                editingPostId = null
                                content = ""
                                selectedCharacterId = ""
                                statusMessage = null
                            }
                        ) {
                            Text("Cancel editing")
                        }
                    }

                    statusMessage?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            Text(
                "Posts owned by this account",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (selectedAccountId.isBlank()) {
            item {
                EmptySectionCard(
                    "No active account",
                    "Create or activate a Main or Alt account before publishing posts."
                )
            }
        } else if (accountPosts.isEmpty()) {
            item {
                EmptySectionCard(
                    "No posts yet",
                    "This account has not published any posts yet."
                )
            }
        } else {
            items(
                accountPosts,
                key = { it.id }
            ) { post ->
                OwnedPostCard(
                    post = post,
                    characters = characters,
                    accountName = selectedAccount?.displayName ?: "Account",
                    accountUsername = selectedAccount?.username ?: "unknown",
                    onEdit = {
                        editingPostId = post.id
                        content = post.content
                        selectedCharacterId = post.authorCharacterId.orEmpty()
                        selectedMediaUri = null
                        selectedMediaType = null
                        selectedMediaName = null
                        statusMessage = null
                    },
                    onDelete = {
                        pendingDeletePostId = post.id
                    }
                )
            }
        }
    }

    if (pendingDeletePostId != null) {
        AlertDialog(
            onDismissRequest = {
                pendingDeletePostId = null
            },
            title = {
                Text("Delete this post?")
            },
            text = {
                Text(
                    "The post will be archived and removed from the public timeline. You can add restoration controls in a later batch."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val postId = pendingDeletePostId
                        val accountId = selectedAccountId
                        pendingDeletePostId = null

                        if (postId != null) {
                            coroutineScope.launch {
                                try {
                                    postRepository.archivePost(
                                        postId,
                                        accountId
                                    )

                                    if (editingPostId == postId) {
                                        editingPostId = null
                                        content = ""
                                        selectedCharacterId = ""
                                    }

                                    statusMessage = "Post archived."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "The post could not be deleted."
                                }
                            }
                        }
                    }
                ) {
                    Text("Archive post")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDeletePostId = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun getSelectedFileName(
    context: Context,
    uri: Uri
): String? {
    return try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val columnIndex = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )

                if (columnIndex >= 0) {
                    cursor.getString(columnIndex)
                } else {
                    null
                }
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun OwnedPostCard(
    post: PostEntity,
    characters: List<CharacterEntity>,
    accountName: String,
    accountUsername: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val character = characters.firstOrNull {
        it.id == post.authorCharacterId
    }

    val authorName = character?.displayName ?: accountName
    val authorHandle = character?.username ?: accountUsername

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SocialAvatar(
                displayName = authorName,
                accountId = post.authorAccountId,
                characterId = post.authorCharacterId,
                size = 44.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        authorName,
                        style = MaterialTheme.typography.labelLarge
                    )

                    Text(
                        "@$authorHandle",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        "· ${
                            DateFormat.getDateTimeInstance(
                                DateFormat.SHORT,
                                DateFormat.SHORT
                            ).format(Date(post.createdAt))
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (post.content.isNotBlank()) {
                    Text(
                        post.content,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }

                if (post.postType == "IMAGE" || post.postType == "VIDEO") {
                    Text(
                        if (post.postType == "VIDEO") {
                            "Video attachment"
                        } else {
                            "Photo attachment"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onEdit) {
                        Text("Edit")
                    }

                    TextButton(onClick = onDelete) {
                        Text("Delete")
                    }
                }
            }
        }

        CreateHairline()
    }
}

@Composable
private fun CreateHairline() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}
