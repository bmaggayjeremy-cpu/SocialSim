package com.socialsim.app.ai.autonomy

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.socialsim.app.data.repository.AutonomySettings
import com.socialsim.app.data.repository.AutonomySettingsStore
import kotlinx.coroutines.flow.first

private val Context.socialSimCatchUpDataStore by
    preferencesDataStore(
        name = "socialsim_catch_up_state"
    )

data class CatchUpPlan(
    val previousRunAt: Long?,
    val currentRunAt: Long,
    val elapsedMillis: Long,
    val simulatedMillis: Long,
    val skippedMillis: Long,
    val eligibleCharacterCount: Int,
    val actionBudget: Int,
    val shouldSimulate: Boolean
)

/**
 * Calculates bounded autonomous execution plans.
 *
 * Creating a plan does not complete a cycle.
 * The worker must call completeCycle() after
 * successful action execution.
 */
class CatchUpSimulator(
    private val context: Context
) {

    companion object {

        private val LAST_RUN_AT =
            longPreferencesKey("last_autonomy_run_at")

        private const val MILLIS_PER_HOUR =
            60L * 60L * 1000L
    }

    suspend fun createPlan(
        settings: AutonomySettings,
        eligibleCharacterCount: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): CatchUpPlan {

        val safeNow =
            nowMillis.coerceAtLeast(0L)

        val previousRunAt =
            context.socialSimCatchUpDataStore
                .data
                .first()[LAST_RUN_AT]

        val eligibleCount =
            eligibleCharacterCount.coerceAtLeast(0)

        // -----------------------------------------------------
        // FIRST RUN: establish the initial baseline.
        // -----------------------------------------------------

        if (previousRunAt == null) {

            saveCheckpoint(safeNow)

            return CatchUpPlan(
                previousRunAt = null,
                currentRunAt = safeNow,
                elapsedMillis = 0L,
                simulatedMillis = 0L,
                skippedMillis = 0L,
                eligibleCharacterCount = eligibleCount,
                actionBudget = 0,
                shouldSimulate = false
            )
        }

        val elapsedMillis =
            if (safeNow >= previousRunAt) {
                safeNow - previousRunAt
            } else {
                0L
            }

        // -----------------------------------------------------
        // APPLY USER-DEFINED LIMITS.
        // -----------------------------------------------------

        val maximumHours =
            settings.maxCatchUpHours.coerceIn(
                AutonomySettingsStore.MIN_CATCH_UP_HOURS,
                AutonomySettingsStore.MAX_CATCH_UP_HOURS
            )

        val maximumActions =
            settings.maxActionsPerCycle.coerceIn(
                AutonomySettingsStore.MIN_ACTIONS_PER_CYCLE,
                AutonomySettingsStore.MAX_ACTIONS_PER_CYCLE
            )

        val maximumCatchUpMillis =
            maximumHours.toLong() * MILLIS_PER_HOUR

        // -----------------------------------------------------
        // CATCH-UP DISABLED:
        // Skip offline time but still allow normal scheduled
        // autonomous activity.
        //
        // Do NOT save the checkpoint here. The worker will
        // save it only after successful action execution.
        // -----------------------------------------------------

        if (!settings.catchUpEnabled) {

            val shouldSimulate =
                eligibleCount > 0

            return CatchUpPlan(
                previousRunAt = previousRunAt,
                currentRunAt = safeNow,
                elapsedMillis = elapsedMillis,
                simulatedMillis = 0L,
                skippedMillis = elapsedMillis,
                eligibleCharacterCount = eligibleCount,
                actionBudget =
                    if (shouldSimulate) maximumActions else 0,
                shouldSimulate = shouldSimulate
            )
        }

        // -----------------------------------------------------
        // CATCH-UP ENABLED:
        // Only simulate the permitted offline window.
        // -----------------------------------------------------

        val permittedMillis =
            elapsedMillis.coerceAtMost(
                maximumCatchUpMillis
            )

        val skippedMillis =
            (elapsedMillis - permittedMillis)
                .coerceAtLeast(0L)

        val shouldSimulate =
            permittedMillis > 0L &&
                eligibleCount > 0

        val actionBudget =
            if (shouldSimulate) {
                maximumActions
            } else {
                0
            }

        // IMPORTANT:
        // Do not advance the checkpoint here.
        // The worker must complete the actions first.

        return CatchUpPlan(
            previousRunAt = previousRunAt,
            currentRunAt = safeNow,
            elapsedMillis = elapsedMillis,
            simulatedMillis = permittedMillis,
            skippedMillis = skippedMillis,
            eligibleCharacterCount = eligibleCount,
            actionBudget = actionBudget,
            shouldSimulate = shouldSimulate
        )
    }

    /**
     * Marks the current cycle as successfully completed.
     *
     * This must only be called after the worker has
     * completed its scheduled autonomous action attempts.
     */
    suspend fun completeCycle(
        completedAtMillis: Long = System.currentTimeMillis()
    ) {
        saveCheckpoint(
            completedAtMillis.coerceAtLeast(0L)
        )
    }

    /**
     * Resets the catch-up clock during a global pause.
     *
     * This prevents paused time from being simulated
     * after the user resumes autonomy.
     */
    suspend fun resetCheckpoint(
        nowMillis: Long = System.currentTimeMillis()
    ) {
        saveCheckpoint(
            nowMillis.coerceAtLeast(0L)
        )
    }

    private suspend fun saveCheckpoint(
        timestamp: Long
    ) {
        context.socialSimCatchUpDataStore.edit { preferences ->
            preferences[LAST_RUN_AT] = timestamp
        }
    }
}
