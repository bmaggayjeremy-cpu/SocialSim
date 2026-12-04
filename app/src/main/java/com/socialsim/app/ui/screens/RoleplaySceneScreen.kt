package com.socialsim.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.repository.RoleplaySceneRepository
import com.socialsim.app.data.repository.RoleplaySceneTurn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun RoleplaySceneScreen(
    repository: RoleplaySceneRepository,
    onBack: () -> Unit
) {

    val sessions by repository
        .observeSessions()
        .collectAsState(initial = emptyList())

    var selectedSessionId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var turns by remember {
        mutableStateOf(emptyList<RoleplaySceneTurn>())
    }

    var userInput by rememberSaveable {
        mutableStateOf("")
    }

    var isBusy by remember {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    val selectedSession = sessions.firstOrNull {
        it.session.id == selectedSessionId
    }

    LaunchedEffect(selectedSessionId) {

        turns = emptyList()

        val sessionId = selectedSessionId
            ?: return@LaunchedEffect

        repository.observeTurns(sessionId).collect { updatedTurns ->
            turns = updatedTurns
        }
    }

    LaunchedEffect(selectedSessionId) {

        val sessionId = selectedSessionId
            ?: return@LaunchedEffect

        isBusy = true
        errorMessage = null

        try {
            repository.startSession(sessionId)
        } catch (exception: Exception) {
            errorMessage = exception.message
                ?: "Could not start the roleplay scene."
        } finally {
            isBusy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Roleplay",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "Dedicated scenes powered by Role 3",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(onClick = onBack) {
                Text("Back")
            }
        }

        HorizontalDivider()

        if (selectedSession == null) {

            Text(
                text = "Accepted Invitations",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "Choose an accepted invitation to enter its roleplay scene.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (sessions.isEmpty()) {

                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No roleplay sessions yet",
                            fontWeight = FontWeight.SemiBold
                        )

                        Text(
                            text = "When a character accepts one of your event invitations, the session will appear here."
                        )
                    }
                }

            } else {

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {

                    items(
                        items = sessions,
                        key = { it.session.id }
                    ) { summary ->

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedSessionId =
                                        summary.session.id
                                    userInput = ""
                                    errorMessage = null
                                },
                            colors = CardDefaults.cardColors(
                                containerColor =
                                    MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {

                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {

                                Text(
                                    text = summary.characterName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )

                                Text(
                                    text = summary.session.activityScenario,
                                    style = MaterialTheme.typography.bodyLarge
                                )

                                Text(
                                    text = "Location: ${summary.session.location}",
                                    style = MaterialTheme.typography.bodyMedium
                                )

                                Text(
                                    text = "Accepted invitation",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

        } else {

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f)
                ) {

                    Text(
                        text = selectedSession.characterName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = selectedSession.session.activityScenario,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Text(
                        text = selectedSession.session.location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedButton(
                    onClick = {
                        selectedSessionId = null
                        userInput = ""
                        errorMessage = null
                    }
                ) {
                    Text("Sessions")
                }
            }

            HorizontalDivider()

            if (turns.isEmpty() && isBusy) {

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()

                    Spacer(modifier = Modifier.height(12.dp))

                    Text("Creating the opening scene...")
                }

            } else {

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {

                    items(
                        items = turns,
                        key = { it.id }
                    ) { turn ->

                        RoleplayTurnCard(turn = turn)
                    }

                    if (isBusy) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }

            errorMessage?.let { message ->

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor =
                            MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            OutlinedTextField(
                value = userInput,
                onValueChange = {
                    userInput = it
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy,
                label = {
                    Text("Your actions or dialogue")
                },
                placeholder = {
                    Text("What do you do or say?")
                },
                minLines = 2,
                maxLines = 4
            )

            Button(
                onClick = {

                    val sessionId = selectedSession.session.id
                    val message = userInput.trim()

                    if (message.isNotEmpty() && !isBusy) {

                        scope.launch {

                            isBusy = true
                            errorMessage = null

                            try {
                                repository.sendUserTurn(
                                    sessionId = sessionId,
                                    dialogue = message
                                )

                                userInput = ""

                            } catch (exception: Exception) {

                                errorMessage = exception.message
                                    ?: "Your roleplay message could not be processed."

                            } finally {
                                isBusy = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy && userInput.isNotBlank()
            ) {
                Text("Send")
            }
        }
    }
}

@Composable
private fun RoleplayTurnCard(
    turn: RoleplaySceneTurn
) {

    val isUser = turn.speakerType == "USER"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {

        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            Text(
                text = turn.speakerName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            if (turn.actions.isNotBlank()) {

                Text(
                    text = "Actions",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = turn.actions,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic
                )
            }

            if (turn.dialogue.isNotBlank()) {

                Text(
                    text = "Dialogue",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = "“${turn.dialogue}”",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Text(
                text = DateFormat.getTimeInstance(
                    DateFormat.SHORT
                ).format(Date(turn.createdAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
