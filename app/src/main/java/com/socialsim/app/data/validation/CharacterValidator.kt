package com.socialsim.app.data.validation

data class CharacterValidationResult(
    val isValid: Boolean,
    val errors: List<String>
)

object CharacterValidator {

    fun validate(
        username: String,
        displayName: String,
        age: Int
    ): CharacterValidationResult {

        val errors = mutableListOf<String>()

        val cleanUsername = username.trim()
        val cleanDisplayName = displayName.trim()

        if (cleanUsername.isBlank()) {
            errors.add("Username is required.")
        } else if (!USERNAME_PATTERN.matches(cleanUsername)) {
            errors.add(
                "Username must be 3–30 characters and contain only letters, numbers, periods, or underscores."
            )
        }

        if (cleanDisplayName.isBlank()) {
            errors.add("Display name is required.")
        } else if (cleanDisplayName.length > 60) {
            errors.add("Display name cannot exceed 60 characters.")
        }

        if (age !in 1..120) {
            errors.add("Age must be between 1 and 120.")
        }

        return CharacterValidationResult(
            isValid = errors.isEmpty(),
            errors = errors
        )
    }

    private val USERNAME_PATTERN =
        Regex("^[A-Za-z0-9._]{3,30}$")
}
