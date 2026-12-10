package com.socialsim.app.ai.runtime

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.StatFs

import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.model.ModelFileValidator

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

enum class LlamaGenerationPriority {
    NORMAL,
    NPC_AUTONOMY,
    MAJOR_CHARACTER,
    DIRECT_MESSAGE,
    ROLEPLAY
}

class LlamaModelSwapper(
    context: Context,
    private val assignmentStore: ModelAssignmentStore
) {

    companion object {
        private const val BUFFER_SIZE = 1024 * 1024

        private const val GIB = 1024L * 1024L * 1024L
        private const val MINIMUM_RAM_HEADROOM = 128L * 1024L * 1024L
        private const val MINIMUM_DISK_HEADROOM = 128L * 1024L * 1024L

        private const val MODEL_RAM_MULTIPLIER = 1.20
        private const val DEFAULT_CONTEXT_SIZE = 2048
        private const val MAX_DEFAULT_THREADS = 4

        /*
         * Every LlamaModelSwapper instance in this app process
         * shares this lock and this one active native model handle.
         *
         * The lock protects loading, generation, and unloading.
         * It must remain held for the entire native generation call
         * so another swapper cannot replace or unload its model.
         */
        private val nativeModelMutex = Mutex()
        private val requestAdmissionMutex = Mutex()
        private val directMessageWaiters = AtomicInteger(0)
        private val majorCharacterWaiters = AtomicInteger(0)
        private val roleplayWaiters = AtomicInteger(0)
        private val activeRoleplaySessions = AtomicInteger(0)

        @Volatile private var activeGenerationPriority: LlamaGenerationPriority? = null
        @Volatile private var nativeGenerationActive = false

        fun isRoleplaySessionActive(): Boolean =
            activeRoleplaySessions.get() > 0

        fun setRoleplaySessionActive(active: Boolean) {
            if (active) {
                activeRoleplaySessions.incrementAndGet()
                requestPreemptionIfNeeded(LlamaGenerationPriority.ROLEPLAY)
            } else if (activeRoleplaySessions.get() > 0) {
                activeRoleplaySessions.decrementAndGet()
            }
        }

        private fun priorityRank(priority: LlamaGenerationPriority): Int =
            when (priority) {
                LlamaGenerationPriority.ROLEPLAY -> 0
                LlamaGenerationPriority.DIRECT_MESSAGE -> 1
                LlamaGenerationPriority.MAJOR_CHARACTER -> 2
                LlamaGenerationPriority.NPC_AUTONOMY -> 3
                LlamaGenerationPriority.NORMAL -> 4
            }

        private fun requestPreemptionIfNeeded(incomingPriority: LlamaGenerationPriority) {
            val runningPriority = activeGenerationPriority ?: return
            if (
                nativeGenerationActive &&
                priorityRank(incomingPriority) < priorityRank(runningPriority)
            ) {
                val handle = activeModelHandle
                if (handle != 0L) {
                    LlamaCppBridge.requestPreemption(handle)
                }
            }
        }

        fun hasPendingHighPriorityRequests(): Boolean =
            roleplayWaiters.get() > 0 ||
                majorCharacterWaiters.get() > 0 ||
                directMessageWaiters.get() > 0

        fun isNativeGenerationBusy(): Boolean =
            nativeModelMutex.isLocked

        /*
         * These fields describe the one process-wide native model.
         * They may only be read or changed while nativeModelMutex
         * is held.
         */
        @Volatile private var activeModelHandle = 0L
        private var activeModelRole: ModelRole? = null
        private var activeModelPath: String? = null
        private var activeModelName: String? = null
    }

    private val appContext = context.applicationContext
    private val localLlmServerStore = LocalLlmServerStore(appContext)
    private val localLlmServerBridge = LocalLlmServerBridge()

    private val modelDirectory =
        File(appContext.filesDir, "models")

    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE)
            as ActivityManager

    private val workerScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /*
     * Normal request queues remain instance-local.
     * Direct-message requests bypass this queue and enter the
     * process-wide priority gate directly.
     */
    private val requestQueue =
        Channel<SwapRequest>(Channel.UNLIMITED)

    private val closed = AtomicBoolean(false)

    // Every swapper observes the same process-wide runtime status.
    val status: StateFlow<LlamaRuntimeStatus> =
        LlamaRuntimeStatusHub.status

    private sealed class SwapRequest {

        class Generate(
            val role: ModelRole,
            val prompt: String,
            val maxTokens: Int,
            val contextSize: Int,
            val threadCount: Int,
            val priority: LlamaGenerationPriority,
            val completion: CompletableDeferred<Result<String>>
        ) : SwapRequest()

        class Unload(
            val completion: CompletableDeferred<Unit>
        ) : SwapRequest()

        class Shutdown(
            val completion: CompletableDeferred<Unit>
        ) : SwapRequest()
    }

    init {
        workerScope.launch {
            processQueue()
        }
    }

    suspend fun generate(
        role: ModelRole,
        prompt: String,
        maxTokens: Int = 256,
        contextSize: Int = DEFAULT_CONTEXT_SIZE,
        threadCount: Int = defaultThreadCount(),
        priority: LlamaGenerationPriority = LlamaGenerationPriority.NORMAL
    ): Result<String> {

        if (closed.get()) {
            return Result.failure(
                IllegalStateException(
                    "The model manager has been shut down."
                )
            )
        }

        if (!role.usesGguf) {
            return Result.failure(
                IllegalArgumentException(
                    "Image generation does not use a GGUF model."
                )
            )
        }

        if (prompt.isBlank()) {
            return Result.failure(
                IllegalArgumentException(
                    "The prompt cannot be empty."
                )
            )
        }

        if (maxTokens < 1 || contextSize < 1 || threadCount < 1) {
            return Result.failure(
                IllegalArgumentException(
                    "Invalid generation settings."
                )
            )
        }

        /*
         * Direct-message requests bypass this instance's FIFO queue.
         * This is essential: a DM must not sit behind an autonomy
         * request waiting in the same swapper's queue. The shared
         * admission gate still serializes all native access.
         */
        if (
            priority == LlamaGenerationPriority.DIRECT_MESSAGE ||
            priority == LlamaGenerationPriority.MAJOR_CHARACTER ||
            priority == LlamaGenerationPriority.ROLEPLAY
        ) {
            val request = SwapRequest.Generate(
                role = role,
                prompt = prompt,
                maxTokens = maxTokens,
                contextSize = contextSize,
                threadCount = threadCount,
                priority = priority,
                completion = CompletableDeferred()
            )

            return try {
                Result.success(processGeneration(request))
            } catch (exception: Exception) {
                Result.failure(exception)
            }
        }

        val completion =
            CompletableDeferred<Result<String>>()

        return try {
            requestQueue.send(
                SwapRequest.Generate(
                    role = role,
                    prompt = prompt,
                    maxTokens = maxTokens,
                    contextSize = contextSize,
                    threadCount = threadCount,
                    priority = priority,
                    completion = completion
                )
            )

            completion.await()

        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    suspend fun unloadActiveModel() {

        check(!closed.get()) {
            "The model manager has been shut down."
        }

        val completion =
            CompletableDeferred<Unit>()

        requestQueue.send(
            SwapRequest.Unload(completion)
        )

        completion.await()
    }

    /**
     * Releases a cached Major Character or NPC model before Roleplay
     * performs its RAM check. This uses ROLEPLAY priority so the
     * active Roleplay session cannot deadlock behind its own priority gate.
     * If the Roleplay model is already loaded, it remains pinned.
     */
    suspend fun prepareRoleplayModel() {
        check(!closed.get()) {
            "The model manager has been shut down."
        }

        withContext(Dispatchers.IO) {
            withNativeModelLock(LlamaGenerationPriority.ROLEPLAY) {
                if (activeModelRole != ModelRole.ROLEPLAY) {
                    unloadActiveModelInternal()
                }
            }
        }
    }

    /**
     * Returns the currently cached model role, defaulting to the Major
     * Social role when no model has been loaded yet.
     */
    suspend fun activeModelRoleOrDefault(): ModelRole {
        return withNativeModelLock(LlamaGenerationPriority.NORMAL) {
            activeModelRole ?: run {
                val assignedRoles = assignmentStore.assignments.first()
                when {
                    assignedRoles.containsKey(ModelRole.MAJOR_SOCIAL) -> ModelRole.MAJOR_SOCIAL
                    assignedRoles.containsKey(ModelRole.NPC_SOCIAL) -> ModelRole.NPC_SOCIAL
                    else -> throw IllegalStateException(
                        "Assign a Major Character Social AI or NPC Social AI GGUF model before testing generation."
                    )
                }
            }
        }
    }

    suspend fun shutdown() {

        if (!closed.compareAndSet(false, true)) {
            return
        }

        val completion =
            CompletableDeferred<Unit>()

        try {
            requestQueue.send(
                SwapRequest.Shutdown(completion)
            )

            completion.await()

        } finally {
            requestQueue.close()
            workerScope.cancel()
        }
    }

    private suspend fun processQueue() {

        for (request in requestQueue) {

            when (request) {

                is SwapRequest.Generate -> {

                    val result = try {
                        Result.success(
                            processGeneration(request)
                        )
                    } catch (exception: Exception) {
                        Result.failure(exception)
                    }

                    request.completion.complete(result)
                }

                is SwapRequest.Unload -> {

                    try {
                        /*
                         * Explicit unload is also process-wide.
                         * It waits until any active generation finishes.
                         */
                        withNativeModelLock(
                            LlamaGenerationPriority.NORMAL
                        ) {
                            unloadActiveModelInternal()
                        }

                        request.completion.complete(Unit)

                    } catch (exception: Exception) {
                        request.completion.completeExceptionally(
                            exception
                        )
                    }
                }

                is SwapRequest.Shutdown -> {
                    /*
                     * Stop this manager's queue without unloading the
                     * process-wide native model. The cached handle remains
                     * available to other managers and the next request.
                     * Explicit unloadActiveModel() or a model-role switch
                     * remains responsible for releasing native memory.
                     */
                    request.completion.complete(Unit)
                    break
                }
            }
        }
    }

    private suspend fun processGeneration(
        request: SwapRequest.Generate
    ): String {

        /*
         * IMPORTANT:
         *
         * The mutex covers the complete model operation:
         * assignment lookup, model switching, native loading,
         * native generation, and runtime status updates.
         *
         * No other LlamaModelSwapper instance can load, generate
         * with, or unload the native model until this block exits.
         */
        return withContext(Dispatchers.IO) {
            withNativeModelLock(request.priority) {
                val serverSettings = localLlmServerStore.settings.first()
                if (serverSettings.enabled) {
                    try {
                        updateStatus(
                            LlamaRuntimeState.GENERATING,
                            "Using local OpenAI-compatible server at " + serverSettings.baseUrl
                        )
                        val serverOutput = localLlmServerBridge.generate(
                            baseUrl = serverSettings.baseUrl,
                            prompt = request.prompt,
                            maxTokens = request.maxTokens
                        )
                        updateStatus(
                            LlamaRuntimeState.MODEL_LOADED,
                            "Local server generation completed.",
                            "Local LLM Server"
                        )
                        return@withNativeModelLock serverOutput
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (serverException: Exception) {
                        updateStatus(
                            LlamaRuntimeState.ERROR,
                            "Local server unavailable; trying the on-device GGUF runtime. " +
                                (serverException.message ?: serverException.javaClass.simpleName)
                        )
                    }
                }

            try {

                val assignments =
                    assignmentStore.assignments.first()

                val assignment =
                    assignments[request.role]
                        ?: throw IllegalStateException(
                            "No model has been assigned to " +
                                "${request.role.displayName}."
                        )

                val expectedModelPath =
                    File(
                        File(modelDirectory, request.role.name),
                        "model.gguf"
                    ).absolutePath

                /*
                 * The active handle is shared across all swapper
                 * instances. Switch roles only while holding the
                 * process-wide native model lock.
                 */
                if (
                    activeModelHandle != 0L &&
                    (
                        activeModelRole != request.role ||
                        activeModelPath != expectedModelPath
                    )
                ) {
                    unloadActiveModelInternal()
                }

                if (!LlamaCppBridge.isAvailable()) {

                    updateStatus(
                        LlamaRuntimeState.LIBRARY_LOADING,
                        "Initializing the local AI runtime..."
                    )

                    withContext(Dispatchers.IO) {
                        LlamaCppBridge.initialize().getOrThrow()
                    }
                }

                if (activeModelHandle == 0L) {

                    updateStatus(
                        LlamaRuntimeState.LOADING_MODEL,
                        "Preparing ${assignment.displayName}..."
                    )

                    val localModelFile =
                        copyModelIntoPrivateStorage(
                            role = request.role,
                            sourceUri = Uri.parse(assignment.fileUri),
                            expectedSize = assignment.fileSizeBytes
                        )

                    checkAvailableMemory(localModelFile.length())

                    val handle = withContext(Dispatchers.IO) {
                        LlamaCppBridge.loadModel(
                            absoluteModelPath = localModelFile.absolutePath,
                            contextSize = request.contextSize.coerceIn(128, 2048),
                            threadCount = request.threadCount.coerceIn(1, MAX_DEFAULT_THREADS)
                        )
                    }

                    if (handle == 0L) {
                        throw IllegalStateException(
                            "Native llama.cpp could not load the selected model."
                        )
                    }

                    /*
                     * Publish the new shared handle only after
                     * native loading has succeeded.
                     */
                    activeModelHandle = handle
                    activeModelRole = request.role
                    activeModelPath = localModelFile.absolutePath
                    activeModelName = assignment.displayName

                    updateStatus(
                        LlamaRuntimeState.MODEL_LOADED,
                        "${assignment.displayName} is loaded and ready.",
                        assignment.displayName
                    )
                }

                updateStatus(
                    LlamaRuntimeState.GENERATING,
                    "Generating a response...",
                    activeModelName
                )

                /*
                 * Keep nativeModelMutex held for this entire call.
                 * Another swapper cannot unload or replace this handle
                 * until native generation has returned.
                 */
                if (shouldWaitForHigherPriority(request.priority)) {
                    throw IllegalStateException(
                        "Background generation yielded to a higher-priority foreground request."
                    )
                }

                nativeGenerationActive = true
                val nativeResult = try {
                    // Close the race where a foreground request arrived while the
                    // background model was loading, before native decoding began.
                    if (shouldWaitForHigherPriority(request.priority)) {
                        LlamaCppBridge.requestPreemption(activeModelHandle)
                    }
                    withContext(Dispatchers.IO) {
                        LlamaCppBridge.generate(
                            modelHandle = activeModelHandle,
                            prompt = request.prompt,
                            maxTokens = request.maxTokens
                        )
                    }
                } finally {
                    nativeGenerationActive = false
                    LlamaCppBridge.clearPreemption(activeModelHandle)
                }

                updateStatus(
                    LlamaRuntimeState.MODEL_LOADED,
                    "Generation complete at ${nativeResult.stage}: ${nativeResult.message}",
                    activeModelName
                )

                nativeResult.output

            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                if (exception.message?.contains(
                        "preempted by a higher-priority foreground request",
                        ignoreCase = true
                    ) == true
                ) {
                    updateStatus(
                        LlamaRuntimeState.MODEL_LOADED,
                        "Background generation yielded to a foreground request.",
                        activeModelName
                    )
                    throw exception
                }

                if (serverSettings.enabled) {
                    try {
                        updateStatus(
                            LlamaRuntimeState.GENERATING,
                            "Native generation failed; retrying through the enabled local HTTP server.",
                            activeModelName
                        )
                        val fallbackOutput = localLlmServerBridge.generate(
                            baseUrl = serverSettings.baseUrl,
                            prompt = request.prompt,
                            maxTokens = request.maxTokens
                        )
                        updateStatus(
                            LlamaRuntimeState.MODEL_LOADED,
                            "Local HTTP fallback generation completed after native failure.",
                            "Local LLM Server"
                        )
                        return@withNativeModelLock fallbackOutput
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (fallbackException: Exception) {
                        updateStatus(
                            LlamaRuntimeState.ERROR,
                            "Native failed: " + (exception.message ?: exception.javaClass.simpleName) +
                                ". Local HTTP fallback failed: " +
                                (fallbackException.message ?: fallbackException.javaClass.simpleName),
                            activeModelName
                        )
                        throw IllegalStateException(
                            "Native generation and local HTTP fallback both failed.",
                            fallbackException
                        )
                    }
                }
                updateStatus(
                    LlamaRuntimeState.ERROR,
                    exception.message ?: "An AI runtime error occurred.",
                    activeModelName
                )
                throw exception
            }
            }
        }
    }

    /** True while a human DM request is waiting for native admission. */
    fun hasPendingDirectMessageRequests(): Boolean =
        directMessageWaiters.get() > 0

    private fun shouldWaitForHigherPriority(
        priority: LlamaGenerationPriority
    ): Boolean {
        val roleplayPending =
            isRoleplaySessionActive() || roleplayWaiters.get() > 0

        return when (priority) {
            LlamaGenerationPriority.ROLEPLAY -> false
            LlamaGenerationPriority.DIRECT_MESSAGE -> roleplayPending
            LlamaGenerationPriority.MAJOR_CHARACTER ->
                roleplayPending || directMessageWaiters.get() > 0
            LlamaGenerationPriority.NPC_AUTONOMY,
            LlamaGenerationPriority.NORMAL ->
                roleplayPending ||
                    majorCharacterWaiters.get() > 0 ||
                    directMessageWaiters.get() > 0
        }
    }

    /**
     * Roleplay > user DM > Major Character background > NPC/normal.
     * Higher-priority requests ask llama.cpp to abort a lower-priority
     * decode through its existing native abort callback, then take the lock.
     */
    private suspend fun <T> withNativeModelLock(
        priority: LlamaGenerationPriority,
        block: suspend () -> T
    ): T {
        when (priority) {
            LlamaGenerationPriority.ROLEPLAY -> roleplayWaiters.incrementAndGet()
            LlamaGenerationPriority.MAJOR_CHARACTER -> majorCharacterWaiters.incrementAndGet()
            LlamaGenerationPriority.DIRECT_MESSAGE -> directMessageWaiters.incrementAndGet()
            else -> Unit
        }
        requestPreemptionIfNeeded(priority)

        var acquired = false
        try {
            while (!acquired) {
                requestAdmissionMutex.withLock {
                    if (shouldWaitForHigherPriority(priority)) {
                        return@withLock
                    }

                    nativeModelMutex.lock()

                    // Recheck after suspension before admitting this request.
                    if (shouldWaitForHigherPriority(priority)) {
                        nativeModelMutex.unlock()
                    } else {
                        acquired = true
                    }
                }
                if (!acquired) delay(8L)
            }
        } finally {
            when (priority) {
                LlamaGenerationPriority.ROLEPLAY -> roleplayWaiters.decrementAndGet()
                LlamaGenerationPriority.MAJOR_CHARACTER -> majorCharacterWaiters.decrementAndGet()
                LlamaGenerationPriority.DIRECT_MESSAGE -> directMessageWaiters.decrementAndGet()
                else -> Unit
            }
        }

        val previousPriority = activeGenerationPriority
        activeGenerationPriority = priority
        try {
            return block()
        } finally {
            activeGenerationPriority = previousPriority
            nativeModelMutex.unlock()
        }
    }

    private fun copyModelIntoPrivateStorage(
        role: ModelRole,
        sourceUri: Uri,
        expectedSize: Long
    ): File {

        val roleDirectory =
            File(modelDirectory, role.name)

        if (!roleDirectory.exists() && !roleDirectory.mkdirs()) {
            throw IllegalStateException(
                "Could not create the private model directory."
            )
        }

        val destination =
            File(roleDirectory, "model.gguf")

        val sourceRecord =
            File(roleDirectory, "source.info")

        val temporaryFile =
            File(roleDirectory, "model.gguf.part")

        val sourceDescription =
            "$sourceUri|$expectedSize"

        if (
            destination.exists() &&
            destination.length() > 0L &&
            sourceRecord.exists() &&
            sourceRecord.readText() == sourceDescription &&
            hasValidGgufHeader(destination)
        ) {
            return destination
        }

        val stat =
            StatFs(appContext.filesDir.absolutePath)

        val availableDiskSpace =
            stat.availableBytes

        if (
            expectedSize > 0L &&
            availableDiskSpace <
                expectedSize + MINIMUM_DISK_HEADROOM
        ) {
            throw IllegalStateException(
                "Not enough free storage to copy this model. " +
                    "Free up space and try again."
            )
        }

        temporaryFile.delete()

        try {

            val input =
                appContext.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException(
                        "Android could not open the selected model file. " +
                            "Please select it again."
                    )

            input.use { source ->

                FileOutputStream(temporaryFile).use { output ->

                    val buffer =
                        ByteArray(BUFFER_SIZE)

                    var totalBytes = 0L

                    while (true) {

                        val count =
                            source.read(buffer)

                        if (count == -1) {
                            break
                        }

                        output.write(buffer, 0, count)
                        totalBytes += count

                        if (
                            expectedSize > 0L &&
                            totalBytes > expectedSize
                        ) {
                            throw IllegalStateException(
                                "The selected model is larger than " +
                                    "its recorded size."
                            )
                        }
                    }

                    output.fd.sync()

                    if (
                        expectedSize > 0L &&
                        totalBytes != expectedSize
                    ) {
                        throw IllegalStateException(
                            "The copied model size does not match " +
                                "the selected file."
                        )
                    }
                }
            }

            if (!hasValidGgufHeader(temporaryFile)) {
                throw IllegalArgumentException(
                    "The selected file does not contain a valid GGUF header."
                )
            }

            if (
                destination.exists() &&
                !destination.delete()
            ) {
                throw IllegalStateException(
                    "Could not replace the previous local model copy."
                )
            }

            if (!temporaryFile.renameTo(destination)) {
                throw IllegalStateException(
                    "Could not move the copied model into its final location."
                )
            }

            sourceRecord.writeText(sourceDescription)

            return destination

        } catch (exception: Exception) {

            temporaryFile.delete()

            if (exception is SecurityException) {
                throw IllegalStateException(
                    "Android denied access to this model file. " +
                        "Please select the file again and grant access.",
                    exception
                )
            }

            throw exception
        }
    }

    private fun hasValidGgufHeader(file: File): Boolean {

        if (!file.exists() || file.length() < 4L) {
            return false
        }

        return try {

            file.inputStream().use { input ->

                val header =
                    ByteArray(4)

                if (input.read(header) != 4) {
                    return false
                }

                header[0] == 'G'.code.toByte() &&
                    header[1] == 'G'.code.toByte() &&
                    header[2] == 'U'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
            }

        } catch (exception: Exception) {
            false
        }
    }

    private fun checkAvailableMemory(modelSizeBytes: Long) {

        val memoryInfo =
            ActivityManager.MemoryInfo()

        activityManager.getMemoryInfo(memoryInfo)

        if (memoryInfo.lowMemory) {
            throw IllegalStateException(
                "Android reports critically low available memory. " +
                    "Close other apps before loading an AI model."
            )
        }

        val estimatedModelMemory =
            ceil(
                modelSizeBytes.toDouble() *
                    MODEL_RAM_MULTIPLIER
            ).toLong()

        val requiredMemory =
            estimatedModelMemory + MINIMUM_RAM_HEADROOM

        val availableMemory =
            memoryInfo.availMem

        if (availableMemory < requiredMemory) {

            val availableGb =
                availableMemory.toDouble() / GIB.toDouble()

            val requiredGb =
                requiredMemory.toDouble() / GIB.toDouble()

            val message = String.format(
                Locale.US,
                "Not enough available RAM. Available: %.2f GB. " +
                    "Estimated requirement: %.2f GB. " +
                    "Close other apps or select a smaller model.",
                availableGb,
                requiredGb
            )

            throw IllegalStateException(message)
        }
    }

    /*
     * This method must only be called while nativeModelMutex
     * is held. It intentionally does not acquire the mutex itself,
     * because processGeneration may already hold it while switching
     * from one model role to another.
     */
    private suspend fun unloadActiveModelInternal() {

        if (activeModelHandle == 0L) {
            return
        }

        val previousName =
            activeModelName

        updateStatus(
            LlamaRuntimeState.UNLOADING,
            "Unloading ${previousName ?: "the active model"}...",
            previousName
        )

        val handleToUnload =
            activeModelHandle

        try {

            withContext(Dispatchers.IO) {
                LlamaCppBridge.unloadModel(handleToUnload)
            }

            /*
             * Clear the shared state only after native unloading
             * succeeds. If unloading throws, preserve the handle
             * information rather than pretending it was released.
             */
            activeModelHandle = 0L
            activeModelRole = null
            activeModelPath = null
            activeModelName = null

            updateStatus(
                LlamaRuntimeState.READY,
                "The active model has been unloaded."
            )

        } catch (exception: Exception) {

            updateStatus(
                LlamaRuntimeState.ERROR,
                exception.message
                    ?: "Could not unload the active model.",
                previousName
            )

            throw exception
        }
    }

    private fun updateStatus(
        state: LlamaRuntimeState,
        message: String,
        modelName: String? = null
    ) {

        LlamaRuntimeStatusHub.publish(
            LlamaRuntimeStatus(
                state = state,
                message = message,
                activeModelName = modelName
            )
        )
    }

    private fun defaultThreadCount(): Int {
        // Single-threaded ggml execution is the conservative Android ARM fallback.
        return 4
    }
}
