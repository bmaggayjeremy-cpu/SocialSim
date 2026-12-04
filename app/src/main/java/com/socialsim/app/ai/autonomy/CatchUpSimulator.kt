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
 * Calculates bounded catch-up plans.
 *
 * A plan is not considered completed until completeCycle()
 * is called after the future simulation work finishes.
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

        val safeNow = nowMillis.coerceAtLeast(0L)

        val previousRunAt =
            context.socialSimCatchUpDataStore.data.first()[LAST_RUN_AT]

        val eligibleCount =
            eligibleCharacterCount.coerceAtLeast(0)

        // First run establishes the starting point.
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

        // If catch-up is disabled, discard the accumulated
        // period by moving the checkpoint forward.
        if (!settings.catchUpEnabled) {
            saveCheckpoint(safeNow)

            return CatchUpPlan(
                previousRunAt = previousRunAt,
                currentRunAt = safeNow,
                elapsedMillis = elapsedMillis,
                simulatedMillis = 0L,
                skippedMillis = elapsedMillis,
                eligibleCharacterCount = eligibleCount,
                actionBudget = 0,
                shouldSimulate = false
            )
        }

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

        val permittedMillis =
            elapsedMillis.coerceAtMost(maximumCatchUpMillis)

        val skippedMillis =
            (elapsedMillis - permittedMillis).coerceAtLeast(0L)

        val shouldSimulate =
            permittedMillis > 0L &&
                eligibleCount > 0

        val actionBudget =
            if (shouldSimulate) maximumActions else 0

        // Do not advance the checkpoint here.
        // The later action-processing batch must call
        // completeCycle() after its work succeeds.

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
     * Marks the current cycle as completed.
     *
     * Future AI-action processing must call this only
     * after its bounded work has finished successfully.
     */
    suspend fun completeCycle(
        completedAtMillis: Long = System.currentTimeMillis()
    ) {
        saveCheckpoint(completedAtMillis.coerceAtLeast(0L))
    }

    /**
     * Resets the catch-up clock during a global pause.
     */
    suspend fun resetCheckpoint(
        nowMillis: Long = System.currentTimeMillis()
    ) {
        saveCheckpoint(nowMillis.coerceAtLeast(0L))
    }

    private suspend fun saveCheckpoint(
        timestamp: Long
    ) {
        context.socialSimCatchUpDataStore.edit { preferences ->
            preferences[LAST_RUN_AT] = timestamp
        }
    }
}
