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
 * The catch-up checkpoint is advanced only after all
 * scheduled action attempts have completed successfully.
 *
 * AI direct-message reactions are evaluated after each
 * character's scheduled action, using the character's
 * assigned social model and personality context.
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
                        "checkpoint_advanced" to false
                    )
                )
            }

            // -------------------------------------------------
            // 4. CREATE THE SHARED MODEL SWAPPER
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

            val reactionEngine =
                DirectMessageAIReactionEngine(
                    database = database,
                    modelSwapper = modelSwapper
                )

            // -------------------------------------------------
            // 5. EXECUTE THE ACTION BUDGET
            // -------------------------------------------------

            var actionsAttempted = 0
            var actionsSucceeded = 0
            var dmReactionsSaved = 0

            val actionBudget =
                catchUpPlan.actionBudget

            for (index in 0 until actionBudget) {

                // Check global pause again before every action.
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

                // Recheck the character's current database state.
                val character =
                    database.characterDao()
                        .getById(characterId)
                        ?: continue

                if (!character.isActive || character.isPaused) {
                    continue
                }

                // Recheck the individual autonomy setting.
                val characterEnabled =
                    settingsStore
                        .characterAutonomyEnabled(characterId)
                        .first()

                if (!characterEnabled) {
                    continue
                }

                // A character may have been paused while the
                // previous character's model was generating.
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
                            "checkpoint_advanced" to false
                        )
                    )
                }

                actionsAttempted++

                // A successful Result means the engine completed
                // its action decision, including a legitimate NONE.
                // A failed Result must prevent checkpoint advancement.
                val actionResult =
                    actionEngine.performOneAction(characterId)
                        .getOrElse { exception ->
                            throw exception
                        }

                if (actionResult.performed) {
                    actionsSucceeded++
                }

                // -------------------------------------------------
                // 5A. CHECK FOR AN INCOMING HUMAN DM
                // -------------------------------------------------

                /*
                 * Recheck global autonomy after the action.
                 * Do not begin a reaction if the user paused
                 * the simulation while the action was generating.
                 */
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
                            "checkpoint_advanced" to false
                        )
                    )
                }

                /*
                 * Recheck the character's current state and
                 * individual autonomy setting before reacting.
                 */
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

                        try {

                            /*
                             * The reaction engine:
                             * - finds the newest unprocessed incoming
                             *   human message for this character;
                             * - uses the character's assigned social
                             *   model and personality context;
                             * - chooses an approved emoji or NONE;
                             * - saves the decision as a hidden
                             *   reaction event in the existing
                             *   direct_messages table.
                             */
                            val reactionSaved =
                                reactionEngine
                                    .reactToLatestIncomingMessage(
                                        characterId
                                    )

                            if (reactionSaved) {
                                dmReactionsSaved++
                            }

                        } catch (
                            exception: CancellationException
                        ) {
                            // WorkManager cancellation must remain
                            // cancellation, not a swallowed error.
                            throw exception

                        } catch (_: Exception) {
                            /*
                             * A reaction failure must not invalidate
                             * an otherwise successful autonomy action.
                             * A later cycle may retry the reaction.
                             */
                        }
                    }
                }

                // -------------------------------------------------
                // 5B. NOTIFY ABOUT AUTONOMOUS ACTIVITY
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
                        "checkpoint_advanced" to false
                    )
                )
            }

            // -------------------------------------------------
            // 7. COMMIT THE CATCH-UP CHECKPOINT
            // -------------------------------------------------

            // No checkpoint advancement occurs before this point.
            // Any thrown action error above causes a retry instead.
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
                    "checkpoint_advanced" to
                        (actionsAttempted > 0)
                )
            )

        } catch (exception: CancellationException) {

            // WorkManager cancellation must remain cancellation.
            // Do not advance the checkpoint.
            throw exception

        } catch (exception: Exception) {

            // A failed action leaves the previous checkpoint intact.
            // WorkManager can retry the cycle.
            return Result.retry()

        } finally {

            // Release the active model when this worker finishes.
            // The next worker can load whichever role it needs.
            try {
                modelSwapper?.shutdown()
            } catch (_: Exception) {
                // Cleanup failure must not alter the action result.
            }
        }
    }
}
