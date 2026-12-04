package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.repository.PostRepository
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun CreateScreen(
    postRepository: PostRepository
) {
    val accounts by postRepository.activeAccounts.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )

    val characters by postRepository.characters.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )

    var selectedAccountId by remember { mutableStateOf("") }
    var selectedCharacterId by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var editingPostId by remember { mutableStateOf<String?>(null) }

    var accountMenuExpanded by remember { mutableStateOf(false) }
    var characterMenuExpanded by remember { mutableStateOf(false) }

    var pendingDeletePostId by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(accounts) {
        if (
            accounts.isNotEmpty() &&
            accounts.none { it.id == selectedAccountId }
        ) {
            selectedAccountId = accounts.firstOrNull { it.isMain }?.id
                ?: accounts.first().id
        }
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
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeading(
                title = "Create",
                subtitle = "Publish and manage text posts"
            )
        }

        item {
            Text(
                text = "Posting account",
                style = MaterialTheme.typography.titleSmall
            )

            Box {
                OutlinedButton(
                    onClick = { accountMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = accounts.isNotEmpty()
                ) {
                    Text(
                        selectedAccount?.let {
                            "${it.displayName} (@${it.username})"
                        } ?: "No active account available"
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
                                editingPostId = null
                                content = ""
                                selectedCharacterId = ""
                                accountMenuExpanded = false
                                statusMessage = null
                            }
                        )
                    }
                }
            }

            Text(
                text = "This account owns the post.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Text(
                text = "Post as character (optional)",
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
                            "${it.displayName} (@${it.username})"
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
                                    "${character.displayName} (@${character.username})"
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
        }

        item {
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
                    Text("Write your post...")
                },
                minLines = 4,
                maxLines = 10,
                enabled = !isSaving
            )
        }

        item {
            Text(
                text = "Posts are currently published with PUBLIC visibility. Media, polls, and quote posts will be added in later batches.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = {
                    val accountId = selectedAccountId
                    val characterId = selectedCharacterId.takeIf {
                        it.isNotBlank()
                    }
                    val postContent = content

                    coroutineScope.launch {
                        isSaving = true
                        statusMessage = null

                        try {
                            val postId = editingPostId

                            if (postId == null) {
                                postRepository.createTextPost(
                                    accountId = accountId,
                                    characterId = characterId,
                                    content = postContent
                                )

                                statusMessage = "Post published successfully."
                            } else {
                                postRepository.updateTextPost(
                                    postId = postId,
                                    accountId = accountId,
                                    characterId = characterId,
                                    content = postContent
                                )

                                statusMessage = "Post updated successfully."
                            }

                            content = ""
                            selectedCharacterId = ""
                            editingPostId = null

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
                    content.isNotBlank() &&
                    !isSaving
            ) {
                Text(
                    when {
                        isSaving -> "Saving..."
                        editingPostId != null -> "Save changes"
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

            statusMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        item {
            Text(
                text = "Posts owned by this account",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (selectedAccountId.isBlank()) {
            item {
                Text(
                    "Create or activate an account before publishing posts."
                )
            }
        } else if (accountPosts.isEmpty()) {
            item {
                Text(
                    text = "This account has not published any posts yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(
                items = accountPosts,
                key = { it.id }
            ) { post ->
                OwnedPostCard(
                    post = post,
                    characters = characters,
                    onEdit = {
                        editingPostId = post.id
                        content = post.content
                        selectedCharacterId =
                            post.authorCharacterId.orEmpty()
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

@Composable
private fun OwnedPostCard(
    post: PostEntity,
    characters: List<CharacterEntity>,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val character = characters.firstOrNull {
        it.id == post.authorCharacterId
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = character?.let {
                    "Posted as ${it.displayName}"
                } ?: "Posted by account",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = post.content,
                style = MaterialTheme.typography.bodyLarge
            )

            Text(
                text = DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM,
                    DateFormat.SHORT
                ).format(Date(post.createdAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            androidx.compose.foundation.layout.Row(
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
}
