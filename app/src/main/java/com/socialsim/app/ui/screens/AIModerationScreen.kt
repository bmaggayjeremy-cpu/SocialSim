package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.repository.MajorAIModerationRepository
import com.socialsim.app.data.repository.ModeratableMajorContent
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun AIModerationScreen(
    repository: MajorAIModerationRepository,
    onBack: () -> Unit
) {
    val content by repository.moderatableContent
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val scope = rememberCoroutineScope()

    var selectedContent by remember {
        mutableStateOf<ModeratableMajorContent?>(null)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    var isProcessing by remember {
        mutableStateOf(false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeading(
            title = "AI Moderation",
            subtitle = "Review and archive content from major AI characters"
        )

        Text(
            text = "Only content linked to an AI account and a major character appears here. NPCs and Main/Alt accounts are kept separate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${content.size} items",
                style = MaterialTheme.typography.titleMedium
            )

            OutlinedButton(
                onClick = onBack
            ) {
                Text("Back to Manage")
            }
        }

        statusMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (content.isEmpty()) {
            EmptySectionCard(
                title = "Nothing to moderate",
                description = "No active posts, comments, or replies linked to major AI accounts were found."
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = content,
                    key = { it.post.id }
                ) { item ->
                    MajorAIContentCard(
                        item = item,
                        onArchive = {
                            selectedContent = item
                        }
                    )
                }
            }
        }
    }

    selectedContent?.let { item ->
        AlertDialog(
            onDismissRequest = {
                if (!isProcessing) {
                    selectedContent = null
                }
            },
            title = {
                Text("Archive this content?")
            },
            text = {
                Text(
                    "This will hide the ${item.post.postType.lowercase()} by ${item.character.displayName} from active social feeds. It will not permanently erase the record."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isProcessing,
                    onClick = {
                        isProcessing = true

                        scope.launch {
                            try {
                                repository.archiveMajorAIContent(
                                    item.post.id
                                )

                                statusMessage =
                                    "Content by ${item.character.displayName} was archived."

                            } catch (exception: Exception) {
                                statusMessage = exception.message
                                    ?: "Unable to archive this content."
                            } finally {
                                isProcessing = false
                                selectedContent = null
                            }
                        }
                    }
                ) {
                    Text(
                        if (isProcessing) "Archiving..." else "Archive"
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isProcessing,
                    onClick = {
                        selectedContent = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MajorAIContentCard(
    item: ModeratableMajorContent,
    onArchive: () -> Unit
) {
    val post = item.post

    val contentType = when (post.postType.uppercase()) {
        "COMMENT" -> "Comment"
        "REPLY" -> "Reply"
        else -> "Post"
    }

    val formattedDate = DateFormat.getDateTimeInstance(
        DateFormat.MEDIUM,
        DateFormat.SHORT
    ).format(Date(post.createdAt))

    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = item.character.displayName,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "@${item.character.username} · Major AI",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                text = "AI account: @${item.account.username}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "$contentType · $formattedDate",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = post.content.ifBlank { "(No text content)" },
                style = MaterialTheme.typography.bodyLarge
            )

            Button(
                onClick = onArchive,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Archive $contentType")
            }
        }
    }
}
