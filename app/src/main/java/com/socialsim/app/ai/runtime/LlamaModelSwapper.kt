package com.socialsim.app.ai.runtime

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

class LlamaModelSwapper(
    context: Context,
    private val assignmentStore: ModelAssignmentStore
) {

    companion object {
        private const val BUFFER_SIZE = 1024 * 1024

        private const val GIB = 1024L * 1024L * 1024L
        private const val MINIMUM_RAM_HEADROOM = 1024L * 1024L * 1024L
        private const val MINIMUM_DISK_HEADROOM = 128L * 1024L * 1024L

        private const val MODEL_RAM_MULTIPLIER = 1.15
        private const val DEFAULT_CONTEXT_SIZE = 2048
        private const val MAX_DEFAULT_THREADS = 4
    }

    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "models")

    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private val workerScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val requestQueue = Channel<SwapRequest>(Channel.UNLIMITED)

    private val closed = AtomicBoolean(false)

    private val mutableStatus =
        MutableStateFlow(LlamaRuntimeStatus())

    val status: StateFlow<LlamaRuntimeStatus> =
        mutableStatus.asStateFlow()

    private var activeModelHandle: Long = 0L
    private var activeModelRole: ModelRole? = null
    private var activeModelPath: String? = null
    private var activeModelName: String? = null

    private sealed class SwapRequest {

        class Generate(
            val role: ModelRole,
            val prompt: String,
            val maxTokens: Int,
            val contextSize: Int,
            val threadCount: Int,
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

    /**
     * Submits a generation request.
     *
     * Requests are processed sequentially.
     * Only one GGUF model can be active at a time.
     */
    suspend fun generate(
        role: ModelRole,
        prompt: String,
        maxTokens: Int = 256,
        contextSize: Int = DEFAULT_CONTEXT_SIZE,
        threadCount: Int = defaultThreadCount()
    ): Result<String> {

        if (closed.get()) {
            return Result.failure(
                IllegalStateException("The model manager has been shut down.")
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
                IllegalArgumentException("The prompt cannot be empty.")
            )
        }

        if (maxTokens < 1 || contextSize < 1 || threadCount < 1) {
            return Result.failure(
                IllegalArgumentException("Invalid generation settings.")
            )
        }

        val completion = CompletableDeferred<Result<String>>()

        return try {
            requestQueue.send(
                SwapRequest.Generate(
                    role = role,
                    prompt = prompt,
                    maxTokens = maxTokens,
                    contextSize = contextSize,
                    threadCount = threadCount,
                    completion = completion
                )
            )

            completion.await()
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    /**
     * Adds an unload operation to the same queue.
     * This ensures generation cannot overlap with unloading.
     */
    suspend fun unloadActiveModel() {

        check(!closed.get()) {
            "The model manager has been shut down."
        }

        val completion = CompletableDeferred<Unit>()

        requestQueue.send(
            SwapRequest.Unload(completion)
        )

        completion.await()
    }

    /**
     * Unloads the active model and shuts down the worker.
     */
    suspend fun shutdown() {

        if (!closed.compareAndSet(false, true)) {
            return
        }

        val completion = CompletableDeferred<Unit>()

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
                    try {
                        val result = runCatching {
                            processGeneration(request)
                        }

                        request.completion.complete(result)

                    } finally {
                        // Continue processing the next queued request.
                    }
                }

                is SwapRequest.Unload -> {
                    try {
                        unloadActiveModelInternal()
                        request.completion.complete(Unit)
                    } catch (exception: Exception) {
                        request.completion.completeExceptionally(exception)
                    }
                }

                is SwapRequest.Shutdown -> {
                    try {
                        unloadActiveModelInternal()
                        request.completion.complete(Unit)
                    } catch (exception: Exception) {
                        request.completion.completeExceptionally(exception)
                    }

                    break
                }
            }
        }
    }

    private suspend fun processGeneration(
        request: SwapRequest.Generate
    ): String {

        try {

            val assignment =
                assignmentStore.assignments.first()[request.role]
                    ?: throw IllegalStateException(
                        "No model has been assigned to ${request.role.displayName}."
                    )

            if (!request.role.usesGguf) {
                throw IllegalArgumentException(
                    "This role does not support GGUF models."
                )
            }

            val expectedModelPath =
                File(
                    File(modelDirectory, request.role.name),
                    "model.gguf"
                ).absolutePath

            // Switch models only after unloading the previous model.
            if (
                activeModelHandle != 0L &&
                (
                    activeModelRole != request.role ||
                    activeModelPath != expectedModelPath
                )
            ) {
                unloadActiveModelInternal()
            }

            // Initialize the native runtime if necessary.
            if (!LlamaCppBridge.isAvailable()) {

                updateStatus(
                    LlamaRuntimeState.LIBRARY_LOADING,
                    "Initializing the local AI runtime..."
                )

                LlamaCppBridge.initialize().getOrThrow()
            }

            // Reuse the already-loaded model for consecutive requests.
            if (
                activeModelHandle == 0L ||
                activeModelRole != request.role
            ) {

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

                val handle = LlamaCppBridge.loadModel(
                    absoluteModelPath = localModelFile.absolutePath,
                    contextSize = request.contextSize,
                    threadCount = request.threadCount
                )

                if (handle == 0L) {
                    throw IllegalStateException(
                        "Native llama.cpp could not load the selected model."
                    )
                }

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

            val response = LlamaCppBridge.generate(
                modelHandle = activeModelHandle,
                prompt = request.prompt,
                maxTokens = request.maxTokens
            )

            updateStatus(
                LlamaRuntimeState.MODEL_LOADED,
                "${activeModelName ?: "Model"} is ready.",
                activeModelName
            )

            return response

        } catch (exception: Exception) {

            updateStatus(
                LlamaRuntimeState.ERROR,
                exception.message ?: "An AI runtime error occurred.",
                activeModelName
            )

            throw exception
        }
    }

    /**
     * Copies a selected document URI to private app storage.
     * The original user-selected file is never modified or deleted.
     */
    private fun copyModelIntoPrivateStorage(
        role: ModelRole,
        sourceUri: Uri,
        expectedSize: Long
    ): File {

        val roleDirectory = File(modelDirectory, role.name)

        if (!roleDirectory.exists() && !roleDirectory.mkdirs()) {
            throw IllegalStateException(
                "Could not create the private model directory."
            )
        }

        val destination = File(roleDirectory, "model.gguf")
        val sourceRecord = File(roleDirectory, "source.info")
        val temporaryFile = File(roleDirectory, "model.gguf.part")

        val sourceDescription =
            "${sourceUri}|${expectedSize}"

        // Reuse a previously copied file only when its source record matches.
        if (
            destination.exists() &&
            destination.length() > 0L &&
            sourceRecord.exists() &&
            sourceRecord.readText() == sourceDescription &&
            hasValidGgufHeader(destination)
        ) {
            return destination
        }

        val stat = StatFs(appContext.filesDir.absolutePath)

        val availableDiskSpace = stat.availableBytes

        if (
            expectedSize > 0L &&
            availableDiskSpace < expectedSize + MINIMUM_DISK_HEADROOM
        ) {
            throw IllegalStateException(
                "Not enough free storage to copy this model. " +
                    "Free up space and try again."
            )
        }

        temporaryFile.delete()

        try {

            val input = appContext.contentResolver.openInputStream(sourceUri)
                ?: throw IllegalStateException(
                    "Android could not open the selected model file. " +
                        "Please select it again."
                )

            input.use { source ->

                FileOutputStream(temporaryFile).use { output ->

                    val buffer = ByteArray(BUFFER_SIZE)
                    var totalBytes = 0L

                    while (true) {

                        val count = source.read(buffer)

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
                                "The selected model is larger than its recorded size."
                            )
                        }
                    }

                    output.fd.sync()

                    if (
                        expectedSize > 0L &&
                        totalBytes != expectedSize
                    ) {
                        throw IllegalStateException(
                            "The copied model size does not match the selected file."
                        )
                    }
                }
            }

            if (!hasValidGgufHeader(temporaryFile)) {
                throw IllegalArgumentException(
                    "The selected file does not contain a valid GGUF header."
                )
            }

            // Replace the previous local copy only after the new copy is valid.
            if (destination.exists() && !destination.delete()) {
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

                val header = ByteArray(4)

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

    /**
     * Performs a conservative RAM check before loading a model.
     *
     * This is an estimate, not a guarantee against Android OOM termination.
     */
    private fun checkAvailableMemory(modelSizeBytes: Long) {

        val memoryInfo = ActivityManager.MemoryInfo()

        activityManager.getMemoryInfo(memoryInfo)

        if (memoryInfo.lowMemory) {
            throw IllegalStateException(
                "Android reports critically low available memory. " +
                    "Close other apps before loading an AI model."
            )
        }

        val estimatedModelMemory =
            ceil(modelSizeBytes * MODEL_RAM_MULTIPLIER).toLong()

        val requiredMemory =
            estimatedModelMemory + MINIMUM_RAM_HEADROOM

        val availableMemory = memoryInfo.availMem

        if (availableMemory < requiredMemory) {

            val availableGb =
                availableMemory.toDouble() / GIB.toDouble()

            val requiredGb =
                requiredMemory.toDouble() / GIB.toDouble()

            throw IllegalStateException(
                "Not enough available RAM to safely load this model. " +
                    "Available: %.2f GB. Estimated requirement: %.2f GB. " +
                    "Close other apps or select a smaller model."
                        .format(availableGb, requiredGb)
            )
        }
    }

    private fun unloadActiveModelInternal() {

        if (activeModelHandle == 0L) {
            return
        }

        val previousName = activeModelName

        updateStatus(
            LlamaRuntimeState.UNLOADING,
            "Unloading ${previousName ?: "the active model"}...",
            previousName
        )

        val handleToUnload = activeModelHandle

        // Clear our references even if native unloading throws.
        activeModelHandle = 0L
        activeModelRole = null
        activeModelPath = null
        activeModelName = null

        try {

            LlamaCppBridge.unloadModel(handleToUnload)

            updateStatus(
                LlamaRuntimeState.READY,
                "The active model has been unloaded."
            )

        } catch (exception: Exception) {

            updateStatus(
                LlamaRuntimeState.ERROR,
                exception.message ?: "Could not unload the active model."
            )

            throw exception
        }
    }

    private fun updateStatus(
        state: LlamaRuntimeState,
        message: String,
        modelName: String? = null
    ) {

        mutableStatus.value = LlamaRuntimeStatus(
            state = state,
            message = message,
            activeModelName = modelName
        )
    }

    private fun defaultThreadCount(): Int {

        return Runtime.getRuntime()
            .availableProcessors()
            .minus(1)
            .coerceIn(1, MAX_DEFAULT_THREADS)
    }
}
