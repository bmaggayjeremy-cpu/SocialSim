package com.socialsim.app.ai.importer

import com.socialsim.app.data.validation.CharacterValidator

data class CharacterImportValidation(
    val isValid: Boolean,
    val errors: List<String>,
    val warnings: List<String>
)

object CharacterImportValidator {

    /**
     * Validates the minimum information needed to place an import into Character Creator.
     * The regular CharacterValidator remains the final authority when the user saves.
     */
    fun validate(data: CharacterImportData): CharacterImportValidation {
        val username = data.username.trim()
        val displayName = data.displayName.trim()
        val age = data.age ?: 18

        val errors = mutableListOf<String>()
        val warnings = data.warnings.toMutableList()

        if (displayName.isBlank()) {
            errors.add("The imported file does not contain a character name.")
        }

        if (username.isBlank()) {
            errors.add("A username could not be generated from the imported character.")
        }

        if (data.age == null) {
            warnings.add("No valid age was found. The creator will use age 18 as a starting value.")
        }

        val standard = CharacterValidator.validate(
            username = username,
            displayName = displayName,
            age = age
        )

        errors.addAll(standard.errors)

        return CharacterImportValidation(
            isValid = errors.isEmpty(),
            errors = errors.distinct(),
            warnings = warnings.distinct()
        )
    }
}
