package com.socialsim.app.ai.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    val activeModelName: String? = null,
    val executingThreadName: String = Thread.currentThread().name,
    val elapsedSeconds: Double = 0.0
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
        tickerJob?.cancel()
        tickerJob = null
        operationStartedAtNanos = 0L
        lastElapsedSeconds = 0.0
        mutableStatus.value = LlamaRuntimeStatus(
            state = LlamaRuntimeState.NOT_INITIALIZED,
            message = "AI runtime is not initialized.",
            activeModelName = null
        )
    }

    private var operationStartedAtNanos = 0L
    private var lastElapsedSeconds = 0.0
    private val tickerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickerJob: Job? = null

    internal fun publish(value: LlamaRuntimeStatus) {
        val busy = value.state == LlamaRuntimeState.LIBRARY_LOADING ||
            value.state == LlamaRuntimeState.LOADING_MODEL ||
            value.state == LlamaRuntimeState.GENERATING ||
            value.state == LlamaRuntimeState.UNLOADING
        val now = System.nanoTime()
        if (busy && operationStartedAtNanos == 0L) operationStartedAtNanos = now
        if (!busy && operationStartedAtNanos > 0L) {
            lastElapsedSeconds =
                (now - operationStartedAtNanos).coerceAtLeast(0L) / 1_000_000_000.0
        }
        val elapsed = if (busy && operationStartedAtNanos > 0L) {
            (now - operationStartedAtNanos).coerceAtLeast(0L) / 1_000_000_000.0
        } else {
            lastElapsedSeconds
        }
        mutableStatus.value = value.copy(
            executingThreadName = Thread.currentThread().name,
            elapsedSeconds = elapsed
        )
        if (busy && tickerJob == null) {
            tickerJob = tickerScope.launch {
                while (isActive) {
                    delay(1000L)
                    val startedAt = operationStartedAtNanos
                    if (startedAt == 0L) break
                    val current = mutableStatus.value
                    val seconds =
                        (System.nanoTime() - startedAt).coerceAtLeast(0L) / 1_000_000_000.0
                    mutableStatus.value = current.copy(elapsedSeconds = seconds)
                }
                tickerJob = null
            }
        }
        if (!busy) {
            operationStartedAtNanos = 0L
            tickerJob?.cancel()
            tickerJob = null
        }
    }
}
