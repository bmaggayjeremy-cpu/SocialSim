package com.socialsim.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.socialSimAutonomyDataStore by
    preferencesDataStore(
        name = "socialsim_autonomy_settings"
    )

data class AutonomySettings(
    val isEnabled: Boolean = false,
    val intervalMinutes: Int = 60,
    val catchUpEnabled: Boolean = true,
    val maxCatchUpHours: Int = 24,
    val maxActionsPerCycle: Int = 3
)

class AutonomySettingsStore(
    private val context: Context
) {

    companion object {
        const val MIN_INTERVAL_MINUTES = 15
        const val MAX_INTERVAL_MINUTES = 1440

        const val MIN_CATCH_UP_HOURS = 1
        const val MAX_CATCH_UP_HOURS = 168

        const val MIN_ACTIONS_PER_CYCLE = 1
        const val MAX_ACTIONS_PER_CYCLE = 20

        private val GLOBAL_ENABLED =
            booleanPreferencesKey("global_autonomy_enabled")

        private val INTERVAL_MINUTES =
            intPreferencesKey("autonomy_interval_minutes")

        private val CATCH_UP_ENABLED =
            booleanPreferencesKey("catch_up_enabled")

        // Preference keys use distinct names from the numeric limits.
        private val MAX_CATCH_UP_HOURS_KEY =
            intPreferencesKey("max_catch_up_hours")

        private val MAX_ACTIONS_PER_CYCLE_KEY =
            intPreferencesKey("max_actions_per_cycle")
    }

    /**
     * Observes the complete global autonomy configuration.
     *
     * Autonomy is disabled by default until the user
     * explicitly enables it.
     */
    val settings: Flow<AutonomySettings> =
        context.socialSimAutonomyDataStore.data.map { preferences ->

            AutonomySettings(
                isEnabled = preferences[GLOBAL_ENABLED] ?: false,

                intervalMinutes =
                    preferences[INTERVAL_MINUTES] ?: 60,

                catchUpEnabled =
                    preferences[CATCH_UP_ENABLED] ?: true,

                maxCatchUpHours =
                    preferences[MAX_CATCH_UP_HOURS_KEY] ?: 24,

                maxActionsPerCycle =
                    preferences[MAX_ACTIONS_PER_CYCLE_KEY] ?: 3
            )
        }

    /**
     * Enables or disables all autonomous activity.
     *
     * Disabling this setting is the global pause.
     */
    suspend fun setGlobalEnabled(enabled: Boolean) {
        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences[GLOBAL_ENABLED] = enabled
        }
    }

    /**
     * Explicit global pause.
     */
    suspend fun pauseAll() {
        setGlobalEnabled(false)
    }

    /**
     * Explicit global resume.
     *
     * Individual character pause settings and the existing
     * CharacterEntity.isPaused flag must still be respected
     * by the future scheduler.
     */
    suspend fun resumeAll() {
        setGlobalEnabled(true)
    }

    /**
     * Controls how frequently the scheduler should run.
     *
     * Accepted range: 15 minutes to 24 hours.
     */
    suspend fun setIntervalMinutes(minutes: Int) {
        require(
            minutes in MIN_INTERVAL_MINUTES..MAX_INTERVAL_MINUTES
        ) {
            "The autonomy interval must be between 15 and 1440 minutes."
        }

        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences[INTERVAL_MINUTES] = minutes
        }
    }

    /**
     * Enables or disables offline catch-up simulation.
     */
    suspend fun setCatchUpEnabled(enabled: Boolean) {
        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences[CATCH_UP_ENABLED] = enabled
        }
    }

    /**
     * Sets the maximum offline time that may be simulated.
     *
     * Accepted range: 1 hour to 7 days.
     */
    suspend fun setMaxCatchUpHours(hours: Int) {
        require(
            hours in MIN_CATCH_UP_HOURS..MAX_CATCH_UP_HOURS
        ) {
            "The catch-up limit must be between 1 and 168 hours."
        }

        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences[MAX_CATCH_UP_HOURS_KEY] = hours
        }
    }

    /**
     * Limits the number of autonomous actions allowed
     * during one future scheduler cycle.
     *
     * Accepted range: 1 to 20 actions.
     */
    suspend fun setMaxActionsPerCycle(maximum: Int) {
        require(
            maximum in MIN_ACTIONS_PER_CYCLE..MAX_ACTIONS_PER_CYCLE
        ) {
            "The action limit must be between 1 and 20."
        }

        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences[MAX_ACTIONS_PER_CYCLE_KEY] = maximum
        }
    }

    /**
     * Observes whether autonomy is enabled for one character.
     *
     * Characters are enabled by default, but global autonomy
     * must also be enabled before the scheduler can use them.
     */
    fun characterAutonomyEnabled(
        characterId: String
    ): Flow<Boolean> {

        require(characterId.isNotBlank()) {
            "A character ID is required."
        }

        val key = booleanPreferencesKey(
            "character_${characterId}_autonomy_enabled"
        )

        return context.socialSimAutonomyDataStore.data.map { preferences ->
            preferences[key] ?: true
        }
    }

    /**
     * Enables or disables autonomy for one character.
     *
     * This does not change the character's existing paused
     * state in the Room database.
     */
    suspend fun setCharacterAutonomyEnabled(
        characterId: String,
        enabled: Boolean
    ) {

        require(characterId.isNotBlank()) {
            "A character ID is required."
        }

        val key = booleanPreferencesKey(
            "character_${characterId}_autonomy_enabled"
        )

        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences[key] = enabled
        }
    }

    /**
     * Removes an individual character override.
     *
     * The character then returns to the default enabled state.
     */
    suspend fun clearCharacterAutonomyOverride(
        characterId: String
    ) {

        require(characterId.isNotBlank()) {
            "A character ID is required."
        }

        val key = booleanPreferencesKey(
            "character_${characterId}_autonomy_enabled"
        )

        context.socialSimAutonomyDataStore.edit { preferences ->
            preferences.remove(key)
        }
    }
}
