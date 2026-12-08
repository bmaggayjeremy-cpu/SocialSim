package com.socialsim.app.ai

import android.content.Context

import com.socialsim.app.ai.model.ModelAssignment
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.runtime.LlamaModelSwapper

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Performs a real, minimal local inference check for an assigned GGUF model.
 *
 * A single long-lived swapper is used so this probe shares the process-wide
 * native model lock/handle with the rest of SocialSim. Successful checks are
 * cached for the exact assignment; only one GGUF model remains loaded in RAM.
 */
internal object AIModelGenerationProbe {

    private const val PROBE_CONTEXT_SIZE = 2048
    private const val PROBE_MAX_TOKENS = 12
    private const val FAILURE_CACHE_MILLIS = 30_000L

    private val probeMutex = Mutex()

    private var probeSwapper: LlamaModelSwapper? = null
    private var probeSnapshotFingerprint: String? = null
    private val successfulAssignments = mutableMapOf<ModelRole, String>()
    private val failedAssignments =
        mutableMapOf<ModelRole, Pair<String, Pair<Long, String>>>()

    /**
     * Returns null only after the assigned model has generated non-empty text.
     * Otherwise returns a user-readable reason that can be shown as
     * "Not connected" instead of incorrectly reporting "Ready".
     */
    suspend fun verify(
        context: Context,
        assignmentStore: ModelAssignmentStore,
        role: ModelRole,
        expectedAssignment: ModelAssignment
    ): String? = probeMutex.withLock {
        val fingerprint = fingerprint(expectedAssignment)

        val currentAssignments = try {
            assignmentStore.assignments.first()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            return@withLock exception.message
                ?: "Could not recheck the assigned model before generation."
        }

        val currentAssignment = currentAssignments[role]
        if (currentAssignment != expectedAssignment) {
            successfulAssignments.remove(role)
            failedAssignments.remove(role)
            return@withLock "The model assignment changed during its readiness check. Please try again."
        }

        if (successfulAssignments[role] == fingerprint) {
            return@withLock null
        }

        val cachedFailure = failedAssignments[role]
        if (
            cachedFailure?.first == fingerprint &&
            System.currentTimeMillis() - cachedFailure.second.first <
                FAILURE_CACHE_MILLIS
        ) {
            return@withLock cachedFailure.second.second
        }

        val snapshotFingerprint = currentAssignments.entries
            .sortedBy { it.key.name }
            .joinToString(";") { (_, assignment) -> fingerprint(assignment) }

        val activeSwapper = if (
            probeSwapper == null ||
            probeSnapshotFingerprint != snapshotFingerprint
        ) {
            try {
                probeSwapper?.shutdown()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                // A previous probe manager may already have been closed.
            }

            LlamaModelSwapper(
                context = context.applicationContext,
                assignmentStore = assignmentStore
            ).also { replacement ->
                probeSwapper = replacement
                probeSnapshotFingerprint = snapshotFingerprint
            }
        } else {
            probeSwapper!!
        }

        val generationResult = try {
            activeSwapper.generate(
                role = role,
                prompt = "SocialSim local model health check. Reply with one short word only: READY.",
                maxTokens = PROBE_MAX_TOKENS,
                contextSize = PROBE_CONTEXT_SIZE
            ).getOrThrow()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            val reason = exception.message
                ?: exception.javaClass.simpleName
                ?: "Unknown local inference error."
            failedAssignments[role] =
                fingerprint to (System.currentTimeMillis() to reason)
            return@withLock "The assigned model could not generate a response: $reason"
        }

        if (generationResult.none { it.isLetterOrDigit() }) {
            val reason = "The model loaded, but its generation test returned empty or unusable text."
            failedAssignments[role] =
                fingerprint to (System.currentTimeMillis() to reason)
            return@withLock reason
        }

        val latestAssignment = try {
            assignmentStore.assignments.first()[role]
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            null
        }

        if (latestAssignment != expectedAssignment) {
            successfulAssignments.remove(role)
            failedAssignments.remove(role)
            return@withLock "The model assignment changed while the generation test was running. Please try again."
        }

        successfulAssignments[role] = fingerprint
        failedAssignments.remove(role)
        null
    }

    private fun fingerprint(assignment: ModelAssignment): String =
        listOf(
            assignment.role.name,
            assignment.fileUri,
            assignment.displayName,
            assignment.fileSizeBytes.toString()
        ).joinToString("|")
}
