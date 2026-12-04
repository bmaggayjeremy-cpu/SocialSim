package com.socialsim.app.ui.screens

import android.content.Intent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.data.repository.StorageOverview
import com.socialsim.app.data.repository.StorageUsageRepository
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun StorageManagementScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember(context) {
        StorageUsageRepository(context)
    }

    val assignmentStore = remember(context) {
        ModelAssignmentStore(context)
    }

    val assignments by assignmentStore.assignments.collectAsState(
        initial = emptyMap()
    )

    var selectedBackupTreeUri by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var overview by remember {
        mutableStateOf<StorageOverview?>(null)
    }

    var isBusy by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf("Reading SocialSim storage...")
    }

    var refreshKey by remember {
        mutableIntStateOf(0)
    }

    var showCacheWarning by remember {
        mutableStateOf(false)
    }

    val folderPicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree()
        ) { uri: Uri? ->

            if (uri != null) {

                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                    // The current scan can still use the returned URI.
                }

                selectedBackupTreeUri = uri.toString()
                refreshKey++
            }
        }

    LaunchedEffect(
        assignments,
        selectedBackupTreeUri,
        refreshKey
    ) {
        isBusy = true
        statusMessage = "Measuring storage usage..."

        try {
            val backupUri = selectedBackupTreeUri?.let {
                Uri.parse(it)
            }

            overview = repository.scan(
                assignments = assignments,
                backupTreeUri = backupUri
            )

            statusMessage = "Storage scan completed."

        } catch (exception: Exception) {
            statusMessage =
                "Storage scan failed: ${
                    exception.message ?: "Unknown error"
                }"

        } finally {
            isBusy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        TextButton(
            onClick = onBack,
            enabled = !isBusy
        ) {
            Text("← Back to Manage")
        }

        ScreenHeading(
            title = "Storage Management",
            subtitle = "Review SocialSim storage on this device"
        )

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Total app-private storage",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = overview?.let {
                        formatStorageBytes(it.totalPrivateBytes)
                    } ?: "Measuring...",
                    style = MaterialTheme.typography.headlineMedium
                )

                Text(
                    text = "Includes app-private files, temporary cache, and the SocialSim database with SQLite support files.",
                    style = MaterialTheme.typography.bodySmall
                )

                OutlinedButton(
                    onClick = {
                        refreshKey++
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Refresh Storage")
                }
            }
        }

        StorageSection(
            title = "AI model files",
            value = overview?.let {
                "${formatStorageBytes(it.modelBytes)} • ${it.modelGgufFileCount} local GGUF file(s)"
            } ?: "Measuring..."
        ) {
            Text(
                text = "Local copies are stored in SocialSim's private models folder. The original files you selected may be stored elsewhere on your phone."
            )

            if (overview?.modelAssignments?.isNotEmpty() == true) {
                overview!!.modelAssignments.forEach { model ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = model.roleName,
                            style = MaterialTheme.typography.titleSmall
                        )

                        Text(
                            text = "Assigned source: ${
                                model.assignedFileName ?: "No model assigned"
                            }"
                        )

                        if (model.assignedFileName != null) {
                            Text(
                                text = "Recorded source size: ${
                                    formatStorageBytes(model.assignedSourceBytes)
                                }"
                            )
                        }

                        Text(
                            text = "Private local copy: ${
                                formatStorageBytes(model.localCopyBytes)
                            }"
                        )
                    }
                }
            } else {
                Text("No GGUF model assignments have been recorded.")
            }

            Text(
                text = "Safety: this screen does not delete, move, replace, or modify model files or model assignments.",
                color = MaterialTheme.colorScheme.primary
            )
        }

        StorageSection(
            title = "Generated Local Dream images",
            value = overview?.let {
                "${formatStorageBytes(it.roleplayImageBytes)} • ${it.roleplayImageCount} file(s)"
            } ?: "Measuring..."
        ) {
            Text(
                text = "These are the generated roleplay images saved inside SocialSim. They are kept in place because posts and media records may refer to them."
            )

            Text(
                text = "Safety: generated images are measured only. No image deletion control is provided."
            )
        }

        StorageSection(
            title = "Database",
            value = overview?.let {
                formatStorageBytes(it.databaseBytes)
            } ?: "Measuring..."
        ) {
            Text(
                text = "Includes socialsim_database and its SQLite -wal and -shm files when present."
            )

            Text(
                text = "The database is never changed by a storage scan or cache cleanup."
            )
        }

        StorageSection(
            title = "Temporary cache",
            value = overview?.let {
                formatStorageBytes(it.cacheBytes)
            } ?: "Measuring..."
        ) {
            Text(
                text = "Cache contains temporary app files. Clearing it does not remove your characters, messages, database, model files, generated roleplay images, or external backups."
            )

            Button(
                onClick = {
                    showCacheWarning = true
                },
                enabled = !isBusy &&
                    (overview?.cacheBytes ?: 0L) > 0L,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Clear Temporary Cache")
            }
        }

        StorageSection(
            title = "Other app-private files",
            value = overview?.let {
                formatStorageBytes(it.otherPrivateFilesBytes)
            } ?: "Measuring..."
        ) {
            Text(
                text = "Other files stored in SocialSim's private files directory, outside the model and roleplay image folders."
            )
        }

        StorageSection(
            title = "Uninstall-safe backups",
            value = overview?.let {
                if (it.backupFolderFound) {
                    "${formatStorageBytes(it.backupBytes)} • ${it.backupFileCount} file(s)"
                } else {
                    "Folder not scanned"
                }
            } ?: "Waiting for scan"
        ) {
            Text(
                text = "Select your Documents folder. SocialSim will look for Documents/SocialSimBackups and measure the files inside it."
            )

            OutlinedButton(
                onClick = {
                    folderPicker.launch(null)
                },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Choose Documents Folder")
            }

            if (overview?.backupFolderFound == true) {
                Text(
                    text = "SocialSimBackups was found. Its contents were measured without changing any files.",
                    color = MaterialTheme.colorScheme.primary
                )
            } else if (selectedBackupTreeUri != null) {
                Text(
                    text = "The SocialSimBackups folder was not found under the selected folder, or Android could not read it. Check that you selected Documents."
                )
            }

            Text(
                text = "Safety: backups are read-only here. This screen cannot delete, rename, overwrite, or restore backup files."
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isBusy) {
                    CircularProgressIndicator()
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Scan status",
                        style = MaterialTheme.typography.titleSmall
                    )

                    Text(statusMessage)
                }
            }
        }

        Text(
            text = "Storage figures are measurements of files SocialSim can access. Android may report slightly different totals in system storage settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showCacheWarning) {
        AlertDialog(
            onDismissRequest = {
                showCacheWarning = false
            },
            title = {
                Text("Clear temporary cache?")
            },
            text = {
                Text(
                    "This removes temporary files in SocialSim's cache directory only. Your database, GGUF models, generated images, model assignments, and Documents/SocialSimBackups will not be touched."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCacheWarning = false

                        scope.launch {
                            isBusy = true
                            statusMessage = "Clearing temporary cache..."

                            try {
                                val clearedBytes =
                                    repository.clearTemporaryCache()

                                statusMessage =
                                    "Temporary cache cleared: ${
                                        formatStorageBytes(clearedBytes)
                                    }"

                                refreshKey++

                            } catch (exception: Exception) {
                                statusMessage =
                                    "Cache cleanup failed: ${
                                        exception.message ?: "Unknown error"
                                    }"

                            } finally {
                                isBusy = false
                            }
                        }
                    }
                ) {
                    Text("Clear Cache")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCacheWarning = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun StorageSection(
    title: String,
    value: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge
            )

            content()
        }
    }
}

private fun formatStorageBytes(bytes: Long): String {

    if (bytes <= 0L) {
        return "0 B"
    }

    val units = arrayOf(
        "B",
        "KB",
        "MB",
        "GB",
        "TB"
    )

    var value = bytes.toDouble()
    var unitIndex = 0

    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }

    return String.format(
        Locale.US,
        "%.2f %s",
        value,
        units[unitIndex]
    )
}
