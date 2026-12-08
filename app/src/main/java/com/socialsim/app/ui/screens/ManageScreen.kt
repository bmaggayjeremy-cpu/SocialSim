package com.socialsim.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.socialsim.app.ai.AIModelReadiness
import com.socialsim.app.ai.autonomy.AutonomyWorker
import com.socialsim.app.ai.autonomy.LiveAutonomyRuntime
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.model.ModelFileInfo
import com.socialsim.app.ai.model.ModelFileValidator
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.runtime.LlamaRuntimeState
import com.socialsim.app.ai.runtime.LlamaRuntimeStatusHub
import com.socialsim.app.ai.runtime.LlamaGenerationPriority
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.ai.runtime.LocalLlmServerBridge
import com.socialsim.app.ai.runtime.LocalLlmServerSettings
import com.socialsim.app.ai.runtime.LocalLlmServerStore
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.AutonomySettings
import com.socialsim.app.data.repository.AutonomySettingsStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.CharacterRepository
import com.socialsim.app.ui.components.ManageLockerCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val MANUAL_AUTONOMY_WORK_NAME =
    "socialsim_manual_autonomy_cycle"

private const val LOCKER_MAJOR_CHARACTERS = "major_characters"
private const val LOCKER_NPCS = "npcs"
private const val LOCKER_MODELS = "models"
private const val LOCKER_AUTONOMY = "autonomy"
private const val LOCKER_DATA = "data"

@Composable
fun ManageScreen(
    localDreamBridge: LocalDreamBridge,
    modelSwapper: LlamaModelSwapper,
    onOpenCharacterCreator: (String?) -> Unit,
    onOpenBackupRestore: () -> Unit = {},
    onOpenStorageManagement: () -> Unit = {},
    onOpenFullReset: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val workManager = remember(context) {
        WorkManager.getInstance(context)
    }

    val assignmentStore = remember(context) {
        ModelAssignmentStore(context)
    }

    val autonomySettingsStore = remember(context) {
        AutonomySettingsStore(context)
    }

    val presenceStore = remember(context) {
        CharacterPresenceStore(context.applicationContext)
    }

    val localDream = localDreamBridge
    val localLlmServerStore = remember(context) { LocalLlmServerStore(context.applicationContext) }
    val localLlmServerBridge = remember { LocalLlmServerBridge() }
    val localLlmServerSettings by localLlmServerStore.settings.collectAsState(initial = LocalLlmServerSettings())
    val localLlmServerStatus by localLlmServerBridge.status.collectAsState()

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val characterRepository = remember(database) {
        CharacterRepository(
            characterDao = database.characterDao(),
            snapshotDao = database.characterSnapshotDao()
        )
    }

    val characters by characterRepository.allCharacters.collectAsState(
        initial = emptyList()
    )

    val assignmentSnapshot by assignmentStore.assignments.collectAsState(
        initial = null
    )
    val assignments = assignmentSnapshot.orEmpty()

    val autonomySettings by autonomySettingsStore.settings.collectAsState(
        initial = AutonomySettings()
    )
    val liveAutonomyStatus by LiveAutonomyRuntime.status.collectAsState()

    val runtimeStatus by LlamaRuntimeStatusHub.status.collectAsState()
    val localDreamStatus by localDream.status.collectAsState()

    // Locker navigation is intentionally process-local. After a force
    // reset/relaunch, start at Manage home instead of immediately
    // re-running a model-generation probe that may have hung.
    var selectedLocker by remember {
        mutableStateOf<String?>(null)
    }

    var selectedCharacterId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var showMemoryManagement by rememberSaveable {
        mutableStateOf(false)
    }

    var selectedRole by remember {
        mutableStateOf<ModelRole?>(null)
    }

    var validationResults by remember {
        mutableStateOf<Map<ModelRole, ModelFileInfo>>(emptyMap())
    }

    var readinessResults by remember {
        mutableStateOf<Map<ModelRole, AIModelReadiness>>(emptyMap())
    }

    var pickerMessage by remember {
        mutableStateOf<String?>(null)
    }

    var manualCycleRunning by rememberSaveable {
        mutableStateOf(false)
    }

    var manualCycleMessage by rememberSaveable {
        mutableStateOf("No manual cycle has been run yet.")
    }

    var testGenerationRunning by rememberSaveable {
        mutableStateOf(false)
    }

    var testGenerationResult by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var showFullResetConfirmation by rememberSaveable {
        mutableStateOf(false)
    }

    val requiredRoles = remember {
        listOf(
            ModelRole.MAJOR_SOCIAL,
            ModelRole.NPC_SOCIAL,
            ModelRole.ROLEPLAY
        )
    }

    val allRequiredModelsReady = requiredRoles.all { role ->
        readinessResults[role] is AIModelReadiness.Ready
    }

    LaunchedEffect(assignments) {
        val updatedResults = mutableMapOf<ModelRole, ModelFileInfo>()

        for ((role, assignment) in assignments) {
            if (!role.usesGguf) continue

            try {
                val info = withContext(Dispatchers.IO) {
                    ModelFileValidator.inspect(
                        context = context,
                        uri = Uri.parse(assignment.fileUri)
                    )
                }
                updatedResults[role] = info
            } catch (_: Exception) {
                // An inaccessible file cannot be treated as ready.
            }
        }

        validationResults = updatedResults
    }

    LaunchedEffect(assignmentSnapshot) {
        // Keep the Manage-home summary accurate as soon as assignments are
        // available. These checks inspect assigned GGUFs only; the optional
        // Local HTTP Server is deliberately not part of model readiness.
        val currentAssignments = assignmentSnapshot ?: return@LaunchedEffect
        val updatedReadiness = mutableMapOf<ModelRole, AIModelReadiness>()
        readinessResults = emptyMap()

        for (role in requiredRoles) {
            val assignment = currentAssignments[role]
            if (assignment == null) {
                updatedReadiness[role] = AIModelReadiness.NotConnected(
                    role = role,
                    reason = "No model is assigned to ${role.displayName}."
                )
                continue
            }

            updatedReadiness[role] = AIModelReadiness.inspectAssigned(
                context = context.applicationContext,
                role = role,
                assignments = currentAssignments
            )
        }

        // Results are derived from the exact same snapshot used by the
        // model cards. A changed snapshot cancels this effect and restarts it.
        readinessResults = updatedReadiness
    }

    LaunchedEffect(localDream, selectedLocker) {
        if (selectedLocker != LOCKER_MODELS) return@LaunchedEffect

        while (true) {
            localDream.checkHealth()
            delay(30000L)
        }
    }

    LaunchedEffect(manualCycleRunning) {
        if (!manualCycleRunning) return@LaunchedEffect

        var pollAttempts = 0
        var missingWorkInfoAttempts = 0
        val maximumPollAttempts = 160

        while (manualCycleRunning && pollAttempts < maximumPollAttempts) {
            try {
                val workInfos = withContext(Dispatchers.IO) {
                    workManager
                        .getWorkInfosForUniqueWork(
                            MANUAL_AUTONOMY_WORK_NAME
                        )
                        .get()
                }

                val workInfo = workInfos.firstOrNull()

                when (workInfo?.state) {
                    null -> {
                        missingWorkInfoAttempts++
                        manualCycleMessage =
                            "Checking WorkManager for the submitted cycle..."
                        if (missingWorkInfoAttempts >= 8) {
                            manualCycleMessage =
                                "WorkManager did not register the manual cycle. The spinner was stopped; please try again."
                            manualCycleRunning = false
                        }
                    }

                    WorkInfo.State.ENQUEUED -> {
                        manualCycleMessage =
                            "Queued — waiting for the autonomy worker."
                    }

                    WorkInfo.State.BLOCKED -> {
                        manualCycleMessage =
                            "Queued — waiting for another WorkManager task to finish."
                    }

                    WorkInfo.State.RUNNING -> {
                        manualCycleMessage =
                            "Running — characters are processing their autonomous activities and messages."
                    }

                    WorkInfo.State.SUCCEEDED -> {
                        val output = workInfo.outputData
                        val autonomyEnabled = output.getBoolean("autonomy_enabled", true)
                        val actionsAttempted = output.getInt("actions_attempted", 0)
                        val actionsSucceeded = output.getInt("actions_succeeded", 0)
                        val repliesSaved = output.getInt("dm_replies_saved", 0)
                        val dmReactionsSaved = output.getInt("dm_reactions_saved", 0)
                        val mediaReactionsSaved = output.getInt("media_reactions_saved", 0)
                        val readinessErrors = output.getString("readiness_errors")

                        manualCycleMessage = when {
                            !autonomyEnabled ->
                                "Cycle stopped because Global Autonomy was disabled. No scheduled checkpoint was advanced."
                            actionsAttempted == 0 && !readinessErrors.isNullOrBlank() ->
                                "Cycle finished without social actions. Model readiness needs attention:\n$readinessErrors"
                            actionsAttempted == 0 ->
                                "Cycle finished, but no eligible characters or actions were available. Check character autonomy, presence, and assigned models."
                            else -> buildString {
                                appendLine("Manual cycle completed.")
                                appendLine("Actions attempted: $actionsAttempted")
                                appendLine("Actions succeeded: $actionsSucceeded")
                                appendLine("DM replies saved: $repliesSaved")
                                appendLine("DM reactions saved: $dmReactionsSaved")
                                append("Media reactions saved: $mediaReactionsSaved")
                                if (!readinessErrors.isNullOrBlank()) {
                                    appendLine()
                                    appendLine()
                                    append("Model readiness notes:\n$readinessErrors")
                                }
                            }
                        }
                        manualCycleRunning = false
                    }

                    WorkInfo.State.FAILED -> {
                        val output = workInfo.outputData
                        val reason = output.getString("error_message")
                            ?: output.getString("readiness_errors")
                        manualCycleMessage = if (!reason.isNullOrBlank()) {
                            "The manual autonomy cycle failed: $reason"
                        } else {
                            "The manual autonomy cycle failed after ${workInfo.runAttemptCount} attempt(s). Check model readiness and runtime status, then try again."
                        }
                        manualCycleRunning = false
                    }

                    WorkInfo.State.CANCELLED -> {
                        manualCycleMessage =
                            "The manual autonomy cycle was cancelled by WorkManager."
                        manualCycleRunning = false
                    }
                }
            } catch (exception: Exception) {
                manualCycleMessage = exception.message
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "Could not read manual-cycle status: $it" }
                    ?: "Could not read the manual-cycle status. The spinner was stopped; you can safely try again."
                manualCycleRunning = false
            }

            pollAttempts++
            if (manualCycleRunning) delay(750L)
        }

        if (manualCycleRunning) {
            manualCycleMessage =
                "The manual cycle is taking longer than expected. Status polling was stopped so the spinner cannot remain stuck. The worker may still finish in the background."
            manualCycleRunning = false
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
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
                    pickerMessage = exception.message
                        ?: "Could not access the selected model file."
                }

                selectedRole = null
            }
        } else {
            selectedRole = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            selectedCharacterId != null -> {
                CharacterAdminDetailScreen(
                    characterId = selectedCharacterId!!,
                    onBack = {
                        selectedCharacterId = null
                    },
                    onEditProfile = { id ->
                        onOpenCharacterCreator(id)
                    },
                    onOpenMemoryManagement = {
                        showMemoryManagement = true
                    }
                )
            }

            selectedLocker == LOCKER_MAJOR_CHARACTERS -> {
                MajorCharactersAdminScreen(
                    onBack = {
                        selectedLocker = null
                    },
                    onCharacterSelected = { id ->
                        selectedCharacterId = id
                    }
                )
            }

            selectedLocker == LOCKER_NPCS -> {
                NpcAdminScreen(
                    onBack = {
                        selectedLocker = null
                    },
                    onCharacterSelected = { id ->
                        selectedCharacterId = id
                    }
                )
            }

            selectedLocker == LOCKER_MODELS -> {
                ModelManagerLocker(
                    assignments = assignments,
                    validationResults = validationResults,
                    localDreamStatusMessage = localDreamStatus.message,
                    localDreamReady = localDreamStatus.isReady,
                    localLlmServerSettings = localLlmServerSettings,
                    localLlmServerStatusMessage = localLlmServerStatus.message,
                    localLlmServerReady = localLlmServerStatus.isReady,
                    onLocalLlmServerEnabledChanged = { enabled ->
                        scope.launch { localLlmServerStore.setEnabled(enabled) }
                    },
                    onLocalLlmServerUrlChanged = { url ->
                        scope.launch { localLlmServerStore.setBaseUrl(url) }
                    },
                    onCheckLocalLlmServer = {
                        scope.launch { localLlmServerBridge.checkHealth(localLlmServerSettings.baseUrl) }
                    },
                    pickerMessage = pickerMessage,
                    onChooseModel = { role ->
                        selectedRole = role
                        documentPicker.launch(arrayOf("*/*"))
                    },
                    onRemoveModel = { role ->
                        scope.launch {
                            assignmentStore.removeAssignment(role)
                            validationResults =
                                validationResults - role
                            pickerMessage =
                                "${role.displayName} assignment removed."
                        }
                    },
                    onCheckLocalDream = {
                        scope.launch {
                            localDream.checkHealth()
                        }
                    },
                    onBack = {
                        selectedLocker = null
                    }
                )
            }

            selectedLocker == LOCKER_AUTONOMY -> {
                AutonomyLocker(
                    autonomySettings = autonomySettings,
                    allRequiredModelsReady = allRequiredModelsReady,
                    requiredRoles = requiredRoles,
                    readinessResults = readinessResults,
                    assignments = assignments,
                    validationResults = validationResults,
                    runtimeState = runtimeStatus.state,
                    runtimeMessage = runtimeStatus.message,
                    activeModelName = runtimeStatus.activeModelName,
                    executingThreadName = runtimeStatus.executingThreadName,
                    elapsedSeconds = runtimeStatus.elapsedSeconds,
                    testGenerationRunning = testGenerationRunning,
                    testGenerationResult = testGenerationResult,
                    manualCycleRunning = manualCycleRunning,
                    manualCycleMessage = manualCycleMessage,
                    liveAutonomyStatus = liveAutonomyStatus,
                    onGlobalAutonomyChanged = { enabled ->
                        scope.launch {
                            autonomySettingsStore.setGlobalEnabled(enabled)
                        }
                    },
                    onIntervalChanged = { minutes ->
                        scope.launch {
                            autonomySettingsStore.setIntervalMinutes(minutes)
                        }
                    },
                    onCatchUpChanged = { enabled ->
                        scope.launch {
                            autonomySettingsStore.setCatchUpEnabled(enabled)
                        }
                    },
                    onMaxCatchUpChanged = { hours ->
                        scope.launch {
                            autonomySettingsStore.setMaxCatchUpHours(hours)
                        }
                    },
                    onMaxActionsChanged = { maximum ->
                        scope.launch {
                            autonomySettingsStore.setMaxActionsPerCycle(
                                maximum
                            )
                        }
                    },
                    onTestGeneration = {
                        if (testGenerationRunning) {
                            return@AutonomyLocker
                        }
                        testGenerationRunning = true
                        testGenerationResult = "Testing the active local model..."
                        scope.launch {
                            val resultText = withContext(Dispatchers.IO) {
                                val startedAt = SystemClock.elapsedRealtime()
                                try {
                                    val role = modelSwapper.activeModelRoleOrDefault()
                                    val output = modelSwapper.generate(
                                        role = role,
                                        prompt = "Reply with one short greeting.",
                                        maxTokens = 16,
                                        contextSize = 2048,
                                        threadCount = 1,
                                        priority = LlamaGenerationPriority.DIRECT_MESSAGE
                                    ).getOrThrow()
                                    val elapsedMillis =
                                        SystemClock.elapsedRealtime() - startedAt
                                    buildString {
                                        appendLine("Output: ").append(output.take(240))
                                        append("Elapsed: ")
                                        append(String.format(Locale.US, "%.2f", elapsedMillis / 1000.0))
                                        append(" seconds")
                                    }
                                } catch (exception: Exception) {
                                    val elapsedMillis =
                                        SystemClock.elapsedRealtime() - startedAt
                                    buildString {
                                        append("Test failed: ")
                                        append(exception.message ?: exception.javaClass.simpleName)
                                        appendLine()
                                        append("Elapsed: ")
                                        append(String.format(Locale.US, "%.2f", elapsedMillis / 1000.0))
                                        append(" seconds")
                                    }
                                }
                            }
                            testGenerationResult = resultText
                            testGenerationRunning = false
                        }
                    },
                    onRunManualCycle = {
                        if (
                            manualCycleRunning ||
                            !autonomySettings.isEnabled ||
                            !allRequiredModelsReady
                        ) {
                            return@AutonomyLocker
                        }

                        manualCycleMessage =
                            "Submitting your manual autonomy cycle..."

                        val request =
                            OneTimeWorkRequestBuilder<AutonomyWorker>()
                                .setInputData(
                                    workDataOf(
                                        AutonomyWorker.INPUT_MANUAL_CYCLE to true
                                    )
                                )
                                .addTag(MANUAL_AUTONOMY_WORK_NAME)
                                .build()

                        try {
                            workManager.enqueueUniqueWork(
                                MANUAL_AUTONOMY_WORK_NAME,
                                ExistingWorkPolicy.KEEP,
                                request
                            )
                            manualCycleRunning = true
                            manualCycleMessage =
                                "Queued — waiting for the autonomy worker."
                        } catch (exception: Exception) {
                            manualCycleRunning = false
                            manualCycleMessage = exception.message
                                ?: "Could not queue the manual autonomy cycle."
                        }
                    },
                    onBack = {
                        selectedLocker = null
                    }
                )
            }

            selectedLocker == LOCKER_DATA -> {
                DataStorageLocker(
                    onOpenBackupRestore = onOpenBackupRestore,
                    onOpenStorageManagement = onOpenStorageManagement,
                    onOpenMemoryManagement = {
                        showMemoryManagement = true
                    },
                    onOpenFullReset = {
                        showFullResetConfirmation = true
                    },
                    onBack = {
                        selectedLocker = null
                    }
                )
            }

            else -> {
                ManageLockerHome(
                    majorCharacterCount = characters.count {
                        it.isActive && it.isMajorCharacter
                    },
                    npcCount = characters.count {
                        it.isActive && !it.isMajorCharacter
                    },
                    modelReady = allRequiredModelsReady,
                    autonomyEnabled = autonomySettings.isEnabled,
                    onCreateCharacter = {
                        onOpenCharacterCreator(null)
                    },
                    onOpenMajorCharacters = {
                        selectedLocker = LOCKER_MAJOR_CHARACTERS
                    },
                    onOpenNpcs = {
                        selectedLocker = LOCKER_NPCS
                    },
                    onOpenModels = {
                        selectedLocker = LOCKER_MODELS
                    },
                    onOpenAutonomy = {
                        selectedLocker = LOCKER_AUTONOMY
                    },
                    onOpenData = {
                        selectedLocker = LOCKER_DATA
                    }
                )
            }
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

        if (showFullResetConfirmation) {
            AlertDialog(
                onDismissRequest = {
                    showFullResetConfirmation = false
                },
                title = {
                    Text("Full Reset")
                },
                text = {
                    Text(
                        "This action is reserved for the existing full-reset workflow. " +
                            "It will not change any database records from this screen."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showFullResetConfirmation = false
                            onOpenFullReset()
                        }
                    ) {
                        Text("Continue")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showFullResetConfirmation = false
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun ManageLockerHome(
    majorCharacterCount: Int,
    npcCount: Int,
    modelReady: Boolean,
    autonomyEnabled: Boolean,
    onCreateCharacter: () -> Unit,
    onOpenMajorCharacters: () -> Unit,
    onOpenNpcs: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenAutonomy: () -> Unit,
    onOpenData: () -> Unit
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
            subtitle = "Your SocialSim administration center"
        )

        Text(
            text = "Choose a category to manage. Each section has its own focused controls.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onCreateCharacter,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Create or Import Character")
        }

        ManageLockerCard(
            title = "Major Characters",
            description = "Profiles, personality, autonomy, presence, and memories.",
            icon = "👤",
            trailingText = majorCharacterCount.toString(),
            onClick = onOpenMajorCharacters
        )

        ManageLockerCard(
            title = "NPCs",
            description = "Supporting character profiles and administration.",
            icon = "👥",
            trailingText = npcCount.toString(),
            onClick = onOpenNpcs
        )

        ManageLockerCard(
            title = "AI Models & Image Gen",
            description = "Manage the four AI roles, model validation, and Local Dream.",
            icon = "🧠",
            trailingText = if (modelReady) "Models ready" else "Setup needed",
            onClick = onOpenModels
        )

        ManageLockerCard(
            title = "Autonomy & Presence",
            description = "Global autonomy, scheduling, catch-up limits, and manual cycles.",
            icon = "⏱️",
            trailingText = if (autonomyEnabled) "Enabled" else "Paused",
            onClick = onOpenAutonomy
        )

        ManageLockerCard(
            title = "Data, Storage & Reset",
            description = "Backups, storage tools, memory management, and reset controls.",
            icon = "🗄️",
            onClick = onOpenData
        )
    }
}

@Composable
private fun ModelManagerLocker(
    assignments: Map<ModelRole, com.socialsim.app.ai.model.ModelAssignment>,
    validationResults: Map<ModelRole, ModelFileInfo>,
    localDreamStatusMessage: String,
    localDreamReady: Boolean,
    localLlmServerSettings: LocalLlmServerSettings,
    localLlmServerStatusMessage: String,
    localLlmServerReady: Boolean,
    onLocalLlmServerEnabledChanged: (Boolean) -> Unit,
    onLocalLlmServerUrlChanged: (String) -> Unit,
    onCheckLocalLlmServer: () -> Unit,
    pickerMessage: String?,
    onChooseModel: (ModelRole) -> Unit,
    onRemoveModel: (ModelRole) -> Unit,
    onCheckLocalDream: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LockerHeader(
            title = "AI Models & Image Gen",
            subtitle = "Four independent AI roles",
            onBack = onBack
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Local OpenAI-Compatible LLM Server",
                    style = MaterialTheme.typography.titleMedium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Enable local HTTP server")
                    Switch(
                        checked = localLlmServerSettings.enabled,
                        onCheckedChange = onLocalLlmServerEnabledChanged
                    )
                }
                OutlinedTextField(
                    value = localLlmServerSettings.baseUrl,
                    onValueChange = onLocalLlmServerUrlChanged,
                    label = { Text("Local server URL") },
                    placeholder = { Text("http://127.0.0.1:8080") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = localLlmServerStatusMessage,
                    color = if (localLlmServerReady) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "When enabled and reachable, SocialSim uses /v1/chat/completions first for social actions, DMs, roleplay, and Test Generation. If HTTP fails, GGUF is tried; native failure also retries HTTP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onCheckLocalLlmServer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Check Local LLM Server")
                }
            }
        }

        ModelRole.entries.forEach { role ->
            val assignment = assignments[role]
            val validation = validationResults[role]

            Card(modifier = Modifier.fillMaxWidth()) {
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
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (role.usesGguf) {
                        Text(
                            text = when {
                                assignment == null -> "Not assigned"
                                validation == null -> "Checking assigned model..."
                                validation.isValidGguf ->
                                    "READY — GGUF passed validation. The model loads only when needed."
                                else -> validation.validationMessage
                            },
                            color = if (validation?.isValidGguf == true) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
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
                                    onChooseModel(role)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    if (assignment == null) {
                                        "Choose GGUF"
                                    } else {
                                        "Replace Model"
                                    }
                                )
                            }

                            if (assignment != null) {
                                OutlinedButton(
                                    onClick = {
                                        onRemoveModel(role)
                                    }
                                ) {
                                    Text("Remove")
                                }
                            }
                        }
                    } else {
                        Text(
                            text = localDreamStatusMessage,
                            color = if (localDreamReady) {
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
                            onClick = onCheckLocalDream,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Check Local Dream")
                        }
                    }
                }
            }
        }

        pickerMessage?.let {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = it,
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun AutonomyLocker(
    autonomySettings: AutonomySettings,
    allRequiredModelsReady: Boolean,
    requiredRoles: List<ModelRole>,
    readinessResults: Map<ModelRole, AIModelReadiness>,
    assignments: Map<ModelRole, *>,
    validationResults: Map<ModelRole, ModelFileInfo>,
    runtimeState: LlamaRuntimeState,
    runtimeMessage: String,
    activeModelName: String?,
    executingThreadName: String,
    elapsedSeconds: Double,
    testGenerationRunning: Boolean,
    testGenerationResult: String?,
    manualCycleRunning: Boolean,
    manualCycleMessage: String,
    liveAutonomyStatus: String,
    onGlobalAutonomyChanged: (Boolean) -> Unit,
    onIntervalChanged: (Int) -> Unit,
    onCatchUpChanged: (Boolean) -> Unit,
    onMaxCatchUpChanged: (Int) -> Unit,
    onMaxActionsChanged: (Int) -> Unit,
    onTestGeneration: () -> Unit,
    onRunManualCycle: () -> Unit,
    onBack: () -> Unit
) {
    var showRuntimeResetConfirmation by rememberSaveable {
        mutableStateOf(false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LockerHeader(
            title = "Autonomy & Presence",
            subtitle = "Global activity and scheduling controls",
            onBack = onBack
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Model readiness gate",
                    style = MaterialTheme.typography.titleMedium
                )

                if (allRequiredModelsReady) {
                    Text(
                        text = "READY — all required GGUF assignments and the local provider are available. Models load only when an actual action needs generation.",
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = "Setup needed — review the specific model issue(s) below. Global Autonomy and manual cycles remain gated until the required social models are ready.",
                        color = MaterialTheme.colorScheme.error
                    )
                }

                requiredRoles.forEach { role ->
                    val readiness = readinessResults[role]
                    val ready = readiness is AIModelReadiness.Ready
                    val detail = when (readiness) {
                        is AIModelReadiness.Ready ->
                            "READY — ${readiness.modelName}; GGUF and local provider checks passed. Model loads only when needed."
                        is AIModelReadiness.NotConnected ->
                            "NOT READY — ${readiness.reason}"
                        null -> "CHECKING — validating assignment, GGUF file, and local provider..."
                    }

                    Text(
                        text = "${if (ready) "✓" else "○"} ${role.displayName}: $detail",
                        color = if (ready) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                HorizontalDivider()

                Text(
                    text = "Runtime status",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = runtimeState.name,
                    style = MaterialTheme.typography.bodyMedium
                )

                Text(
                    text = runtimeMessage,
                    style = MaterialTheme.typography.bodySmall
                )

                Text(
                    text = "Executing thread: " + executingThreadName,
                    style = MaterialTheme.typography.bodySmall
                )

                Text(
                    text = "Elapsed: " + String.format(Locale.US, "%.2f", elapsedSeconds) + " seconds",
                    style = MaterialTheme.typography.bodySmall
                )

                activeModelName?.let {
                    Text(
                        text = "Active model: $it",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (
                    runtimeState == LlamaRuntimeState.LOADING_MODEL ||
                    runtimeState == LlamaRuntimeState.GENERATING ||
                    runtimeState == LlamaRuntimeState.UNLOADING ||
                    runtimeState == LlamaRuntimeState.LIBRARY_LOADING
                ) {
                    CircularProgressIndicator()
                }

                OutlinedButton(
                    onClick = onTestGeneration,
                    enabled = !testGenerationRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (testGenerationRunning) "Testing Generation..." else "Test Generation")
                }

                testGenerationResult?.let { result ->
                    Text(
                        text = result,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                OutlinedButton(
                    onClick = {
                        showRuntimeResetConfirmation = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Force Reset Runtime")
                }

                if (showRuntimeResetConfirmation) {
                    AlertDialog(
                        onDismissRequest = {
                            showRuntimeResetConfirmation = false
                        },
                        title = {
                            Text("Force Reset AI Runtime?")
                        },
                        text = {
                            Text(
                                "This closes SocialSim immediately to terminate a native model operation that cannot safely be interrupted. Your saved posts, messages, model assignments, and database remain on the device. Reopen SocialSim after it closes."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    android.os.Process.killProcess(
                                        android.os.Process.myPid()
                                    )
                                }
                            ) {
                                Text("Close and Reset")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showRuntimeResetConfirmation = false
                                }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Global Autonomy",
                    style = MaterialTheme.typography.titleMedium
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (autonomySettings.isEnabled) {
                                "Enabled — background character activity is allowed."
                            } else {
                                "Disabled — autonomous actions are paused globally."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Switch(
                        checked = autonomySettings.isEnabled,
                        enabled = autonomySettings.isEnabled ||
                            allRequiredModelsReady,
                        onCheckedChange = onGlobalAutonomyChanged
                    )
                }

                if (!allRequiredModelsReady && !autonomySettings.isEnabled) {
                    Text(
                        text = "Global Autonomy stays locked until all three required GGUF files are validated.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                HorizontalDivider()

                Text(
                    text = "Manual autonomy cycle",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = "Run one immediate cycle using the configured maximum actions. This does not advance the scheduled offline catch-up checkpoint.",
                    style = MaterialTheme.typography.bodySmall
                )

                Button(
                    onClick = onRunManualCycle,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = autonomySettings.isEnabled &&
                        allRequiredModelsReady &&
                        !manualCycleRunning
                ) {
                    Text(
                        if (manualCycleRunning) {
                            "Autonomy Cycle Running..."
                        } else {
                            "Run Autonomy Cycle Now"
                        }
                    )
                }

                if (manualCycleRunning) {
                    CircularProgressIndicator()
                }

                Text(
                    text = manualCycleMessage,
                    style = MaterialTheme.typography.bodyMedium
                )

                val autonomyStatusColor = when {
                    liveAutonomyStatus.contains("failed", ignoreCase = true) ||
                        liveAutonomyStatus.contains("error", ignoreCase = true) ||
                        liveAutonomyStatus.contains("timed out", ignoreCase = true) ->
                        MaterialTheme.colorScheme.errorContainer
                    liveAutonomyStatus.contains("paused", ignoreCase = true) ||
                        liveAutonomyStatus.contains("turned off", ignoreCase = true) ->
                        MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                val autonomyStatusTextColor = when {
                    autonomyStatusColor == MaterialTheme.colorScheme.errorContainer ->
                        MaterialTheme.colorScheme.onErrorContainer
                    autonomyStatusColor == MaterialTheme.colorScheme.primaryContainer ->
                        MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = autonomyStatusColor,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = "Global Autonomy: $liveAutonomyStatus",
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = autonomyStatusTextColor
                    )
                }

                if (!autonomySettings.isEnabled) {
                    Text(
                        text = "Enable Global Autonomy before starting a manual cycle.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (!allRequiredModelsReady) {
                    Text(
                        text = "The manual cycle is locked until all three required GGUF files are validated.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Scheduling & catch-up limits",
                    style = MaterialTheme.typography.titleMedium
                )

                NumberSettingRow(
                    title = "Autonomy interval",
                    value = "${autonomySettings.intervalMinutes} minutes",
                    description = "How often background autonomy is scheduled.",
                    canDecrease = autonomySettings.intervalMinutes >
                        AutonomySettingsStore.MIN_INTERVAL_MINUTES,
                    canIncrease = autonomySettings.intervalMinutes <
                        AutonomySettingsStore.MAX_INTERVAL_MINUTES,
                    onDecrease = {
                        onIntervalChanged(
                            (autonomySettings.intervalMinutes - 15)
                                .coerceAtLeast(
                                    AutonomySettingsStore.MIN_INTERVAL_MINUTES
                                )
                        )
                    },
                    onIncrease = {
                        onIntervalChanged(
                            (autonomySettings.intervalMinutes + 15)
                                .coerceAtMost(
                                    AutonomySettingsStore.MAX_INTERVAL_MINUTES
                                )
                        )
                    }
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Offline catch-up")
                        Text(
                            text = "Simulate limited activity from time spent away.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Switch(
                        checked = autonomySettings.catchUpEnabled,
                        onCheckedChange = onCatchUpChanged
                    )
                }

                NumberSettingRow(
                    title = "Maximum catch-up",
                    value = "${autonomySettings.maxCatchUpHours} hours",
                    description = "Maximum offline time considered per cycle.",
                    canDecrease = autonomySettings.maxCatchUpHours >
                        AutonomySettingsStore.MIN_CATCH_UP_HOURS,
                    canIncrease = autonomySettings.maxCatchUpHours <
                        AutonomySettingsStore.MAX_CATCH_UP_HOURS,
                    onDecrease = {
                        onMaxCatchUpChanged(
                            (autonomySettings.maxCatchUpHours - 1)
                                .coerceAtLeast(
                                    AutonomySettingsStore.MIN_CATCH_UP_HOURS
                                )
                        )
                    },
                    onIncrease = {
                        onMaxCatchUpChanged(
                            (autonomySettings.maxCatchUpHours + 1)
                                .coerceAtMost(
                                    AutonomySettingsStore.MAX_CATCH_UP_HOURS
                                )
                        )
                    }
                )

                NumberSettingRow(
                    title = "Maximum actions per cycle",
                    value = autonomySettings.maxActionsPerCycle.toString(),
                    description = "Limits autonomous actions in one cycle.",
                    canDecrease = autonomySettings.maxActionsPerCycle >
                        AutonomySettingsStore.MIN_ACTIONS_PER_CYCLE,
                    canIncrease = autonomySettings.maxActionsPerCycle <
                        AutonomySettingsStore.MAX_ACTIONS_PER_CYCLE,
                    onDecrease = {
                        onMaxActionsChanged(
                            (autonomySettings.maxActionsPerCycle - 1)
                                .coerceAtLeast(
                                    AutonomySettingsStore.MIN_ACTIONS_PER_CYCLE
                                )
                        )
                    },
                    onIncrease = {
                        onMaxActionsChanged(
                            (autonomySettings.maxActionsPerCycle + 1)
                                .coerceAtMost(
                                    AutonomySettingsStore.MAX_ACTIONS_PER_CYCLE
                                )
                        )
                    }
                )
            }
        }

        Text(
            text = "Individual character autonomy, sleep schedules, and presence controls are available from each character's administration page.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DataStorageLocker(
    onOpenBackupRestore: () -> Unit,
    onOpenStorageManagement: () -> Unit,
    onOpenMemoryManagement: () -> Unit,
    onOpenFullReset: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LockerHeader(
            title = "Data, Storage & Reset",
            subtitle = "Protect and manage your local SocialSim data",
            onBack = onBack
        )

        ManageLockerCard(
            title = "Backup & Restore",
            description = "Create a backup or restore a previous SocialSim backup.",
            icon = "📦",
            onClick = onOpenBackupRestore
        )

        ManageLockerCard(
            title = "Storage Management",
            description = "Review local storage usage and manage stored media.",
            icon = "💾",
            onClick = onOpenStorageManagement
        )

        ManageLockerCard(
            title = "Memory Management",
            description = "Review character memories, pinned memories, and private diaries.",
            icon = "🧠",
            onClick = onOpenMemoryManagement
        )

        ManageLockerCard(
            title = "Snapshot & Full Reset",
            description = "Character snapshot reset is available inside each character's admin detail. Open the full-reset workflow here.",
            icon = "↺",
            onClick = onOpenFullReset
        )

        Text(
            text = "Character snapshot reset restores that character's saved original profile, memories, and relationships. It does not change the Room database version.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LockerHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("‹  Back to Manage")
        }

        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall
        )

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NumberSettingRow(
    title: String,
    value: String,
    description: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedButton(
            onClick = onDecrease,
            enabled = canDecrease
        ) {
            Text("−")
        }

        OutlinedButton(
            onClick = onIncrease,
            enabled = canIncrease
        ) {
            Text("+")
        }
    }
}
