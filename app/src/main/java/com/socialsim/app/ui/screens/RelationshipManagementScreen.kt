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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.RelationshipMetrics
import com.socialsim.app.data.repository.RelationshipMetricsStore
import com.socialsim.app.data.repository.RelationshipRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class RelationshipParticipant(
    val id: String,
    val displayName: String,
    val handle: String,
    val kind: String
) {
    val searchText: String
        get() = "$displayName $handle $kind".lowercase()
}

@Composable
fun RelationshipManagementScreen(
    repository: RelationshipRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val metricsStore = remember(context) { RelationshipMetricsStore(context) }
    val scope = rememberCoroutineScope()

    val characters by repository.observeCharacters().collectAsState(initial = emptyList())
    val accounts by database.accountDao().getAll().collectAsState(initial = emptyList())

    val participants = remember(characters, accounts) {
        buildList {
            accounts
                .filter { it.isActive && !it.accountType.equals("AI", ignoreCase = true) }
                .forEach { account ->
                    add(
                        RelationshipParticipant(
                            id = "account:${account.id}",
                            displayName = account.displayName.ifBlank { account.username },
                            handle = "@${account.username}",
                            kind = if (account.isMain) "MAIN" else "ALT"
                        )
                    )
                }

            characters
                .filter { it.isActive }
                .forEach { character ->
                    add(
                        RelationshipParticipant(
                            id = "character:${character.id}",
                            displayName = character.displayName,
                            handle = "@${character.username}",
                            kind = if (character.isMajorCharacter) "MAJOR CHARACTER" else "NPC"
                        )
                    )
                }
        }.sortedWith(
            compareBy<RelationshipParticipant> { it.kind }
                .thenBy { it.displayName.lowercase() }
        )
    }

    var fromId by remember { mutableStateOf("") }
    var toId by remember { mutableStateOf("") }
    var fromSearch by remember { mutableStateOf("") }
    var toSearch by remember { mutableStateOf("") }
    var fromMenuExpanded by remember { mutableStateOf(false) }
    var toMenuExpanded by remember { mutableStateOf(false) }
    var metrics by remember { mutableStateOf(RelationshipMetrics()) }
    var status by remember { mutableStateOf("") }

    val fromParticipant = participants.firstOrNull { it.id == fromId }
    val toParticipant = participants.firstOrNull { it.id == toId }

    LaunchedEffect(participants) {
        if (fromId.isBlank()) fromId = participants.firstOrNull()?.id.orEmpty()
        if (toId.isBlank()) {
            toId = participants.firstOrNull { it.id != fromId }?.id.orEmpty()
        }
    }

    LaunchedEffect(fromId, toId, toParticipant) {
        if (fromId.isBlank() || toId.isBlank() || fromId == toId) return@LaunchedEffect
        val loaded = metricsStore.observe(fromId, toId).first()
        metrics = loaded.copy(
            obsessionTargetId = loaded.obsessionTargetId.ifBlank { toId },
            obsessionTargetHandle = loaded.obsessionTargetHandle.ifBlank {
                toParticipant?.handle.orEmpty()
            }
        )
        status = ""
    }

    fun updateMetrics(transform: (RelationshipMetrics) -> RelationshipMetrics) {
        metrics = transform(metrics).normalized()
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
            Text("Relationship Engine", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        Text(
            "Choose who has feelings toward whom. Relationships are directional: A → B does not automatically change B → A.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("First person (the one whose feelings are being edited)")
                ParticipantPicker(
                    selected = fromParticipant,
                    participants = participants,
                    search = fromSearch,
                    onSearchChange = { fromSearch = it },
                    expanded = fromMenuExpanded,
                    onExpandedChange = { fromMenuExpanded = it },
                    excludedId = toId,
                    onSelect = {
                        fromId = it.id
                        fromSearch = ""
                        fromMenuExpanded = false
                    }
                )

                Text("Second person (the target of those feelings)")
                ParticipantPicker(
                    selected = toParticipant,
                    participants = participants,
                    search = toSearch,
                    onSearchChange = { toSearch = it },
                    expanded = toMenuExpanded,
                    onExpandedChange = { toMenuExpanded = it },
                    excludedId = fromId,
                    onSelect = {
                        toId = it.id
                        toSearch = ""
                        toMenuExpanded = false
                    }
                )
            }
        }

        if (fromId.isNotBlank() && toId.isNotBlank() && fromId != toId) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "${fromParticipant?.displayName ?: "First person"} → ${toParticipant?.displayName ?: "Second person"}",
                        style = MaterialTheme.typography.titleMedium
                    )

                    RelationshipMetricSlider(
                        "Affinity / Like",
                        metrics.affinity.toFloat(),
                        -100f..120f,
                        "-100 = dislike strongly · +120 = extreme affection"
                    ) { value -> updateMetrics { it.copy(affinity = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Trust",
                        metrics.trust.toFloat(),
                        0f..100f,
                        "How much they trust the other person"
                    ) { value -> updateMetrics { it.copy(trust = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Respect / Judgement",
                        metrics.respect.toFloat(),
                        -100f..100f,
                        "Negative values represent contempt or poor judgement"
                    ) { value -> updateMetrics { it.copy(respect = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Bond Strength",
                        metrics.bondStrength.toFloat(),
                        0f..100f,
                        "How strong the connection feels"
                    ) { value -> updateMetrics { it.copy(bondStrength = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Intimacy",
                        metrics.intimacy.toFloat(),
                        0f..100f,
                        "Emotional closeness"
                    ) { value -> updateMetrics { it.copy(intimacy = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Passion / Chemistry",
                        metrics.passion.toFloat(),
                        0f..100f,
                        "Romantic or physical chemistry"
                    ) { value -> updateMetrics { it.copy(passion = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Rivalry / Tension",
                        metrics.rivalry.toFloat(),
                        0f..100f,
                        "Competition, jealousy, or tension"
                    ) { value -> updateMetrics { it.copy(rivalry = value.toInt()) } }

                    RelationshipMetricSlider(
                        "Resentment",
                        metrics.resentment.toFloat(),
                        0f..100f,
                        "Lingering anger or hurt"
                    ) { value -> updateMetrics { it.copy(resentment = value.toInt()) } }

                    if (metrics.obsessionUnlocked) {
                        Text("Obsession", style = MaterialTheme.typography.titleSmall)
                        RelationshipMetricSlider(
                            "Obsession",
                            metrics.obsession.toFloat(),
                            0f..100f,
                            "Intensity of fixation on the selected target"
                        ) { value -> updateMetrics { it.copy(obsession = value.toInt()) } }

                        OutlinedTextField(
                            value = metrics.obsessionTargetHandle,
                            onValueChange = { value ->
                                updateMetrics { it.copy(obsessionTargetHandle = value) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Target @handle (optional)") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = metrics.obsessionTargetId,
                            onValueChange = { value ->
                                updateMetrics { it.copy(obsessionTargetId = value) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Target ID (optional)") },
                            singleLine = true
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth()) {
                        Checkbox(
                            checked = metrics.obsessionEnabled,
                            onCheckedChange = { enabled ->
                                updateMetrics { it.copy(obsessionEnabled = enabled) }
                            }
                        )
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Text("Manually enable Obsession")
                            Text(
                                "This also unlocks the hidden Obsession slider.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth()) {
                        Checkbox(
                            checked = metrics.lonelinessTriggerEnabled,
                            onCheckedChange = { enabled ->
                                updateMetrics { it.copy(lonelinessTriggerEnabled = enabled) }
                            }
                        )
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Text("Allow rare loneliness-triggered Obsession")
                            Text(
                                "Optional. The store applies a seven-day cooldown when a caller reports a high loneliness score.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    RelationshipMetricSlider(
                        "Loneliness trigger threshold",
                        metrics.lonelinessThreshold.toFloat(),
                        1f..100f,
                        "Higher means the trigger is rarer"
                    ) { value -> updateMetrics { it.copy(lonelinessThreshold = value.toInt()) } }

                    Button(
                        onClick = {
                            scope.launch {
                                metricsStore.save(fromId, toId, metrics)
                                status = "Relationship metrics saved."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save relationship")
                    }

                    if (status.isNotBlank()) {
                        Text(status, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            Text(
                "Create at least two accounts or characters to edit a directed relationship.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ParticipantPicker(
    selected: RelationshipParticipant?,
    participants: List<RelationshipParticipant>,
    search: String,
    onSearchChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    excludedId: String,
    onSelect: (RelationshipParticipant) -> Unit
) {
    Column {
        OutlinedButton(
            onClick = { onExpandedChange(true) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                selected?.let { "${it.displayName}  ·  ${it.kind}" }
                    ?: "Select account or character"
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.fillMaxWidth(0.92f)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                label = { Text("Search name or @handle") },
                singleLine = true
            )

            val filtered = participants
                .filter { it.id != excludedId }
                .filter { search.isBlank() || it.searchText.contains(search.trim().lowercase()) }
                .take(80)

            if (filtered.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("No matching accounts or characters") },
                    onClick = {},
                    enabled = false
                )
            } else {
                filtered.forEach { participant ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(participant.displayName)
                                Text(
                                    "${participant.handle} · ${participant.kind}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        },
                        onClick = { onSelect(participant) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RelationshipMetricSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    description: String,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value.toInt().toString(), style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = (range.endInclusive - range.start).toInt() - 1
        )
        Text(description, style = MaterialTheme.typography.bodySmall)
    }
}
