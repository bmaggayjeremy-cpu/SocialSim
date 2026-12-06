package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.AutonomySettingsStore
import com.socialsim.app.data.repository.CharacterPresenceSnapshot
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.CharacterRepository
import com.socialsim.app.data.repository.CharacterSnapshotRepository
import com.socialsim.app.data.repository.CharacterSleepSchedule
import com.socialsim.app.ui.components.AdminCharacterRow
import kotlinx.coroutines.launch

@Composable
fun MajorCharactersAdminScreen(
    onBack: () -> Unit,
    onCharacterSelected: (String) -> Unit
) {
    CharacterAdminListScreen(
        title = "Major Characters",
        subtitle = "Manage your main AI characters",
        showMajorCharacters = true,
        onBack = onBack,
        onCharacterSelected = onCharacterSelected
    )
}

@Composable
fun NpcAdminScreen(
    onBack: () -> Unit,
    onCharacterSelected: (String) -> Unit
) {
    CharacterAdminListScreen(
        title = "NPCs",
        subtitle = "Manage supporting characters",
        showMajorCharacters = false,
        onBack = onBack,
        onCharacterSelected = onCharacterSelected
    )
}

@Composable
private fun CharacterAdminListScreen(
    title: String,
    subtitle: String,
    showMajorCharacters: Boolean,
    onBack: () -> Unit,
    onCharacterSelected: (String) -> Unit
) {
    val context = LocalContext.current
    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val characters by database.characterDao()
        .getAll()
        .collectAsState(initial = emptyList())

    val presenceStore = remember(context) {
        CharacterPresenceStore(context)
    }

    val visibleCharacters = characters
        .filter { it.isActive && it.isMajorCharacter == showMajorCharacters }
        .sortedBy { it.displayName.lowercase() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall
        )

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Back to Manage")
        }

        if (visibleCharacters.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "No characters yet",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (showMajorCharacters) {
                            "Create a major character to see them here."
                        } else {
                            "NPCs will appear here after you create them."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            visibleCharacters.forEach { character ->
                AdminCharacterRow(
                    character = character,
                    presenceStore = presenceStore,
                    onClick = {
                        onCharacterSelected(character.id)
                    }
                )
            }
        }
    }
}

@Composable
fun CharacterAdminDetailScreen(
    characterId: String,
    onBack: () -> Unit,
    onEditProfile: (String) -> Unit,
    onOpenMemoryManagement: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val characterRepository = remember(database) {
        CharacterRepository(
            characterDao = database.characterDao(),
            snapshotDao = database.characterSnapshotDao()
        )
    }

    val snapshotRepository = remember(database) {
        CharacterSnapshotRepository(database)
    }

    val presenceStore = remember(context) {
        CharacterPresenceStore(context)
    }

    val autonomyStore = remember(context) {
        AutonomySettingsStore(context)
    }

    val characters by characterRepository.allCharacters
        .collectAsState(initial = emptyList())

    val character = characters.firstOrNull {
        it.id == characterId
    }

    val presenceFlow = remember(characterId, presenceStore) {
        presenceStore.observeSnapshot(characterId)
    }

    val presenceSnapshot by presenceFlow.collectAsState(
        initial = CharacterPresenceSnapshot(
            characterId = characterId,
            presence = CharacterPresence.ACTIVE,
            sleepSchedule = CharacterSleepSchedule(),
            awayUntil = null,
            wakeTransitionUntil = null,
            wakeOverrideUntil = null,
            lastEvaluatedAt = 0L
        )
    )

    val autonomyFlow = remember(characterId, autonomyStore) {
        autonomyStore.characterAutonomyEnabled(characterId)
    }

    val characterAutonomyEnabled by autonomyFlow.collectAsState(
        initial = true
    )

    var sleepStart by remember(characterId) {
        mutableStateOf("23:00")
    }

    var sleepEnd by remember(characterId) {
        mutableStateOf("07:00")
    }

    var sleepEnabled by remember(characterId) {
        mutableStateOf(false)
    }

    var showResetConfirmation by remember {
        mutableStateOf(false)
    }

    var message by remember {
        mutableStateOf<String?>(null)
    }

    var busy by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(presenceSnapshot.sleepSchedule) {
        sleepEnabled = presenceSnapshot.sleepSchedule.enabled
        sleepStart = presenceSnapshot.sleepSchedule.startTime
        sleepEnd = presenceSnapshot.sleepSchedule.endTime
    }

    fun performAction(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = null
            try {
                action()
                message = "Settings updated."
            } catch (exception: Exception) {
                message = exception.message
                    ?: "SocialSim could not complete that action."
            } finally {
                busy = false
            }
        }
    }

    if (character == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Character not found",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "This character may have been deleted or is no longer available."
            )
            OutlinedButton(onClick = onBack) {
                Text("Back")
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = character.displayName,
            style = MaterialTheme.typography.headlineSmall
        )

        Text(
            text = "@${character.username}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Back to Character List")
        }

        AdminSectionCard(
            title = "Profile & Appearance",
            description = "Edit this character's profile, personality, traits, and profile picture."
        ) {
            Button(
                onClick = {
                    onEditProfile(character.id)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Edit Character Profile")
            }
        }

        AdminSectionCard(
            title = "Autonomy",
            description = "Control whether this character may participate in autonomous activity."
        ) {
            SettingSwitchRow(
                title = "Individual autonomy",
                subtitle = if (characterAutonomyEnabled) {
                    "This character is allowed to act when global autonomy is enabled."
                } else {
                    "Autonomous activity is disabled for this character."
                },
                checked = characterAutonomyEnabled,
                enabled = !busy,
                onCheckedChange = { enabled ->
                    performAction {
                        autonomyStore.setCharacterAutonomyEnabled(
                            characterId = character.id,
                            enabled = enabled
                        )
                    }
                }
            )

            SettingSwitchRow(
                title = "Character paused",
                subtitle = if (character.isPaused) {
                    "This character is currently paused."
                } else {
                    "This character is not manually paused."
                },
                checked = character.isPaused,
                enabled = !busy,
                onCheckedChange = { paused ->
                    performAction {
                        characterRepository.setCharacterPaused(
                            characterId = character.id,
                            paused = paused
                        )
                    }
                }
            )
        }

        AdminSectionCard(
            title = "Presence & Sleep Schedule",
            description = "Current presence: ${presenceSnapshot.presence.displayName}"
        ) {
            Text(
                text = when (presenceSnapshot.presence) {
                    CharacterPresence.ACTIVE -> "The character is awake and available."
                    CharacterPresence.AWAY -> "The character is temporarily away."
                    CharacterPresence.OFFLINE -> "The character is currently sleeping."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SettingSwitchRow(
                title = "Use sleep schedule",
                subtitle = "Automatically mark this character Offline during these hours.",
                checked = sleepEnabled,
                enabled = !busy,
                onCheckedChange = {
                    sleepEnabled = it
                }
            )

            OutlinedTextField(
                value = sleepStart,
                onValueChange = { sleepStart = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Sleep start (24-hour HH:mm)") },
                singleLine = true,
                enabled = !busy
            )

            OutlinedTextField(
                value = sleepEnd,
                onValueChange = { sleepEnd = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Wake time (24-hour HH:mm)") },
                singleLine = true,
                enabled = !busy
            )

            Button(
                onClick = {
                    performAction {
                        presenceStore.setSleepSchedule(
                            characterId = character.id,
                            enabled = sleepEnabled,
                            startTime = sleepStart.trim(),
                            endTime = sleepEnd.trim()
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            ) {
                Text("Save Sleep Schedule")
            }

            OutlinedButton(
                onClick = {
                    performAction {
                        presenceStore.clearAway(character.id)
                        presenceStore.wakeUp(character.id)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            ) {
                Text("Wake Character")
            }

            OutlinedButton(
                onClick = {
                    performAction {
                        presenceStore.setAwayUntil(
                            characterId = character.id,
                            untilEpochMillis = System.currentTimeMillis() +
                                60L * 60L * 1000L
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            ) {
                Text("Set Away for One Hour")
            }
        }

        AdminSectionCard(
            title = "Memory Management",
            description = "Review, edit, pin, and manage this character's memories."
        ) {
            Button(
                onClick = onOpenMemoryManagement,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open Memory Management")
            }
        }

        AdminSectionCard(
            title = "Character Reset",
            description = "Restore this character to the original creation snapshot, including its saved profile, memories, and relationships."
        ) {
            OutlinedButton(
                onClick = {
                    showResetConfirmation = true
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            ) {
                Text("Reset to Original Snapshot")
            }
        }

        if (busy) {
            Text(
                text = "Saving…",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        message?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = {
                showResetConfirmation = false
            },
            title = {
                Text("Reset this character?")
            },
            text = {
                Text(
                    "This restores the original creation snapshot. " +
                        "Current profile changes, memories, and relationships " +
                        "for this character will be replaced by the saved original state."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirmation = false
                        performAction {
                            snapshotRepository.resetCharacterToOriginalSnapshot(
                                characterId
                            )
                        }
                    }
                ) {
                    Text("Reset Character")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showResetConfirmation = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AdminSectionCard(
    title: String,
    description: String,
    content: @Composable () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}
