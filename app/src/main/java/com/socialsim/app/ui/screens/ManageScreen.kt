package com.socialsim.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.model.ModelFileInfo
import com.socialsim.app.ai.model.ModelFileValidator
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.ai.runtime.LlamaRuntimeState
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.repository.CharacterRepository
import com.socialsim.app.data.repository.CharacterSnapshotRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ManageScreen(
    onOpenCharacterCreator: (String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showMemoryManagement by rememberSaveable {
        mutableStateOf(false)
    }

    var resetDialogCharacter by remember {
        mutableStateOf<CharacterEntity?>(null)
    }

    var resetResultMessage by remember {
        mutableStateOf("")
    }

    var showResetResult by rememberSaveable {
        mutableStateOf(false)
    }

    val assignmentStore = remember(context) {
        ModelAssignmentStore(context)
    }

    val swapper = remember(context) {
        LlamaModelSwapper(
            context = context,
            assignmentStore = assignmentStore
        )
    }

    val localDream = remember {
        LocalDreamBridge()
    }

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val characterRepository = remember(database) {
        CharacterRepository(
            characterDao = database.characterDao(),
            snapshotDao = database.characterSnapshotDao()
        )
    }

    val characterSnapshotRepository = remember(database) {
        CharacterSnapshotRepository(database)
    }

    val characters by characterRepository.allCharacters.collectAsState(
        initial = emptyList()
    )

    val assignments by assignmentStore.assignments.collectAsState(
        initial = emptyMap()
    )

    val runtimeStatus by swapper.status.collectAsState()

    val localDreamStatus by localDream.status.collectAsState()

    var selectedRole by remember {
        mutableStateOf<ModelRole?>(null)
    }

    var validationResults by remember {
        mutableStateOf<Map<ModelRole, ModelFileInfo>>(emptyMap())
    }

    var pickerMessage by remember {
        mutableStateOf<String?>(null)
    }

    val requiredRoles = listOf(
        ModelRole.MAJOR_SOCIAL,
        ModelRole.NPC_SOCIAL,
        ModelRole.ROLEPLAY
    )

    val allRequiredModelsReady =
        requiredRoles.all { role ->
            assignments.containsKey(role) &&
                validationResults[role]?.isValidGguf == true
        }

    val documentPicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->

            val role = selectedRole

            if (uri != null && role != null) {
                scope.launch {
                    pickerMessage = "Checking selected model..."

                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )

                        val info = withContext(Dispatchers.IO) {
                            ModelFileValidator.inspect(
                                context = context,
                                uri = uri
                            )
                        }

                        if (!info.isValidGguf) {
                            pickerMessage =
                                "${info.displayName}: ${info.validationMessage}"

                            validationResults =
                                validationResults + (role to info)

                        } else {
                            assignmentStore.saveAssignment(
                                role = role,
                                fileUri = uri.toString(),
                                displayName = info.displayName,
                                fileSizeBytes = info.sizeBytes
                            )

                            validationResults =
                                validationResults + (role to info)

                            pickerMessage =
                                "${info.displayName} assigned to ${role.displayName}."
                        }

                    } catch (exception: Exception) {
                        pickerMessage =
                            exception.message
                                ?: "Could not access the selected model file."
                    }

                    selectedRole = null
                }
            } else {
                selectedRole = null
            }
        }

    LaunchedEffect(assignments) {
        val updatedResults =
            mutableMapOf<ModelRole, ModelFileInfo>()

        for ((role, assignment) in assignments) {
            if (!role.usesGguf) {
                continue
            }

            try {
                val info = withContext(Dispatchers.IO) {
                    ModelFileValidator.inspect(
                        context = context,
                        uri = Uri.parse(assignment.fileUri)
                    )
                }

                updatedResults[role] = info

            } catch (exception: Exception) {
                // An inaccessible or invalid file cannot unlock autonomy.
            }
        }

        validationResults = updatedResults
    }

    LaunchedEffect(localDream) {
        while (true) {
            localDream.checkHealth()
            delay(10000L)
        }
    }

    DisposableEffect(swapper) {
        onDispose {
            scope.launch {
                swapper.shutdown()
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {

            ScreenHeading(
                title = "Manage",
                subtitle = "SocialSim administration"
            )

            Text(
                text = "Character management",
                style = MaterialTheme.typography.titleLarge
            )

            Text(
                text = "Create a character from scratch or import an existing character card or text file.",
                style = MaterialTheme.typography.bodyMedium
            )

            Button(
                onClick = {
                    onOpenCharacterCreator(null)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create or Import Character")
            }

            if (characters.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No characters have been created yet.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                characters
                    .sortedBy { it.displayName.lowercase() }
                    .forEach { character ->
                        CharacterManagementCard(
                            character = character,
                            onEdit = {
                                onOpenCharacterCreator(character.id)
                            },
                            onReset = {
                                resetDialogCharacter = character
                            }
                        )
                    }
            }

            Text(
                text = "Memory management",
                style = MaterialTheme.typography.titleLarge
            )

            Text(
                text = "Review, edit, pin, and delete memories belonging to your characters. Private diaries are available here through admin controls.",
                style = MaterialTheme.typography.bodyMedium
            )

            OutlinedButton(
                onClick = {
                    showMemoryManagement = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open Memory Management")
            }

            Text(
                text = "AI model manager",
                style = MaterialTheme.typography.titleLarge
            )

            Text(
                text = "Assign and validate the local AI systems used by SocialSim.",
                style = MaterialTheme.typography.bodyMedium
            )

            ModelRole.entries.forEach { role ->
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = role.displayName,
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            text = role.description,
                            style = MaterialTheme.typography.bodySmall
                        )

                        if (role.usesGguf) {
                            val assignment = assignments[role]
                            val validation = validationResults[role]

                            Text(
                                text = when {
                                    assignment == null ->
                                        "No model assigned."

                                    validation == null ->
                                        "Checking assigned model..."

                                    validation.isValidGguf ->
                                        "GGUF file validated."

                                    else ->
                                        validation.validationMessage
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )

                            if (assignment != null) {
                                Text(
                                    text = "File: ${assignment.displayName}",
                                    style = MaterialTheme.typography.bodySmall
                                )

                                Text(
                                    text = "Size: ${
                                        "%.2f".format(
                                            assignment.fileSizeBytes /
                                                (1024.0 * 1024.0 * 1024.0)
                                        )
                                    } GB",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        selectedRole = role
                                        documentPicker.launch(arrayOf("*/*"))
                                    }
                                ) {
                                    Text(
                                        if (assignment == null) {
                                            "Choose GGUF"
                                        } else {
                                            "Replace model"
                                        }
                                    )
                                }

                                if (assignment != null) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                assignmentStore.removeAssignment(role)

                                                validationResults =
                                                    validationResults - role

                                                pickerMessage =
                                                    "${role.displayName} assignment removed."
                                            }
                                        }
                                    ) {
                                        Text("Remove")
                                    }
                                }
                            }

                        } else {
                            Text(
                                text = localDreamStatus.message,
                                color = if (localDreamStatus.isReady) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )

                            Text(
                                text = "Local Dream runs separately from GGUF models.",
                                style = MaterialTheme.typography.bodySmall
                            )

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        localDream.checkHealth()
                                    }
                                }
                            ) {
                                Text("Check Local Dream")
                            }
                        }
                    }
                }
            }

            if (pickerMessage != null) {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = pickerMessage ?: "",
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Text(
                text = "Runtime status",
                style = MaterialTheme.typography.titleLarge
            )

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = runtimeStatus.state.name,
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        text = runtimeStatus.message,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    runtimeStatus.activeModelName?.let { name ->
                        Text(
                            text = "Active model: $name",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (
                        runtimeStatus.state == LlamaRuntimeState.LOADING_MODEL ||
                        runtimeStatus.state == LlamaRuntimeState.GENERATING ||
                        runtimeStatus.state == LlamaRuntimeState.UNLOADING ||
                        runtimeStatus.state == LlamaRuntimeState.LIBRARY_LOADING
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            Text(
                text = "Autonomy safety gate",
                style = MaterialTheme.typography.titleLarge
            )

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (allRequiredModelsReady) {
                        Text(
                            text = "Required models passed file validation.",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            text = "The model-assignment safety gate is clear. Autonomy controls will be implemented in a later phase.",
                            style = MaterialTheme.typography.bodyMedium
                        )

                    } else {
                        Text(
                            text = "Waiting for assigned models",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            text = "Major Character Social AI, NPC Social AI, and Roleplay AI must each have an accessible, validated GGUF file before the safety gate can clear.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    requiredRoles.forEach { role ->
                        val ready =
                            assignments.containsKey(role) &&
                                validationResults[role]?.isValidGguf == true

                        Text(
                            text = "${if (ready) "✓" else "○"} ${role.displayName}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            EmptySectionCard(
                title = "Activity monitor",
                description = "Review character activity and system events."
            )

            EmptySectionCard(
                title = "System settings",
                description = "Storage, privacy, backups, and application settings."
            )
        }

        if (showMemoryManagement) {
            Dialog(
                onDismissRequest = {
                    showMemoryManagement = false
                },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MemoryManagementScreen(
                        onBack = {
                            showMemoryManagement = false
                        }
                    )
                }
            }
        }

        resetDialogCharacter?.let { character ->
            AlertDialog(
                onDismissRequest = {
                    resetDialogCharacter = null
                },
                title = {
                    Text("Reset ${character.displayName}?")
                },
                text = {
                    Text(
                        "This will restore the original saved profile and remove all memories and relationship changes created after the character was first saved. This action cannot be undone."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            scope.launch {
                                try {
                                    characterSnapshotRepository
                                        .resetCharacterToOriginalSnapshot(
                                            character.id
                                        )

                                    resetResultMessage =
                                        "${character.displayName} was restored to the original creation snapshot."
                                } catch (exception: Exception) {
                                    resetResultMessage =
                                        exception.message
                                            ?: "The character could not be reset."
                                }

                                resetDialogCharacter = null
                                showResetResult = true
                            }
                        }
                    ) {
                        Text("Reset Character")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            resetDialogCharacter = null
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showResetResult) {
            AlertDialog(
                onDismissRequest = {
                    showResetResult = false
                },
                title = {
                    Text("Character reset")
                },
                text = {
                    Text(resetResultMessage)
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showResetResult = false
                        }
                    ) {
                        Text("OK")
                    }
                }
            )
        }
    }
}

@Composable
private fun CharacterManagementCard(
    character: CharacterEntity,
    onEdit: () -> Unit,
    onReset: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = character.displayName,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "@${character.username}",
                style = MaterialTheme.typography.bodyMedium
            )

            Text(
                text = if (character.isMajorCharacter) {
                    "Major Character"
                } else {
                    "NPC"
                },
                style = MaterialTheme.typography.bodySmall
            )

            Text(
                text = if (character.isPaused) {
                    "Paused"
                } else if (character.isActive) {
                    "Active"
                } else {
                    "Inactive"
                },
                style = MaterialTheme.typography.bodySmall
            )

            OutlinedButton(
                onClick = onEdit,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Edit Character")
            }

            OutlinedButton(
                onClick = onReset,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Reset to Original Snapshot")
            }
        }
    }
}
