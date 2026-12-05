
package com.socialsim.app.data.model

/**
 * Fictional AI account presence states.
 *
 * These states describe a character's social availability.
 * They are separate from AI model readiness or loading status.
 *
 * Human accounts (MAIN and ALT) must not use this presence system.
 */
enum class CharacterPresence(
    val displayName: String,
    val description: String
) {
    /**
     * The character is awake and generally available.
     */
    ACTIVE(
        displayName = "Active",
        description = "Awake and available"
    ),

    /**
     * The character is temporarily occupied with an activity,
     * roleplay, or waking-up transition.
     */
    AWAY(
        displayName = "Away",
        description = "Temporarily away"
    ),

    /**
     * The character is within their scheduled sleep period.
     */
    OFFLINE(
        displayName = "Offline",
        description = "Sleeping"
    );

    /**
     * Stable value for storage and serialization.
     */
    val storageValue: String
        get() = name

    companion object {
        /**
         * Safely restores a presence value from storage.
         * Unknown or missing values default to ACTIVE.
         */
        fun fromStorage(value: String?): CharacterPresence {
            return entries.firstOrNull {
                it.storageValue.equals(value, ignoreCase = true)
            } ?: ACTIVE
        }
    }
}
