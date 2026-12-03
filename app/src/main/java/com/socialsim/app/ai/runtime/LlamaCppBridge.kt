package com.socialsim.app.ai.runtime

object LlamaCppBridge {

    @Volatile
    private var libraryLoaded = false

    @Volatile
    private var loadingAttempted = false

    @Synchronized
    fun initialize(): Result<Unit> {

        if (libraryLoaded) {
            return Result.success(Unit)
        }

        if (loadingAttempted) {
            return Result.failure(
                IllegalStateException(
                    "Native library loading previously failed."
                )
            )
        }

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

    fun loadModel(
        absoluteModelPath: String,
        contextSize: Int,
        threadCount: Int
    ): Long {

        check(libraryLoaded) {
            "Native AI library is not initialized."
        }

        require(absoluteModelPath.isNotBlank()) {
            "Model path cannot be empty."
        }

        require(contextSize > 0) {
            "Context size must be positive."
        }

        require(threadCount > 0) {
            "Thread count must be positive."
        }

        return nativeLoadModel(
            absoluteModelPath,
            contextSize,
            threadCount
        )
    }

    fun generate(
        modelHandle: Long,
        prompt: String,
        maxTokens: Int
    ): String {

        check(libraryLoaded) {
            "Native AI library is not initialized."
        }

        require(modelHandle != 0L) {
            "Invalid model handle."
        }

        require(prompt.isNotBlank()) {
            "Prompt cannot be empty."
        }

        require(maxTokens > 0) {
            "Maximum token count must be positive."
        }

        return nativeGenerate(
            modelHandle,
            prompt,
            maxTokens
        )
    }

    fun unloadModel(modelHandle: Long) {

        check(libraryLoaded) {
            "Native AI library is not initialized."
        }

        require(modelHandle != 0L) {
            "Invalid model handle."
        }

        nativeUnloadModel(modelHandle)
    }

    private external fun nativeLoadModel(
        absoluteModelPath: String,
        contextSize: Int,
        threadCount: Int
    ): Long

    private external fun nativeGenerate(
        modelHandle: Long,
        prompt: String,
        maxTokens: Int
    ): String

    private external fun nativeUnloadModel(
        modelHandle: Long
    )
}
