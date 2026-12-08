package com.socialsim.app.ai.runtime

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

    @Synchronized
    fun initialize(): Result<Unit> {
        if (libraryLoaded) return Result.success(Unit)
        if (loadingAttempted) return Result.failure(IllegalStateException("Native library loading previously failed."))
        loadingAttempted = true
        return try {
            System.loadLibrary("socialsim_llama")
            libraryLoaded = true
            Result.success(Unit)
        } catch (error: UnsatisfiedLinkError) {
            Result.failure(error)
        } catch (error: SecurityException) {
            Result.failure(error)
        }
    }

    fun isAvailable(): Boolean = libraryLoaded

    fun loadModel(absoluteModelPath: String, contextSize: Int, threadCount: Int): Long {
        check(libraryLoaded) { "Native AI library is not initialized." }
        require(absoluteModelPath.isNotBlank()) { "Model path cannot be empty." }
        require(contextSize in 128..4096) { "Context size must be between 128 and 4096." }
        require(threadCount > 0) { "Thread count must be positive." }
        return nativeLoadModel(absoluteModelPath, contextSize, threadCount)
    }

    fun generate(modelHandle: Long, prompt: String, maxTokens: Int): LlamaNativeGenerationResult {
        check(libraryLoaded) { "Native AI library is not initialized." }
        require(modelHandle != 0L) { "Invalid model handle." }
        require(prompt.isNotBlank()) { "Prompt cannot be empty." }
        require(maxTokens > 0) { "Maximum token count must be positive." }
        val raw = nativeGenerate(modelHandle, prompt, maxTokens)
        val json = try {
            JSONObject(raw)
        } catch (error: Exception) {
            throw IllegalStateException("Native generation returned invalid diagnostics: \${raw.take(300)}", error)
        }
        val success = json.optBoolean("success", false)
        val stage = json.optString("stage", "UNKNOWN")
        val message = json.optString("message", "No native diagnostic message was returned.")
        val timedOut = json.optBoolean("timedOut", false)
        if (!success) {
            val prefix = if (timedOut) "Native generation timed out" else "Native generation failed"
            throw IllegalStateException("\$prefix at \$stage: \$message")
        }
        val output = json.optString("output", "")
        if (output.isBlank()) {
            throw IllegalStateException("Native generation completed at \$stage but returned an empty response: \$message")
        }
        return LlamaNativeGenerationResult(output, stage, message, timedOut)
    }

    fun unloadModel(modelHandle: Long) {
        check(libraryLoaded) { "Native AI library is not initialized." }
        require(modelHandle != 0L) { "Invalid model handle." }
        nativeUnloadModel(modelHandle)
    }

    private external fun nativeLoadModel(absoluteModelPath: String, contextSize: Int, threadCount: Int): Long
    private external fun nativeGenerate(modelHandle: Long, prompt: String, maxTokens: Int): String
    private external fun nativeUnloadModel(modelHandle: Long)
}
