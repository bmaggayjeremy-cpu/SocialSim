package com.socialsim.app.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.memory.MemoryType
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.MemoryEntity
import com.socialsim.app.data.repository.MemoryRepository
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@Composable
fun MemoryManagementScreen(
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val memoryManager = remember(database) {
        CharacterMemoryManager(
            MemoryRepository(
                memoryDao = database.memoryDao(),
                characterDao = database.characterDao()
            )
        )
    }

    val characters by database.characterDao()
        .getAll()
        .collectAsState(initial = emptyList())

    var selectedCharacterId by remember {
        mutableStateOf("")
    }

    var characterMenuExpanded by remember {
        mutableStateOf(false)
    }

    var selectedLayer by remember {
        mutableStateOf<MemoryType?>(null)
    }

    LaunchedEffect(characters) {
        if (
            selectedCharacterId.isBlank() &&
            characters.isNotEmpty()
        ) {
            selectedCharacterId = characters.first().id
        }
    }

    val memoryFlow = remember(selectedCharacterId) {
        if (selectedCharacterId.isBlank()) {
            emptyFlow<List<MemoryEntity>>()
        } else {
            memoryManager.observeMemories(selectedCharacterId)
        }
    }

    val memories by memoryFlow.collectAsState(
        initial = emptyList()
    )

    var showEditor by remember {
        mutableStateOf(false)
    }

    var editingMemory by remember {
        mutableStateOf<MemoryEntity?>(null)
    }

    var draftContent by remember {
        mutableStateOf("")
    }

    var draftType by remember {
        mutableStateOf(MemoryType.PERMANENT)
    }

    var draftImportance by remember {
        mutableStateOf(50f)
    }

    var typeMenuExpanded by remember {
        mutableStateOf(false)
    }

    var pendingDelete by remember {
        mutableStateOf<MemoryEntity?>(null)
    }

    var message by remember {
        mutableStateOf<String?>(null)
    }

    fun openNewMemory() {
        editingMemory = null
        draftContent = ""
        draftType = selectedLayer ?: MemoryType.PERMANENT
        draftImportance = 50f
        showEditor = true
    }

    fun openEditMemory(memory: MemoryEntity) {
        editingMemory = memory
        draftContent = memory.content
        draftType = MemoryType.fromStorageKey(memory.memoryType)
            ?: MemoryType.PERMANENT
        draftImportance = memory.importance.toFloat()
        showEditor = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Memory Management",
            subtitle = "Review and manage character memories"
        )

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Back to Manage")
        }

        if (characters.isEmpty()) {
            EmptySectionCard(
                title = "No characters available",
                description = "Create a character before managing memories."
            )
        } else {
            Text(
                text = "Select character",
                style = MaterialTheme.typography.titleMedium
            )

            val selectedCharacter = characters.firstOrNull {
                it.id == selectedCharacterId
            }

            Column {
                OutlinedButton(
                    onClick = {
                        characterMenuExpanded = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        selectedCharacter?.displayName
                            ?: "Choose a character"
                    )
                }

                DropdownMenu(
                    expanded = characterMenuExpanded,
                    onDismissRequest = {
                        characterMenuExpanded = false
                    }
                ) {
                    characters.forEach { character ->
                        DropdownMenuItem(
                            text = {
                                Text(character.displayName)
                            },
                            onClick = {
                                selectedCharacterId = character.id
                                selectedLayer = null
                                characterMenuExpanded = false
                                message = null
                            }
                        )
                    }
                }
            }

            Text(
                text = "Memory layers",
                style = MaterialTheme.typography.titleMedium
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedLayer == null,
                    onClick = {
                        selectedLayer = null
                    },
                    label = {
                        Text("All")
                    }
                )

                MemoryType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedLayer == type,
                        onClick = {
                            selectedLayer =
                                if (selectedLayer == type) null else type
                        },
                        label = {
                            Text(type.displayName)
                        }
                    )
                }
            }

            Text(
                text = if (selectedLayer == null) {
                    "Showing all memory layers"
                } else {
                    "Showing ${selectedLayer?.displayName}"
                },
                style = MaterialTheme.typography.bodySmall
            )

            Button(
                onClick = ::openNewMemory,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Add Memory")
            }

            val visibleMemories = memories
                .filter { memory ->
                    selectedLayer == null ||
                        MemoryType.fromStorageKey(memory.memoryType) ==
                        selectedLayer
                }
                .sortedWith(
                    compareByDescending<MemoryEntity> {
                        it.importance
                    }.thenByDescending {
                        it.updatedAt
                    }
                )

            if (visibleMemories.isEmpty()) {
                EmptySectionCard(
                    title = "No memories in this view",
                    description = "Add a memory or select another layer."
                )
            } else {
                visibleMemories.forEach { memory ->
                    MemoryManagementCard(
                        memory = memory,
                        onEdit = {
                            openEditMemory(memory)
                        },
                        onTogglePin = {
                            scope.launch {
                                try {
                                    memoryManager.pinMemory(
                                        memoryId = memory.id,
                                        pinned = !memory.isPinned
                                    )
                                    message = if (memory.isPinned) {
                                        "Memory unpinned."
                                    } else {
                                        "Memory pinned."
                                    }
                                } catch (exception: Exception) {
                                    message = exception.message
                                        ?: "Could not update pin status."
                                }
                            }
                        },
                        onDelete = {
                            pendingDelete = memory
                        }
                    )
                }
            }
        }

        message?.let { currentMessage ->
            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = currentMessage,
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }

    if (showEditor) {
        AlertDialog(
            onDismissRequest = {
                showEditor = false
            },
            title = {
                Text(
                    if (editingMemory == null) {
                        "Add Memory"
                    } else {
                        "Edit Memory"
                    }
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = draftContent,
                        onValueChange = {
                            draftContent = it
                        },
                        label = {
                            Text("Memory content")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4
                    )

                    Text(
                        text = "Memory layer",
                        style = MaterialTheme.typography.labelLarge
                    )

                    Column {
                        OutlinedButton(
                            onClick = {
                                typeMenuExpanded = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(draftType.displayName)
                        }

                        DropdownMenu(
                            expanded = typeMenuExpanded,
                            onDismissRequest = {
                                typeMenuExpanded = false
                            }
                        ) {
                            MemoryType.entries.forEach { type ->
                                DropdownMenuItem(
                                    text = {
                                        Text(type.displayName)
                                    },
                                    onClick = {
                                        draftType = type
                                        typeMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Text(
                        text = "Importance: ${draftImportance.toInt()}/100",
                        style = MaterialTheme.typography.labelLarge
                    )

                    Slider(
                        value = draftImportance,
                        onValueChange = {
                            draftImportance = it
                        },
                        valueRange = 0f..100f
                    )

                    Text(
                        text = if (
                            draftType == MemoryType.PRIVATE_DIARY
                        ) {
                            "Private diary entries are managed here but excluded from normal AI memory context."
                        } else {
                            draftType.description
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = draftContent.isNotBlank(),
                    onClick = {
                        val currentCharacterId = selectedCharacterId
                        val existingMemory = editingMemory

                        scope.launch {
                            try {
                                if (existingMemory == null) {
                                    memoryManager.remember(
                                        characterId = currentCharacterId,
                                        type = draftType,
                                        content = draftContent.trim(),
                                        importance = draftImportance.toInt()
                                    )
                                    message = "Memory added."
                                } else {
                                    memoryManager.updateMemory(
                                        existingMemory.copy(
                                            memoryType = draftType.storageKey,
                                            content = draftContent.trim(),
                                            importance = draftImportance.toInt(),
                                            isPinned = existingMemory.isPinned ||
                                                draftType == MemoryType.USER_PINNED
                                        )
                                    )
                                    message = "Memory updated."
                                }

                                showEditor = false
                            } catch (exception: Exception) {
                                message = exception.message
                                    ?: "Could not save this memory."
                            }
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showEditor = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingDelete?.let { memory ->
        AlertDialog(
            onDismissRequest = {
                pendingDelete = null
            },
            title = {
                Text("Delete memory?")
            },
            text = {
                Text(
                    "This permanently deletes this memory from ${MemoryType.fromStorageKey(memory.memoryType)?.displayName ?: "the selected layer"}. This action cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                memoryManager.forgetMemory(memory.id)
                                message = "Memory deleted."
                            } catch (exception: Exception) {
                                message = exception.message
                                    ?: "Could not delete this memory."
                            }

                            pendingDelete = null
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MemoryManagementCard(
    memory: MemoryEntity,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit
) {
    val type = MemoryType.fromStorageKey(memory.memoryType)

    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = type?.displayName ?: memory.memoryType,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = memory.content,
                style = MaterialTheme.typography.bodyMedium
            )

            Text(
                text = "Importance: ${memory.importance}/100",
                style = MaterialTheme.typography.bodySmall
            )

            if (memory.isPinned) {
                Text(
                    text = "Pinned",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            memory.relatedCharacterId?.let { relatedId ->
                Text(
                    text = "Related character ID: $relatedId",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Edit")
                }

                OutlinedButton(
                    onClick = onTogglePin,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (memory.isPinned) "Unpin" else "Pin"
                    )
                }
            }

            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Delete Memory")
            }
        }
    }
}
