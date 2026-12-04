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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.RelationshipEntity
import com.socialsim.app.data.repository.RelationshipRepository
import kotlinx.coroutines.launch

@Composable
fun RelationshipManagementScreen(
    repository: RelationshipRepository,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()

    val characters by repository.observeCharacters().collectAsState(
        initial = emptyList()
    )

    var fromCharacterId by remember {
        mutableStateOf("")
    }

    var toCharacterId by remember {
        mutableStateOf("")
    }

    var fromMenuExpanded by remember {
        mutableStateOf(false)
    }

    var toMenuExpanded by remember {
        mutableStateOf(false)
    }

    var friendshipScore by remember { mutableStateOf(0f) }
    var romanceScore by remember { mutableStateOf(0f) }
    var rivalryScore by remember { mutableStateOf(0f) }
    var conflictScore by remember { mutableStateOf(0f) }

    var customLabel by remember { mutableStateOf("") }
    var isOfficiallyDating by remember { mutableStateOf(false) }
    var isMarried by remember { mutableStateOf(false) }
    var isAutomatic by remember { mutableStateOf(true) }
    var isFrozen by remember { mutableStateOf(false) }

    var relationshipLabel by remember {
        mutableStateOf("STRANGERS")
    }

    var statusMessage by remember {
        mutableStateOf("")
    }

    val fromCharacter = characters.firstOrNull {
        it.id == fromCharacterId
    }

    val toCharacter = characters.firstOrNull {
        it.id == toCharacterId
    }

    LaunchedEffect(characters) {
        if (fromCharacterId.isBlank()) {
            fromCharacterId = characters.firstOrNull()?.id.orEmpty()
        }

        if (toCharacterId.isBlank()) {
            toCharacterId = characters.firstOrNull {
                it.id != fromCharacterId
            }?.id.orEmpty()
        }
    }

    LaunchedEffect(fromCharacterId, toCharacterId) {
        if (
            fromCharacterId.isBlank() ||
            toCharacterId.isBlank() ||
            fromCharacterId == toCharacterId
        ) {
            return@LaunchedEffect
        }

        val saved = repository.getRelationship(
            fromCharacterId,
            toCharacterId
        )

        val relationship = saved ?: RelationshipEntity(
            fromCharacterId = fromCharacterId,
            toCharacterId = toCharacterId
        )

        friendshipScore = relationship.friendshipScore.toFloat()
        romanceScore = relationship.romanceScore.toFloat()
        rivalryScore = relationship.rivalryScore.toFloat()
        conflictScore = relationship.conflictScore.toFloat()
        customLabel = relationship.customLabel
        isOfficiallyDating = relationship.isOfficiallyDating
        isMarried = relationship.isMarried
        isAutomatic = relationship.isAutomatic
        isFrozen = relationship.isFrozen
        relationshipLabel = relationship.relationshipLabel
        statusMessage = ""
    }

    fun refreshRelationship() {
        scope.launch {
            val saved = repository.getRelationship(
                fromCharacterId,
                toCharacterId
            )

            if (saved != null) {
                friendshipScore = saved.friendshipScore.toFloat()
                romanceScore = saved.romanceScore.toFloat()
                rivalryScore = saved.rivalryScore.toFloat()
                conflictScore = saved.conflictScore.toFloat()
                customLabel = saved.customLabel
                isOfficiallyDating = saved.isOfficiallyDating
                isMarried = saved.isMarried
                isAutomatic = saved.isAutomatic
                isFrozen = saved.isFrozen
                relationshipLabel = saved.relationshipLabel
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Relationship Engine",
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedButton(onClick = onBack) {
                Text("Back")
            }
        }

        Text(
            text = "Each direction is independent. This screen edits how the first character feels about the second.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("First character")

                OutlinedButton(
                    onClick = { fromMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(fromCharacter?.displayName ?: "Select character")
                }

                DropdownMenu(
                    expanded = fromMenuExpanded,
                    onDismissRequest = { fromMenuExpanded = false }
                ) {
                    characters.forEach { character ->
                        DropdownMenuItem(
                            text = { Text(character.displayName) },
                            onClick = {
                                fromCharacterId = character.id
                                fromMenuExpanded = false
                            }
                        )
                    }
                }

                Text("Second character")

                OutlinedButton(
                    onClick = { toMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(toCharacter?.displayName ?: "Select character")
                }

                DropdownMenu(
                    expanded = toMenuExpanded,
                    onDismissRequest = { toMenuExpanded = false }
                ) {
                    characters
                        .filter { it.id != fromCharacterId }
                        .forEach { character ->
                            DropdownMenuItem(
                                text = { Text(character.displayName) },
                                onClick = {
                                    toCharacterId = character.id
                                    toMenuExpanded = false
                                }
                            )
                        }
                }
            }
        }

        if (
            fromCharacterId.isNotBlank() &&
            toCharacterId.isNotBlank() &&
            fromCharacterId != toCharacterId
        ) {
            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Current relationship: $relationshipLabel",
                        style = MaterialTheme.typography.titleMedium
                    )

                    ScoreControl(
                        title = "Friendship",
                        value = friendshipScore,
                        onValueChange = { friendshipScore = it }
                    )

                    ScoreControl(
                        title = "Romance",
                        value = romanceScore,
                        onValueChange = { romanceScore = it }
                    )

                    ScoreControl(
                        title = "Rivalry",
                        value = rivalryScore,
                        onValueChange = { rivalryScore = it }
                    )

                    ScoreControl(
                        title = "Conflict",
                        value = conflictScore,
                        onValueChange = { conflictScore = it }
                    )

                    OutlinedTextField(
                        value = customLabel,
                        onValueChange = { customLabel = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Custom label (optional)") },
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Checkbox(
                            checked = isOfficiallyDating,
                            onCheckedChange = {
                                isOfficiallyDating = it
                                if (!it) isMarried = false
                            }
                        )

                        Column {
                            Text("Officially dating")
                            Text(
                                "Requires romance score of at least 75.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = isMarried,
                            onCheckedChange = {
                                isMarried = it
                                if (it) isOfficiallyDating = true
                            }
                        )

                        Text(
                            text = "Married",
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = isAutomatic,
                            onCheckedChange = { isAutomatic = it }
                        )

                        Text(
                            text = "Automatic scoring",
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = isFrozen,
                            onCheckedChange = { isFrozen = it }
                        )

                        Column {
                            Text(
                                text = "Freeze automatic changes",
                                modifier = Modifier.padding(top = 12.dp)
                            )
                            Text(
                                "Manual edits remain available while frozen.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    val saved =
                                        repository.saveManualRelationship(
                                            fromCharacterId = fromCharacterId,
                                            toCharacterId = toCharacterId,
                                            friendshipScore = friendshipScore.toDouble(),
                                            romanceScore = romanceScore.toDouble(),
                                            rivalryScore = rivalryScore.toDouble(),
                                            conflictScore = conflictScore.toDouble(),
                                            customLabel = customLabel,
                                            isOfficiallyDating = isOfficiallyDating,
                                            isMarried = isMarried
                                        )

                                    repository.setAutomaticMode(
                                        fromCharacterId,
                                        toCharacterId,
                                        isAutomatic
                                    )

                                    repository.setFrozen(
                                        fromCharacterId,
                                        toCharacterId,
                                        isFrozen
                                    )

                                    relationshipLabel = saved.relationshipLabel
                                    statusMessage = "Relationship saved."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Could not save this relationship."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save relationship")
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Automatic interaction tests",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        "These buttons demonstrate how future social and roleplay events can update relationship scores."
                    )

                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    repository.applyAutomaticInteraction(
                                        fromCharacterId = fromCharacterId,
                                        toCharacterId = toCharacterId,
                                        friendshipDelta = 5.0,
                                        memoryNote = "Shared a friendly interaction with ${toCharacter?.displayName ?: "another character"}."
                                    )
                                    refreshRelationship()
                                    statusMessage = "Friendly interaction applied."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Could not apply interaction."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Friendly interaction (+5 friendship)")
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                try {
                                    repository.applyAutomaticInteraction(
                                        fromCharacterId = fromCharacterId,
                                        toCharacterId = toCharacterId,
                                        friendshipDelta = 2.0,
                                        romanceDelta = 5.0,
                                        memoryNote = "Shared a romantic moment with ${toCharacter?.displayName ?: "another character"}."
                                    )
                                    refreshRelationship()
                                    statusMessage = "Romantic interaction applied."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Could not apply interaction."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Romantic interaction (+5 romance)")
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                try {
                                    repository.applyAutomaticInteraction(
                                        fromCharacterId = fromCharacterId,
                                        toCharacterId = toCharacterId,
                                        friendshipDelta = -2.0,
                                        conflictDelta = 5.0,
                                        memoryNote = "Had a disagreement with ${toCharacter?.displayName ?: "another character"}."
                                    )
                                    refreshRelationship()
                                    statusMessage = "Conflict interaction applied."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Could not apply interaction."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Conflict interaction (+5 conflict)")
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                try {
                                    repository.applyAutomaticInteraction(
                                        fromCharacterId = fromCharacterId,
                                        toCharacterId = toCharacterId,
                                        rivalryDelta = 5.0,
                                        memoryNote = "A competitive moment developed with ${toCharacter?.displayName ?: "another character"}."
                                    )
                                    refreshRelationship()
                                    statusMessage = "Rivalry interaction applied."
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
                                        ?: "Could not apply interaction."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Rivalry interaction (+5 rivalry)")
                    }
                }
            }
        } else {
            Text("Select two different characters to manage their relationship.")
        }

        if (statusMessage.isNotBlank()) {
            Text(
                text = statusMessage,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun ScoreControl(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column {
        Text("$title: ${value.toInt()}")
        Slider(
            value = value.coerceIn(0f, 100f),
            onValueChange = onValueChange,
            valueRange = 0f..100f
        )
    }
}
