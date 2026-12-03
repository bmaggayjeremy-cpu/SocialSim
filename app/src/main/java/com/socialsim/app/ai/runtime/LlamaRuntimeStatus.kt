package com.socialsim.app.ai.runtime

enum class LlamaRuntimeState {
    NOT_INITIALIZED,
    LIBRARY_LOADING,
    READY,
    LOADING_MODEL,
    MODEL_LOADED,
    GENERATING,
    UNLOADING,
    ERROR
}

data class LlamaRuntimeStatus(
    val state: LlamaRuntimeState =
        LlamaRuntimeState.NOT_INITIALIZED,
    val message: String = "AI runtime is not initialized.",
    val activeModelName: String? = null
)
