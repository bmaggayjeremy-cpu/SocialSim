package com.socialsim.app.ai.autonomy

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.AutonomySettingsStore
import kotlinx.coroutines.flow.first

/**
 * Background worker for SocialSim autonomy.
 *
 * This batch checks which characters are eligible for
 * autonomous activity. Actual AI generation and activity
 * simulation are intentionally handled by later batches.
 */
class AutonomyWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val settingsStore = AutonomySettingsStore(
            applicationContext
        )

        val settings = settingsStore.settings.first()

        // Global pause always takes priority.
        if (!settings.isEnabled) {
            return Result.success(
                workDataOf(
                    "autonomy_enabled" to false,
                    "eligible_character_count" to 0
                )
            )
        }

        val database = AppDatabase.getDatabase(
            applicationContext
        )

        val characters = database.characterDao()
            .getAll()
            .first()

        var eligibleCharacterCount = 0

        for (character in characters) {

            // Ignore inactive characters.
            if (!character.isActive) {
                continue
            }

            // Respect the existing emergency pause.
            if (character.isPaused) {
                continue
            }

            // Respect the individual autonomy override.
            val characterEnabled =
                settingsStore
                    .characterAutonomyEnabled(character.id)
                    .first()

            if (!characterEnabled) {
                continue
            }

            eligibleCharacterCount++
        }

        return Result.success(
            workDataOf(
                "autonomy_enabled" to true,
                "eligible_character_count" to eligibleCharacterCount
            )
        )
    }
}
