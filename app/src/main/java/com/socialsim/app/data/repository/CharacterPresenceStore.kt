
package com.socialsim.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.socialsim.app.data.model.CharacterPresence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val Context.characterPresenceDataStore by
    preferencesDataStore(name = "socialsim_character_presence")

/**
 * A character's configurable sleep schedule.
 *
 * Sleep schedules are stored in device-local time.
 * They are disabled until configured.
 */
data class CharacterSleepSchedule(
    val enabled: Boolean = false,
    val startTime: String = "23:00",
    val endTime: String = "07:00"
)

/**
 * Presence information exposed to the UI.
 */
data class CharacterPresenceSnapshot(
    val characterId: String,
    val presence: CharacterPresence,
    val sleepSchedule: CharacterSleepSchedule,
    val awayUntil: Long?,
    val wakeTransitionUntil: Long?,
    val wakeOverrideUntil: Long?,
    val lastEvaluatedAt: Long
)

/**
 * Stores fictional character presence and schedules using
 * Preferences DataStore. This class does not modify Room.
 */
class CharacterPresenceStore(context: Context) {

    private val appContext = context.applicationContext

    private fun scheduleEnabledKey(id: String) =
        booleanPreferencesKey("presence_${id}_sleep_enabled")

    private fun sleepStartKey(id: String) =
        stringPreferencesKey("presence_${id}_sleep_start")

    private fun sleepEndKey(id: String) =
        stringPreferencesKey("presence_${id}_sleep_end")

    private fun awayUntilKey(id: String) =
        longPreferencesKey("presence_${id}_away_until")

    private fun wakeTransitionKey(id: String) =
        longPreferencesKey("presence_${id}_wake_transition_until")

    private fun wakeOverrideKey(id: String) =
        longPreferencesKey("presence_${id}_wake_override_until")

    private fun savedPresenceKey(id: String) =
        stringPreferencesKey("presence_${id}_saved_state")

    private fun lastEvaluatedKey(id: String) =
        longPreferencesKey("presence_${id}_last_evaluated")

    companion object {
        const val WAKE_TRANSITION_MINUTES = 5L
    }

    /**
     * Observes the most recently evaluated presence state.
     */
    fun observePresence(characterId: String): Flow<CharacterPresence> {
        require(characterId.isNotBlank())

        return appContext.characterPresenceDataStore.data.map {
            CharacterPresence.fromStorage(
                it[savedPresenceKey(characterId)]
            )
        }
    }

    /**
     * Observes the saved presence and schedule information.
     */
    fun observeSnapshot(
        characterId: String
    ): Flow<CharacterPresenceSnapshot> {
        require(characterId.isNotBlank())

        return appContext.characterPresenceDataStore.data.map {
            CharacterPresenceSnapshot(
                characterId = characterId,
                presence = CharacterPresence.fromStorage(
                    it[savedPresenceKey(characterId)]
                ),
                sleepSchedule = CharacterSleepSchedule(
                    enabled = it[scheduleEnabledKey(characterId)] ?: false,
                    startTime = it[sleepStartKey(characterId)] ?: "23:00",
                    endTime = it[sleepEndKey(characterId)] ?: "07:00"
                ),
                awayUntil = it[awayUntilKey(characterId)],
                wakeTransitionUntil = it[wakeTransitionKey(characterId)],
                wakeOverrideUntil = it[wakeOverrideKey(characterId)],
                lastEvaluatedAt = it[lastEvaluatedKey(characterId)] ?: 0L
            )
        }
    }

    /**
     * Saves or updates a character's sleep schedule.
     *
     * Times must use 24-hour HH:mm format.
     * Start and end cannot be identical.
     */
    suspend fun setSleepSchedule(
        characterId: String,
        enabled: Boolean,
        startTime: String,
        endTime: String
    ) {
        require(characterId.isNotBlank())

        val start = LocalTime.parse(startTime)
        val end = LocalTime.parse(endTime)

        require(start != end) {
            "Sleep start and end times must be different."
        }

        appContext.characterPresenceDataStore.edit {
            it[scheduleEnabledKey(characterId)] = enabled
            it[sleepStartKey(characterId)] = start.toString()
            it[sleepEndKey(characterId)] = end.toString()

            // Recalculate using the new schedule.
            it.remove(wakeTransitionKey(characterId))
            it.remove(wakeOverrideKey(characterId))
        }

        refreshPresence(characterId)
    }

    /**
     * Marks a character Away until the supplied time.
     *
     * This is intended for temporary activities and roleplay.
     */
    suspend fun setAwayUntil(
        characterId: String,
        untilEpochMillis: Long
    ) {
        require(characterId.isNotBlank())
        require(untilEpochMillis > System.currentTimeMillis())

        appContext.characterPresenceDataStore.edit {
            it[awayUntilKey(characterId)] = untilEpochMillis
        }

        refreshPresence(characterId)
    }

    /**
     * Clears a temporary Away period.
     */
    suspend fun clearAway(characterId: String) {
        require(characterId.isNotBlank())

        appContext.characterPresenceDataStore.edit {
            it.remove(awayUntilKey(characterId))
        }

        refreshPresence(characterId)
    }

    /**
     * Begins a natural waking transition.
     *
     * The character remains Away for five minutes, then becomes
     * Active. The wake override lasts until the next scheduled
     * sleep start, so the character does not immediately become
     * Offline again.
     */
    suspend fun wakeUp(characterId: String) {
        require(characterId.isNotBlank())

        val now = System.currentTimeMillis()
        val preferences =
            appContext.characterPresenceDataStore.data.first()

        val schedule = CharacterSleepSchedule(
            enabled = preferences[scheduleEnabledKey(characterId)] ?: false,
            startTime = preferences[sleepStartKey(characterId)] ?: "23:00",
            endTime = preferences[sleepEndKey(characterId)] ?: "07:00"
        )

        val transitionUntil =
            now + WAKE_TRANSITION_MINUTES * 60_000L

        val overrideUntil =
            if (schedule.enabled) {
                nextSleepStartMillis(schedule, now)
            } else {
                // No configured sleep schedule: only the short
                // waking transition is necessary.
                transitionUntil
            }

        appContext.characterPresenceDataStore.edit {
            it.remove(awayUntilKey(characterId))
            it[wakeTransitionKey(characterId)] = transitionUntil
            it[wakeOverrideKey(characterId)] = overrideUntil
        }

        refreshPresence(characterId, now)
    }

    /**
     * Recalculates and saves one character's current presence.
     *
     * Priority:
     * 1. Wake-up transition: Away.
     * 2. Active wake override: Active.
     * 3. Scheduled sleep: Offline.
     * 4. Temporary activity: Away.
     * 5. Otherwise: Active.
     */
    suspend fun refreshPresence(
        characterId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): CharacterPresence {
        require(characterId.isNotBlank())

        val preferences =
            appContext.characterPresenceDataStore.data.first()

        val schedule = CharacterSleepSchedule(
            enabled = preferences[scheduleEnabledKey(characterId)] ?: false,
            startTime = preferences[sleepStartKey(characterId)] ?: "23:00",
            endTime = preferences[sleepEndKey(characterId)] ?: "07:00"
        )

        val awayUntil = preferences[awayUntilKey(characterId)]
        val wakeTransitionUntil =
            preferences[wakeTransitionKey(characterId)]
        val wakeOverrideUntil =
            preferences[wakeOverrideKey(characterId)]

        val now = LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(nowMillis),
            ZoneId.systemDefault()
        )

        val presence = when {
            wakeTransitionUntil != null &&
                nowMillis < wakeTransitionUntil -> {
                CharacterPresence.AWAY
            }

            wakeOverrideUntil != null &&
                nowMillis < wakeOverrideUntil -> {
                CharacterPresence.ACTIVE
            }

            schedule.enabled && isSleeping(now, schedule) -> {
                CharacterPresence.OFFLINE
            }

            awayUntil != null && nowMillis < awayUntil -> {
                CharacterPresence.AWAY
            }

            else -> CharacterPresence.ACTIVE
        }

        appContext.characterPresenceDataStore.edit {
            it[savedPresenceKey(characterId)] = presence.storageValue
            it[lastEvaluatedKey(characterId)] = nowMillis

            // Remove expired temporary values.
            if (awayUntil != null && nowMillis >= awayUntil) {
                it.remove(awayUntilKey(characterId))
            }

            if (
                wakeTransitionUntil != null &&
                nowMillis >= wakeTransitionUntil
            ) {
                it.remove(wakeTransitionKey(characterId))
            }

            if (
                wakeOverrideUntil != null &&
                nowMillis >= wakeOverrideUntil
            ) {
                it.remove(wakeOverrideKey(characterId))
            }
        }

        return presence
    }

    private fun isSleeping(
        now: LocalDateTime,
        schedule: CharacterSleepSchedule
    ): Boolean {
        val start = LocalTime.parse(schedule.startTime)
        val end = LocalTime.parse(schedule.endTime)
        val current = now.toLocalTime()

        return if (start < end) {
            !current.isBefore(start) && current.isBefore(end)
        } else {
            !current.isBefore(start) || current.isBefore(end)
        }
    }

    private fun nextSleepStartMillis(
        schedule: CharacterSleepSchedule,
        nowMillis: Long
    ): Long {
        val now = LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(nowMillis),
            ZoneId.systemDefault()
        )

        val start = LocalTime.parse(schedule.startTime)
        var nextStart = now.toLocalDate().atTime(start)

        if (!nextStart.isAfter(now)) {
            nextStart = nextStart.plusDays(1)
        }

        return nextStart.atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }
}
