package com.socialsim.app.ai.model

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.modelAssignmentDataStore by
    preferencesDataStore(name = "socialsim_model_assignments")

data class ModelAssignment(
    val role: ModelRole,
    val fileUri: String,
    val displayName: String,
    val fileSizeBytes: Long
)

class ModelAssignmentStore(
    private val context: Context,
    private val snapshotOverride: Map<ModelRole, ModelAssignment>? = null
) {
    val assignments: Flow<Map<ModelRole, ModelAssignment>> =
        snapshotOverride?.let { kotlinx.coroutines.flow.flowOf(it) }
            ?: context.modelAssignmentDataStore.data.map { preferences ->

            ModelRole.entries
                .filter { it.usesGguf }
                .mapNotNull { role ->

                    val uri = preferences[
                        stringPreferencesKey("${role.name}_uri")
                    ] ?: return@mapNotNull null

                    val name = preferences[
                        stringPreferencesKey("${role.name}_name")
                    ] ?: "Unknown model"

                    val size = preferences[
                        longPreferencesKey("${role.name}_size")
                    ] ?: 0L

                    role to ModelAssignment(
                        role = role,
                        fileUri = uri,
                        displayName = name,
                        fileSizeBytes = size
                    )
                }
                .toMap()
        }

    suspend fun saveAssignment(
        role: ModelRole,
        fileUri: String,
        displayName: String,
        fileSizeBytes: Long
    ) {
        require(role.usesGguf) {
            "This role does not use a GGUF model file."
        }

        require(fileUri.isNotBlank()) {
            "Model file URI cannot be empty."
        }

        require(displayName.isNotBlank()) {
            "Model name cannot be empty."
        }

        require(fileSizeBytes >= 0L) {
            "File size cannot be negative."
        }

        context.modelAssignmentDataStore.edit { preferences ->

            preferences[
                stringPreferencesKey("${role.name}_uri")
            ] = fileUri

            preferences[
                stringPreferencesKey("${role.name}_name")
            ] = displayName

            preferences[
                longPreferencesKey("${role.name}_size")
            ] = fileSizeBytes
        }
    }

    suspend fun removeAssignment(role: ModelRole) {
        require(role.usesGguf) {
            "This role does not use a GGUF model file."
        }

        context.modelAssignmentDataStore.edit { preferences ->

            preferences.remove(
                stringPreferencesKey("${role.name}_uri")
            )

            preferences.remove(
                stringPreferencesKey("${role.name}_name")
            )

            preferences.remove(
                longPreferencesKey("${role.name}_size")
            )
        }
    }
}
