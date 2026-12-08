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

/**
 * Process-wide observable status shared by every LlamaModelSwapper.
 *
 * Manage observes actual runtime updates instead of creating an
 * unrelated idle model swapper just to display runtime information.
 */
object LlamaRuntimeStatusHub {

    private val mutableStatus =
        kotlinx.coroutines.flow.MutableStateFlow(
            LlamaRuntimeStatus()
        )

    val status: kotlinx.coroutines.flow.StateFlow<LlamaRuntimeStatus> =
        mutableStatus

    /**
     * Clears any process-local runtime display left behind before the
     * application initialized. Runtime activity is process-scoped; a
     * previous process cannot still be generating after a fresh launch.
     */
    fun resetForApplicationStart() {
        mutableStatus.value = LlamaRuntimeStatus(
            state = LlamaRuntimeState.NOT_INITIALIZED,
            message = "AI runtime is not initialized.",
            activeModelName = null
        )
    }

    internal fun publish(value: LlamaRuntimeStatus) {
        mutableStatus.value = value
    }
}
