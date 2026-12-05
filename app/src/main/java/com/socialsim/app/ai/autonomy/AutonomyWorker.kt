
package com.socialsim.app.ai.autonomy

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.AutonomySettingsStore
import com.socialsim.app.notifications.SocialNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Executes bounded autonomous AI actions.
 *
 * Includes:
 * - Personalized social actions.
 * - Direct-message emoji reactions.
 * - Media-aware comments using photo/video metadata and captions.
 *
 * The catch-up checkpoint advances only after scheduled actions
 * complete successfully.
 */
class AutonomyWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {

        val context = applicationContext

        val settingsStore =
            AutonomySettingsStore(context)

        val catchUpSimulator =
            CatchUpSimulator(context)

        var modelSwapper: LlamaModelSwapper? = null

        try {

            // -------------------------------------------------
            // 1. GLOBAL PAUSE CHECK
            // -------------------------------------------------

            var settings =
                settingsStore.settings.first()

            if (!settings.isEnabled) {

                catchUpSimulator.resetCheckpoint()

                return Result.success(
                    workDataOf(
                        "autonomy_enabled" to false,
                        "actions_attempted" to 0,
                        "actions_succeeded" to 0,
                        "dm_reactions_saved" to 0,
                        "media_reactions_saved" to 0,
                        "checkpoint_advanced" to false
                    )
                )
            }

            val database =
                AppDatabase.getDatabase(context)

            // -------------------------------------------------
            // 2. FIND ELIGIBLE CHARACTERS
            // -------------------------------------------------

            val characters =
                database.characterDao()
                    .getAll()
                    .first()

            val eligibleCharacterIds =
                mutableListOf<String>()

            for (character in characters) {

                if (!character.isActive) continue
                if (character.isPaused) continue

                val characterEnabled =
                    settingsStore
                        .characterAutonomyEnabled(character.id)
                        .first()

                if (!characterEnabled) continue

                eligibleCharacterIds.add(character.id)
            }

            // -------------------------------------------------
            // 3. CREATE BOUNDED CATCH-UP PLAN
            // -------------------------------------------------

            val catchUpPlan =
                catchUpSimulator.createPlan(
                    settings = settings,
                    eligibleCharacterCount =
                        eligibleCharacterIds.size
                )

            if (
                !catchUpPlan.shouldSimulate ||
                catchUpPlan.actionBudget <= 0 ||
                eligibleCharacterIds.isEmpty()
            ) {
                return Result.success(
                    workDataOf(
                        "autonomy_enabled" to true,
                        "eligible_character_count" to
                            catchUpPlan.eligibleCharacterCount,
                        "catch_up_simulated" to false,
                        "catch_up_elapsed_ms" to
                            catchUpPlan.elapsedMillis,
                        "catch_up_simulated_ms" to
                            catchUpPlan.simulatedMillis,
                        "catch_up_skipped_ms" to
                            catchUpPlan.skippedMillis,
                        "catch_up_action_budget" to
                            catchUpPlan.actionBudget,
                        "actions_attempted" to 0,
                        "actions_succeeded" to 0,
                        "dm_reactions_saved" to 0,
                        "media_reactions_saved" to 0,
                        "checkpoint_advanced" to false
                    )
                )
            }

            // -------------------------------------------------
            // 4. CREATE SHARED MODEL ENGINES
            // -------------------------------------------------

            val assignmentStore =
                ModelAssignmentStore(context)

            modelSwapper =
                LlamaModelSwapper(
                    context = context,
                    assignmentStore = assignmentStore
                )

            val actionEngine =
                AutonomousAIActionEngine(
                    database = database,
                    modelSwapper = modelSwapper
                )

            val dmReactionEngine =
                DirectMessageAIReactionEngine(
                    database = database,
                    modelSwapper = modelSwapper
                )

            val mediaReactionEngine =
                MediaAwarePostReactionEngine(
                    database = database,
                    modelSwapper = modelSwapper
                )

            // -------------------------------------------------
            // 5. EXECUTE THE ACTION BUDGET
            // -------------------------------------------------

            var actionsAttempted = 0
            var actionsSucceeded = 0
            var dmReactionsSaved = 0
            var mediaReactionsSaved = 0

            val actionBudget =
                catchUpPlan.actionBudget

            for (index in 0 until actionBudget) {

                // Recheck global pause before every action.
                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                // Round-robin distribution prevents one character
                // from monopolizing the entire action budget.
                val characterId =
                    eligibleCharacterIds[
                        index % eligibleCharacterIds.size
                    ]

                val character =
                    database.characterDao()
                        .getById(characterId)
                        ?: continue

                if (!character.isActive || character.isPaused) {
                    continue
                }

                val characterEnabled =
                    settingsStore
                        .characterAutonomyEnabled(characterId)
                        .first()

                if (!characterEnabled) {
                    continue
                }

                // Recheck global pause before model generation.
                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                actionsAttempted++

                // -------------------------------------------------
                // 5A. NORMAL AUTONOMOUS SOCIAL ACTION
                // -------------------------------------------------

                val actionResult =
                    actionEngine.performOneAction(characterId)
                        .getOrElse { exception ->
                            throw exception
                        }

                if (actionResult.performed) {
                    actionsSucceeded++
                }

                // -------------------------------------------------
                // 5B. RECHECK GLOBAL AUTONOMY
                // -------------------------------------------------

                settings =
                    settingsStore.settings.first()

                if (!settings.isEnabled) {

                    catchUpSimulator.resetCheckpoint()

                    return Result.success(
                        workDataOf(
                            "autonomy_enabled" to false,
                            "actions_attempted" to actionsAttempted,
                            "actions_succeeded" to actionsSucceeded,
                            "dm_reactions_saved" to dmReactionsSaved,
                            "media_reactions_saved" to mediaReactionsSaved,
                            "checkpoint_advanced" to false
                        )
                    )
                }

                // -------------------------------------------------
                // 5C. CHECK CHARACTER ELIGIBILITY
                // -------------------------------------------------

                val latestCharacter =
                    database.characterDao()
                        .getById(characterId)

                if (
                    latestCharacter != null &&
                    latestCharacter.isActive &&
                    !latestCharacter.isPaused
                ) {

                    val reactionAutonomyEnabled =
                        settingsStore
                            .characterAutonomyEnabled(characterId)
                            .first()

                    if (reactionAutonomyEnabled) {

                        // -----------------------------------------
                        // 5D. DIRECT-MESSAGE EMOJI REACTION
                        // -----------------------------------------

                        try {

                            val reactionSaved =
                                dmReactionEngine
                                    .reactToLatestIncomingMessage(
                                        characterId
                                    )

                            if (reactionSaved) {
                                dmReactionsSaved++
                            }

                        } catch (
                            exception: CancellationException
                        ) {
                            throw exception

                        } catch (_: Exception) {
                            // A DM reaction failure does not invalidate
                            // the character's completed social action.
                        }

                        // -----------------------------------------
                        // 5E. MEDIA-AWARE POST REACTION
                        // -----------------------------------------

                        /*
                         * Recheck global and individual autonomy after
                         * the DM reaction model call. The user may have
                         * paused the simulation during generation.
                         */

                        val mediaSettings =
                            settingsStore.settings.first()

                        val mediaCharacter =
                            database.characterDao()
                                .getById(characterId)

                        if (
                            mediaSettings.isEnabled &&
                            mediaCharacter != null &&
                            mediaCharacter.isActive &&
                            !mediaCharacter.isPaused
                        ) {

                            val mediaAutonomyEnabled =
                                settingsStore
                                    .characterAutonomyEnabled(characterId)
                                    .first()

                            if (mediaAutonomyEnabled) {

                                try {

                                    val mediaReactionSaved =
                                        mediaReactionEngine
                                            .reactToRelevantMediaPost(
                                                characterId
                                            )

                                    if (mediaReactionSaved) {
                                        mediaReactionsSaved++
                                    }

                                } catch (
                                    exception: CancellationException
                                ) {
                                    throw exception

                                } catch (_: Exception) {
                                    /*
                                     * A media reaction failure does
                                     * not invalidate an otherwise
                                     * successful autonomy action.
                                     * A later cycle can try again.
                                     */
                                }
                            }
                        }
                    }
                }

                // -------------------------------------------------
                // 5F. NOTIFY ABOUT NORMAL AUTONOMOUS ACTIVITY
                // -------------------------------------------------

                if (
                    actionResult.performed &&
                    (
                        actionResult.actionType == "POST" ||
                        actionResult.actionType == "COMMENT"
                    )
                ) {
                    SocialNotificationManager.notifyCharacterActivity(
                        characterName = character.displayName,
                        activityType = actionResult.actionType,
                        detail = actionResult.detail,
                        notificationKey =
                            "${characterId}_${System.currentTimeMillis()}"
                    )
                }
            }

            // -------------------------------------------------
            // 6. FINAL GLOBAL PAUSE CHECK
            // -------------------------------------------------

            settings =
                settingsStore.settings.first()

            if (!settings.isEnabled) {

                catchUpSimulator.resetCheckpoint()

                return Result.success(
                    workDataOf(
                        "autonomy_enabled" to false,
                        "actions_attempted" to actionsAttempted,
                        "actions_succeeded" to actionsSucceeded,
                        "dm_reactions_saved" to dmReactionsSaved,
                        "media_reactions_saved" to mediaReactionsSaved,
                        "checkpoint_advanced" to false
                    )
                )
            }

            // -------------------------------------------------
            // 7. COMMIT THE CATCH-UP CHECKPOINT
            // -------------------------------------------------

            if (actionsAttempted > 0) {
                catchUpSimulator.completeCycle()
            }

            return Result.success(
                workDataOf(
                    "autonomy_enabled" to true,
                    "eligible_character_count" to
                        eligibleCharacterIds.size,
                    "catch_up_simulated" to
                        catchUpPlan.shouldSimulate,
                    "catch_up_elapsed_ms" to
                        catchUpPlan.elapsedMillis,
                    "catch_up_simulated_ms" to
                        catchUpPlan.simulatedMillis,
                    "catch_up_skipped_ms" to
                        catchUpPlan.skippedMillis,
                    "catch_up_action_budget" to
                        catchUpPlan.actionBudget,
                    "actions_attempted" to actionsAttempted,
                    "actions_succeeded" to actionsSucceeded,
                    "dm_reactions_saved" to dmReactionsSaved,
                    "media_reactions_saved" to mediaReactionsSaved,
                    "checkpoint_advanced" to
                        (actionsAttempted > 0)
                )
            )

        } catch (exception: CancellationException) {

            // WorkManager cancellation must remain cancellation.
            // Do not advance the checkpoint.
            throw exception

        } catch (_: Exception) {

            // A failed normal action leaves the previous checkpoint
            // intact so WorkManager can retry the cycle.
            return Result.retry()

        } finally {

            // Release the active model when this worker finishes.
            try {
                modelSwapper?.shutdown()
            } catch (_: Exception) {
                // Cleanup failure must not alter the action result.
            }
        }
    }
}
 
