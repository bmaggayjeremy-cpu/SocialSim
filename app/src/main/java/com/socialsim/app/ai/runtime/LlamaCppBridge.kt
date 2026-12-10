package com.socialsim.app.ai.runtime

import android.os.Looper
import org.json.JSONObject

data class LlamaNativeGenerationResult(
    val output: String,
    val stage: String,
    val message: String,
    val timedOut: Boolean
)

object LlamaCppBridge {
    @Volatile private var libraryLoaded = false
    @Volatile private var loadingAttempted = false

    private fun requireWorkerThread() {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Native llama.cpp operations must run off the Main thread."
        }
    }

    @Synchronized
    fun initialize(): Result<Unit> {
        requireWorkerThread()
        if (libraryLoaded) return Result.success(Unit)
        if (loadingAttempted) return Result.failure(IllegalStateException("Native library loading previously failed."))
        loadingAttempted = true
        return try {
            System.loadLibrary("socialsim_llama")
            libraryLoaded = true
            Result.success(Unit)
        } catch (error: UnsatisfiedLinkError) {
            Result.failure(
                IllegalStateException("The local llama.cpp native library could not be loaded.", error)
            )
        } catch (error: SecurityException) {
            Result.failure(error)
        }
    }

    fun isAvailable(): Boolean = libraryLoaded

    @JvmStatic
    fun onNativeProgress(message: String) {
        val loading = message.startsWith("OPENING_GGUF") ||
            message.startsWith("LOADING_MODEL") ||
            message.startsWith("INIT_CONTEXT") ||
            message.startsWith("MODEL_READY")
        LlamaRuntimeStatusHub.publish(
            LlamaRuntimeStatus(
                state = if (loading) LlamaRuntimeState.LOADING_MODEL else LlamaRuntimeState.GENERATING,
                message = message,
                activeModelName = null
            )
        )
    }

    fun loadModel(absoluteModelPath: String, contextSize: Int, threadCount: Int): Long {
        requireWorkerThread()
        check(libraryLoaded) { "Native AI library is not initialized." }
        require(absoluteModelPath.isNotBlank()) { "Model path cannot be empty." }
        require(contextSize > 0) { "Context size must be positive." }
        require(threadCount > 0) { "Thread count must be positive." }
        return try {
            nativeLoadModel(
                absoluteModelPath,
                contextSize.coerceIn(128, 2048),
                threadCount.coerceIn(1, 4)
            )
        } catch (error: LinkageError) {
            throw IllegalStateException("Native model loading JNI failed.", error)
        }
    }

    fun generate(modelHandle: Long, prompt: String, maxTokens: Int): LlamaNativeGenerationResult {
        requireWorkerThread()
        check(libraryLoaded) { "Native AI library is not initialized." }
        require(modelHandle != 0L) { "Invalid model handle." }
        require(prompt.isNotBlank()) { "Prompt cannot be empty." }
        require(maxTokens > 0) { "Maximum token count must be positive." }
        val raw = try {
            nativeGenerate(modelHandle, prompt, maxTokens)
        } catch (error: LinkageError) {
            throw IllegalStateException("Native generation JNI failed.", error)
        }
        val json = try {
            JSONObject(raw)
        } catch (error: Exception) {
            throw IllegalStateException("Native generation returned invalid diagnostics: ${raw.take(300)}", error)
        }
        val success = json.optBoolean("success", false)
        val stage = json.optString("stage", "UNKNOWN")
        val message = json.optString("message", "No native diagnostic message was returned.")
        val timedOut = json.optBoolean("timedOut", false)
        if (!success) {
            val prefix = if (timedOut) "Native generation timed out" else "Native generation failed"
            throw IllegalStateException("$prefix at $stage: $message")
        }
        val output = json.optString("output", "")
        if (output.isBlank()) {
            throw IllegalStateException("Native generation completed at $stage but returned an empty response: $message")
        }
        return LlamaNativeGenerationResult(output, stage, message, timedOut)
    }

    /**
     * Requests a cooperative abort of an active lower-priority decode.
     * This is an atomic native flag and is safe to request from the UI thread.
     */
    fun requestPreemption(modelHandle: Long) {
        if (!libraryLoaded || modelHandle == 0L) return
        try {
            nativeRequestPreemption(modelHandle)
        } catch (_: LinkageError) {
            // Older native libraries simply continue until their normal deadline.
        }
    }

    fun clearPreemption(modelHandle: Long) {
        if (!libraryLoaded || modelHandle == 0L) return
        try {
            nativeClearPreemption(modelHandle)
        } catch (_: LinkageError) {
            // The next native generation also resets its preemption flag.
        }
    }

    fun unloadModel(modelHandle: Long) {
        requireWorkerThread()
        check(libraryLoaded) { "Native AI library is not initialized." }
        require(modelHandle != 0L) { "Invalid model handle." }
        try {
            nativeUnloadModel(modelHandle)
        } catch (error: LinkageError) {
            throw IllegalStateException("Native model unload JNI failed.", error)
        }
    }

    private external fun nativeLoadModel(absoluteModelPath: String, contextSize: Int, threadCount: Int): Long
    private external fun nativeGenerate(modelHandle: Long, prompt: String, maxTokens: Int): String
    private external fun nativeRequestPreemption(modelHandle: Long)
    private external fun nativeClearPreemption(modelHandle: Long)
    private external fun nativeUnloadModel(modelHandle: Long)
}
