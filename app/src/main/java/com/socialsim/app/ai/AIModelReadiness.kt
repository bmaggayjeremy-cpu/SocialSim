package com.socialsim.app.ai

import android.content.Context
import android.net.Uri

import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.ai.model.ModelFileValidator
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.runtime.LlamaCppBridge
import com.socialsim.app.data.entity.CharacterEntity

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Describes whether an AI character has a usable local model/provider.
 *
 * This is deliberately separate from character presence:
 * an awake character can still be disconnected from its AI model.
 */
sealed interface AIModelReadiness {

    val role: ModelRole

    data class Ready(
        override val role: ModelRole,
        val modelName: String
    ) : AIModelReadiness

    data class NotConnected(
        override val role: ModelRole,
        val reason: String
    ) : AIModelReadiness

    companion object {

        /**
         * Validates the assignment, the actual selected GGUF file,
         * and the local llama.cpp provider.
         *
         * File validation intentionally uses ModelFileValidator,
         * the same validator used by ManageScreen.
         */
        suspend fun inspect(
            context: Context,
            assignmentStore: ModelAssignmentStore,
            role: ModelRole
        ): AIModelReadiness {
            val appContext = context.applicationContext

            if (!role.usesGguf) {
                return NotConnected(
                    role = role,
                    reason = "${role.displayName} is not a GGUF social model role."
                )
            }

            val assignment = try {
                assignmentStore.assignments.first()[role]
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                return NotConnected(
                    role = role,
                    reason = exception.message
                        ?: "Could not read the model assignment."
                )
            }

            if (assignment == null) {
                return NotConnected(
                    role = role,
                    reason = "No model is assigned to ${role.displayName}."
                )
            }

            if (assignment.fileUri.isBlank()) {
                return NotConnected(
                    role = role,
                    reason = "The assigned model has no accessible file URI."
                )
            }

            val validation = try {
                withContext(Dispatchers.IO) {
                    ModelFileValidator.inspect(
                        context = appContext,
                        uri = Uri.parse(assignment.fileUri)
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                return NotConnected(
                    role = role,
                    reason = exception.message
                        ?: "Could not inspect the assigned GGUF file."
                )
            }

            if (!validation.isValidGguf) {
                return NotConnected(
                    role = role,
                    reason = validation.validationMessage
                )
            }

            /*
             * A valid GGUF file alone is not sufficient.
             * Confirm that the app's native local inference provider
             * can actually be initialized.
             *
             * Initialization loads the native library only; it does
             * not load a multi-gigabyte model into RAM.
             */
            val providerResult = try {
                withContext(Dispatchers.IO) {
                    if (LlamaCppBridge.isAvailable()) {
                        Result.success(Unit)
                    } else {
                        LlamaCppBridge.initialize()
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Result.failure(exception)
            }

            val providerError = providerResult.exceptionOrNull()

            if (providerError != null) {
                return NotConnected(
                    role = role,
                    reason = providerError.message
                        ?: "The local llama.cpp provider is unavailable."
                )
            }

            val generationError = try {
                AIModelGenerationProbe.verify(
                    context = appContext,
                    assignmentStore = assignmentStore,
                    role = role,
                    expectedAssignment = assignment
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                exception.message
                    ?: "The assigned model could not complete its generation test."
            }

            if (generationError != null) {
                return NotConnected(
                    role = role,
                    reason = generationError
                )
            }

            return Ready(
                role = role,
                modelName = assignment.displayName
            )
        }

        /**
         * Uses the same role selection as the autonomy action engine:
         * Major Characters use MAJOR_SOCIAL; other characters use
         * NPC_SOCIAL.
         */
        suspend fun inspectCharacter(
            context: Context,
            assignmentStore: ModelAssignmentStore,
            character: CharacterEntity
        ): AIModelReadiness {
            val role = if (character.isMajorCharacter) {
                ModelRole.MAJOR_SOCIAL
            } else {
                ModelRole.NPC_SOCIAL
            }

            return inspect(
                context = context,
                assignmentStore = assignmentStore,
                role = role
            )
        }
    }
}
