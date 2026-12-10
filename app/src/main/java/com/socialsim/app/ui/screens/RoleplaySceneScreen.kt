package com.socialsim.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.ProfileAppearanceRepository
import com.socialsim.app.data.repository.RoleplayImageRepository
import com.socialsim.app.data.repository.RoleplaySceneRepository
import com.socialsim.app.data.repository.RoleplaySceneTurn
import com.socialsim.app.data.repository.RoleplaySessionSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun RoleplaySceneScreen(
    repository: RoleplaySceneRepository,
    imageRepository: RoleplayImageRepository,
    localDreamBridge: LocalDreamBridge,
    onBack: () -> Unit
) {
    val context = LocalContext.current.applicationContext

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val activeIdentityStore = remember(context, database) {
        ActiveIdentityStore(
            context = context,
            accountDao = database.accountDao()
        )
    }

    val profileAppearanceRepository = remember(context, database) {
        ProfileAppearanceRepository(
            context = context,
            database = database
        )
    }

    val sessions by repository
        .observeSessions()
        .collectAsState(initial = emptyList())

    val localDreamStatus by localDreamBridge.status
        .collectAsState()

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

    var isRoleplayPrepared by remember {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    var showImageDialog by remember {
        mutableStateOf(false)
    }

    var imagePrompt by rememberSaveable {
        mutableStateOf("")
    }

    var imageCaption by rememberSaveable {
        mutableStateOf("")
    }

    var generatedBitmap by remember {
        mutableStateOf<Bitmap?>(null)
    }

    var approvedImageBitmap by remember {
        mutableStateOf<Bitmap?>(null)
    }

    var isGeneratingImage by remember {
        mutableStateOf(false)
    }

    var isSavingImage by remember {
        mutableStateOf(false)
    }

    var isLoadingImagePrompt by remember {
        mutableStateOf(false)
    }

    var postToCharacterProfile by remember {
        mutableStateOf(false)
    }

    var imageError by remember {
        mutableStateOf<String?>(null)
    }

    var imageFeedback by remember {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    val selectedSession = sessions.firstOrNull {
        it.session.id == selectedSessionId
    }

    DisposableEffect(Unit) {
        // Pause autonomy as soon as the Roleplay destination opens,
        // including while the user is choosing an accepted invitation.
        com.socialsim.app.ai.runtime.LlamaModelSwapper.setRoleplaySessionActive(true)
        onDispose {
            com.socialsim.app.ai.runtime.LlamaModelSwapper.setRoleplaySessionActive(false)
        }
    }

    LaunchedEffect(Unit) {
        try {
            // The session lock was activated by DisposableEffect above.
            // Unload Major/NPC GGUF memory before any Roleplay RAM check.
            repository.prepareForRoleplay()
            isRoleplayPrepared = true
        } catch (exception: Exception) {
            errorMessage = exception.message
                ?: "Could not prepare the dedicated Roleplay model."
        }
    }

    LaunchedEffect(selectedSessionId) {
        turns = emptyList()

        val sessionId = selectedSessionId
            ?: return@LaunchedEffect

        repository.observeTurns(sessionId).collect { updatedTurns ->
            turns = updatedTurns
        }
    }

    LaunchedEffect(selectedSessionId, isRoleplayPrepared) {
        val sessionId = selectedSessionId
            ?: return@LaunchedEffect

        if (!isRoleplayPrepared) {
            return@LaunchedEffect
        }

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
                                    imageFeedback = null
                                    approvedImageBitmap = null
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
                        imageFeedback = null
                    }
                ) {
                    Text("Sessions")
                }
            }

            OutlinedButton(
                onClick = {
                    val summary = selectedSession

                    scope.launch {
                        isLoadingImagePrompt = true
                        errorMessage = null
                        imageError = null

                        try {
                            /*
                             * Read the active identity at the moment the
                             * image creator is opened. This ensures the
                             * prompt uses the currently selected Main or
                             * Alt account, rather than a previously cached
                             * identity.
                             */
                            val activeAccountId =
                                activeIdentityStore.activeAccountId.first()

                            val activeAccount = activeAccountId?.let {
                                database.accountDao().getById(it)
                            }

                            val userAppearance =
                                activeAccountId?.let {
                                    profileAppearanceRepository
                                        .getAccountAppearanceDescription(it)
                                }.orEmpty()

                            /*
                             * The accepted session identifies the exact
                             * participating character. Do not infer the
                             * character from the currently selected feed
                             * account or from a display name.
                             */
                            val characterAppearance =
                                profileAppearanceRepository
                                    .getCharacterAppearanceDescription(
                                        summary.session.characterId
                                    )

                            imagePrompt = buildSceneImagePrompt(
                                summary = summary,
                                turns = turns,
                                userDisplayName =
                                    activeAccount?.displayName
                                        ?.takeIf { it.isNotBlank() }
                                        ?: "The user",
                                userAppearanceDescription =
                                    userAppearance,
                                characterAppearanceDescription =
                                    characterAppearance
                            )

                            imageCaption = ""
                            generatedBitmap = null
                            imageError = null
                            postToCharacterProfile = false
                            showImageDialog = true
                        } catch (exception: Exception) {
                            errorMessage = exception.message
                                ?: "Could not load the saved appearance descriptions."
                        } finally {
                            isLoadingImagePrompt = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy && !isLoadingImagePrompt
            ) {
                if (isLoadingImagePrompt) {
                    CircularProgressIndicator()
                } else {
                    Text("Create scene image")
                }
            }

            imageFeedback?.let { message ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor =
                            MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            approvedImageBitmap?.let { bitmap ->
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Approved scene image",
                            fontWeight = FontWeight.SemiBold
                        )

                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Approved roleplay scene image",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 280.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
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

                    Spacer(
                        modifier = Modifier.height(12.dp)
                    )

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

    if (showImageDialog && selectedSession != null) {
        AlertDialog(
            onDismissRequest = {
                if (!isGeneratingImage && !isSavingImage) {
                    showImageDialog = false
                }
            },
            title = {
                Text("Create roleplay image")
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 580.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Local Dream runs on this device at 127.0.0.1:8081. Start it before generating an image.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "The prompt includes the saved written appearance descriptions for your active account and the participating character. You can edit the prompt before generating.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Text(
                        text = localDreamStatus.message,
                        style = MaterialTheme.typography.labelMedium
                    )

                    OutlinedTextField(
                        value = imagePrompt,
                        onValueChange = {
                            imagePrompt = it
                            generatedBitmap = null
                            imageError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text("Image prompt")
                        },
                        minLines = 4,
                        maxLines = 12,
                        enabled = !isGeneratingImage && !isSavingImage
                    )

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                localDreamBridge.checkHealth()
                            }
                        },
                        enabled = !isGeneratingImage && !isSavingImage
                    ) {
                        Text("Check Local Dream connection")
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                isGeneratingImage = true
                                imageError = null
                                generatedBitmap = null

                                try {
                                    val result =
                                        localDreamBridge.generateImage(
                                            prompt = imagePrompt.trim()
                                        )

                                    result.fold(
                                        onSuccess = { bitmap ->
                                            generatedBitmap = bitmap
                                        },
                                        onFailure = { exception ->
                                            imageError = exception.message
                                                ?: "Image generation failed."
                                        }
                                    )
                                } catch (exception: Exception) {
                                    imageError = exception.message
                                        ?: "Image generation failed."
                                } finally {
                                    isGeneratingImage = false
                                }
                            }
                        },
                        enabled = imagePrompt.isNotBlank() &&
                            !isGeneratingImage &&
                            !isSavingImage,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isGeneratingImage) {
                            CircularProgressIndicator()
                        } else {
                            Text(
                                if (generatedBitmap == null) {
                                    "Generate preview"
                                } else {
                                    "Regenerate preview"
                                }
                            )
                        }
                    }

                    imageError?.let { message ->
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    generatedBitmap?.let { bitmap ->
                        Text(
                            text = "Preview — approve only when you are happy with it.",
                            fontWeight = FontWeight.SemiBold
                        )

                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Generated roleplay image preview",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            contentScale = ContentScale.Fit
                        )

                        OutlinedTextField(
                            value = imageCaption,
                            onValueChange = {
                                imageCaption = it
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text("Optional character post caption")
                            },
                            minLines = 2,
                            maxLines = 4,
                            enabled = !isSavingImage
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = postToCharacterProfile,
                                onCheckedChange = {
                                    postToCharacterProfile = it
                                },
                                enabled = !isSavingImage
                            )

                            Text(
                                text = "Also publish to ${selectedSession.characterName}'s public profile",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    if (isSavingImage) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val bitmap = generatedBitmap
                            ?: return@Button

                        scope.launch {
                            isSavingImage = true
                            imageError = null

                            try {
                                val approval =
                                    imageRepository.approveImage(
                                        characterId =
                                            selectedSession.session.characterId,
                                        bitmap = bitmap,
                                        caption = imageCaption,
                                        postToCharacterProfile =
                                            postToCharacterProfile
                                    )

                                approvedImageBitmap = bitmap

                                imageFeedback = if (
                                    approval.postId != null
                                ) {
                                    "Image approved, saved privately, and published to ${selectedSession.characterName}'s public profile."
                                } else {
                                    "Image approved and saved privately. It was not posted."
                                }

                                showImageDialog = false
                            } catch (exception: Exception) {
                                imageError = exception.message
                                    ?: "The image could not be approved."
                            } finally {
                                isSavingImage = false
                            }
                        }
                    },
                    enabled = generatedBitmap != null &&
                        !isGeneratingImage &&
                        !isSavingImage
                ) {
                    Text(
                        if (postToCharacterProfile) {
                            "Approve & post"
                        } else {
                            "Approve image only"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isGeneratingImage && !isSavingImage) {
                            showImageDialog = false
                        }
                    },
                    enabled = !isGeneratingImage && !isSavingImage
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun buildSceneImagePrompt(
    summary: RoleplaySessionSummary,
    turns: List<RoleplaySceneTurn>,
    userDisplayName: String,
    userAppearanceDescription: String,
    characterAppearanceDescription: String
): String {
    val latestCharacterTurn = turns.lastOrNull {
        it.speakerType == "CHARACTER"
    }

    val latestUserTurn = turns.lastOrNull {
        it.speakerType == "USER"
    }

    return buildString {
        appendLine(
            "Create a cinematic, detailed scene illustration for a roleplay."
        )

        appendLine(
            "Activity or scenario: ${summary.session.activityScenario}."
        )

        appendLine(
            "Location: ${summary.session.location}."
        )

        appendLine()
        appendLine("PARTICIPANTS AND VISUAL APPEARANCE")

        appendLine(
            "User participant: $userDisplayName."
        )

        if (userAppearanceDescription.isNotBlank()) {
            appendLine(
                "User participant's saved visual appearance: " +
                    userAppearanceDescription.trim()
            )
        } else {
            appendLine(
                "No written visual appearance description is saved for the user participant. " +
                    "Use a natural, scene-appropriate appearance without assuming specific identifying features."
            )
        }

        appendLine(
            "AI character participant: ${summary.characterName}."
        )

        if (characterAppearanceDescription.isNotBlank()) {
            appendLine(
                "AI character's saved visual appearance: " +
                    characterAppearanceDescription.trim()
            )
        } else {
            appendLine(
                "No written visual appearance description is saved for this AI character. " +
                    "Use a natural, scene-appropriate appearance without assuming specific identifying features."
            )
        }

        appendLine()
        appendLine(
            "Show these two participants as distinct people. " +
                "Keep each participant's described visible features consistent. " +
                "Do not transfer one participant's appearance details to the other."
        )

        if (
            latestUserTurn != null &&
            latestUserTurn.actions.isNotBlank()
        ) {
            appendLine(
                "User participant's latest action: ${latestUserTurn.actions}."
            )
        }

        if (
            latestUserTurn != null &&
            latestUserTurn.dialogue.isNotBlank()
        ) {
            appendLine(
                "User participant's latest dialogue and scene context: " +
                    latestUserTurn.dialogue
            )
        }

        if (
            latestCharacterTurn != null &&
            latestCharacterTurn.actions.isNotBlank()
        ) {
            appendLine(
                "AI character's current action: ${latestCharacterTurn.actions}."
            )
        }

        if (
            latestCharacterTurn != null &&
            latestCharacterTurn.dialogue.isNotBlank()
        ) {
            appendLine(
                "AI character's latest dialogue and scene context: " +
                    latestCharacterTurn.dialogue
            )
        }

        appendLine()
        appendLine(
            "Create a visually coherent moment that fits the activity, location, " +
                "current actions, and emotional tone of the roleplay."
        )

        appendLine(
            "No words, captions, watermarks, borders, or interface elements."
        )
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
