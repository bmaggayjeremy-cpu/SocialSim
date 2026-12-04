package com.socialsim.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.BackupRestoreRepository
import kotlinx.coroutines.launch

@Composable
fun BackupRestoreScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val repository = remember(database, context) {
        BackupRestoreRepository(
            context = context,
            database = database
        )
    }

    var isBusy by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf(
            "Choose an operation to protect or restore your SocialSim data."
        )
    }

    var selectedBackupUri by remember {
        mutableStateOf<Uri?>(null)
    }

    var selectedBackupName by remember {
        mutableStateOf("")
    }

    var showRestoreWarning by remember {
        mutableStateOf(false)
    }

    val folderPicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree()
        ) { folderUri ->

            if (folderUri != null) {
                scope.launch {
                    isBusy = true
                    statusMessage =
                        "Creating your backup. Please keep SocialSim open..."

                    try {
                        val result = repository.createBackup(folderUri)

                        statusMessage =
                            "${result.message}\n\nFile: ${result.fileName}"

                    } catch (exception: Exception) {
                        statusMessage =
                            "Backup failed: ${
                                exception.message
                                    ?: "An unexpected error occurred."
                            }"

                    } finally {
                        isBusy = false
                    }
                }
            }
        }

    val backupPicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { backupUri ->

            if (backupUri != null) {
                selectedBackupUri = backupUri

                selectedBackupName = try {
                    context.contentResolver.query(
                        backupUri,
                        arrayOf(
                            android.provider.OpenableColumns.DISPLAY_NAME
                        ),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            cursor.getString(0) ?: "Selected backup"
                        } else {
                            "Selected backup"
                        }
                    } ?: "Selected backup"
                } catch (_: Exception) {
                    "Selected backup"
                }

                showRestoreWarning = true
            }
        }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        TextButton(
            onClick = onBack,
            enabled = !isBusy
        ) {
            Text("← Back to Manage")
        }

        ScreenHeading(
            title = "Backup & Restore",
            subtitle = "Protect your SocialSim world"
        )

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "What is included?",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = """
                        • Characters and AI accounts
                        • Character-account links
                        • Relationships and memories
                        • Posts, likes, follows, and stories
                        • Conversations and direct messages
                        • Activity records and character snapshots
                        • Local roleplay images and media
                    """.trimIndent(),
                    style = MaterialTheme.typography.bodyMedium
                )

                Text(
                    text = "Large .gguf AI model files are deliberately excluded. They remain separate from your backup.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Create a backup",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = "Choose the Documents folder in Android's folder picker. SocialSim will create or reuse Documents/SocialSimBackups and save a timestamped backup inside it.",
                    style = MaterialTheme.typography.bodyMedium
                )

                Button(
                    onClick = {
                        folderPicker.launch(null)
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Choose Documents Folder")
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Restore a backup",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = "Choose a previously created SocialSim .zip backup. SocialSim checks its format, database version, file sizes, SHA-256 hashes, and database integrity before restoring.",
                    style = MaterialTheme.typography.bodyMedium
                )

                OutlinedButton(
                    onClick = {
                        backupPicker.launch(
                            arrayOf("*/*")
                        )
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Choose Backup File")
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isBusy) {
                        "Operation in progress"
                    } else {
                        "Status and results"
                    },
                    style = MaterialTheme.typography.titleMedium
                )

                if (isBusy) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = statusMessage,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        Text(
            text = "Important: Keep a backup somewhere outside your phone too. A backup stored only on the phone may be lost if the phone is damaged or reset.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showRestoreWarning) {
        AlertDialog(
            onDismissRequest = {
                showRestoreWarning = false
                selectedBackupUri = null
            },
            title = {
                Text("Overwrite existing SocialSim data?")
            },
            text = {
                Text(
                    """
                    You selected:

                    $selectedBackupName

                    Restoring this backup will REPLACE the current SocialSim database and local roleplay images.

                    Characters, accounts, memories, relationships, posts, messages, stories, and other saved records created after this backup will be lost.

                    This is not an append or merge operation.

                    Make sure you have a recent backup of your current data before continuing.
                    """.trimIndent()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val uri = selectedBackupUri

                        showRestoreWarning = false
                        selectedBackupUri = null

                        if (uri != null) {
                            scope.launch {
                                isBusy = true
                                statusMessage =
                                    "Checking and restoring your backup. Please keep SocialSim open..."

                                try {
                                    val result =
                                        repository.restoreBackup(uri)

                                    statusMessage =
                                        "${result.message}\n\nFile: ${result.fileName}"

                                } catch (exception: Exception) {
                                    statusMessage =
                                        "Restore failed: ${
                                            exception.message
                                                ?: "An unexpected error occurred."
                                        }"

                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    }
                ) {
                    Text("Yes, Replace My Data")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRestoreWarning = false
                        selectedBackupUri = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
