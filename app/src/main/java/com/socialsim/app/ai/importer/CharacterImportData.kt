package com.socialsim.app.ai.importer

/**
 * A temporary, editable representation of a character read from an external file.
 * This model is never persisted directly. Character Creator turns it into form values,
 * and the user must explicitly press Save before a CharacterEntity is created.
 */
data class CharacterImportData(
    val username: String = "",
    val displayName: String = "",
    val age: Int? = null,
    val bio: String = "",
    val gender: String = "",
    val sexuality: String = "",
    val maritalStatus: String = "",
    val personality: String = "",
    val background: String = "",
    val likes: String = "",
    val dislikes: String = "",
    val additionalTraits: String = "",
    val sourceFormat: String = "Unknown",
    val warnings: List<String> = emptyList()
)
