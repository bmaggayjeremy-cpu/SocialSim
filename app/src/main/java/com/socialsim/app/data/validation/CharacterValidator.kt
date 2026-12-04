package com.socialsim.app.data.validation

import com.socialsim.app.data.repository.SocialHandleRules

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

        val cleanHandle = SocialHandleRules.normalize(username)
        val cleanDisplayName = displayName.trim()

        SocialHandleRules.validationMessage(cleanHandle)?.let {
            errors.add(it)
        }

        if (cleanDisplayName.isBlank()) {
            errors.add("Display name is required.")
        } else if (cleanDisplayName.length > 40) {
            errors.add("Display names can contain at most 40 characters.")
        }

        if (age !in 1..120) {
            errors.add("Age must be between 1 and 120.")
        }

        return CharacterValidationResult(
            isValid = errors.isEmpty(),
            errors = errors.distinct()
        )
    }
}
