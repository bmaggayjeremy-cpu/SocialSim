package com.socialsim.app.ai.autonomy

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.AutonomySettingsStore
import kotlinx.coroutines.flow.first

/**
 * Checks character eligibility and prepares a bounded
 * catch-up plan for the current autonomy cycle.
 *
 * Actual AI-generated actions are not performed yet.
 */
class AutonomyWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {

        val settingsStore =
            AutonomySettingsStore(applicationContext)

        val settings =
            settingsStore.settings.first()

        // Global pause always takes priority.
        if (!settings.isEnabled) {
            return Result.success(
                workDataOf(
                    "autonomy_enabled" to false,
                    "eligible_character_count" to 0,
                    "catch_up_simulated" to false,
                    "catch_up_action_budget" to 0
                )
            )
        }

        val database =
            AppDatabase.getDatabase(applicationContext)

        val characters =
            database.characterDao()
                .getAll()
                .first()

        val eligibleCharacterIds =
            mutableListOf<String>()

        for (character in characters) {

            if (!character.isActive) {
                continue
            }

            if (character.isPaused) {
                continue
            }

            val characterEnabled =
                settingsStore
                    .characterAutonomyEnabled(character.id)
                    .first()

            if (!characterEnabled) {
                continue
            }

            eligibleCharacterIds.add(character.id)
        }

        val catchUpPlan =
            CatchUpSimulator(applicationContext).createPlan(
                settings = settings,
                eligibleCharacterCount = eligibleCharacterIds.size
            )

        return Result.success(
            workDataOf(
                "autonomy_enabled" to true,

                "eligible_character_count" to
                    catchUpPlan.eligibleCharacterCount,

                "catch_up_simulated" to
                    catchUpPlan.shouldSimulate,

                "catch_up_elapsed_ms" to
                    catchUpPlan.elapsedMillis,

                "catch_up_simulated_ms" to
                    catchUpPlan.simulatedMillis,

                "catch_up_skipped_ms" to
                    catchUpPlan.skippedMillis,

                "catch_up_action_budget" to
                    catchUpPlan.actionBudget
            )
        )
    }
}
