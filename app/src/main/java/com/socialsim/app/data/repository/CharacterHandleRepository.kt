package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import kotlinx.coroutines.flow.first

class CharacterHandleRepository(
    private val database: AppDatabase
) {

    suspend fun createCharacter(character: CharacterEntity) {
        val handle = validateAndNormalizeHandle(character.username)

        validateDisplayName(character.displayName)

        database.withTransaction {
            ensureHandleAvailable(
                handle = handle,
                currentCharacterId = null,
                linkedAccountId = null
            )

            val now = System.currentTimeMillis()

            val normalizedCharacter = character.copy(
                username = handle,
                updatedAt = now
            )

            database.characterDao().insert(normalizedCharacter)

            synchronizeLinkedAIAccount(normalizedCharacter)
        }
    }

    suspend fun updateCharacter(character: CharacterEntity) {
        val handle = validateAndNormalizeHandle(character.username)

        validateDisplayName(character.displayName)

        database.withTransaction {
            val link = database.characterAccountLinkDao()
                .getByCharacterId(character.id)
                ?: throw IllegalStateException(
                    "This character does not have its required AI account link."
                )

            ensureHandleAvailable(
                handle = handle,
                currentCharacterId = character.id,
                linkedAccountId = link.accountId
            )

            val now = System.currentTimeMillis()

            val normalizedCharacter = character.copy(
                username = handle,
                updatedAt = now
            )

            database.characterDao().update(normalizedCharacter)

            synchronizeLinkedAIAccount(normalizedCharacter)
        }
    }

    private suspend fun ensureHandleAvailable(
        handle: String,
        currentCharacterId: String?,
        linkedAccountId: String?
    ) {
        val accounts = database.accountDao()
            .getAll()
            .first()

        val characters = database.characterDao()
            .getAll()
            .first()

        val accountCollision = accounts.any { account ->
            account.id != linkedAccountId &&
                SocialHandleRules.normalize(account.username) == handle
        }

        val characterCollision = characters.any { character ->
            character.id != currentCharacterId &&
                SocialHandleRules.normalize(character.username) == handle
        }

        if (accountCollision || characterCollision) {
            throw IllegalArgumentException(
                "@$handle is already taken. Please choose another handle."
            )
        }
    }

    private suspend fun synchronizeLinkedAIAccount(
        character: CharacterEntity
    ) {
        val link = database.characterAccountLinkDao()
            .getByCharacterId(character.id)
            ?: throw IllegalStateException(
                "SocialSim could not find the character's linked account."
            )

        val account = database.accountDao()
            .getById(link.accountId)
            ?: throw IllegalStateException(
                "The character's linked AI account could not be found."
            )

        require(account.accountType.equals("AI", ignoreCase = true)) {
            "The character link does not point to an AI account."
        }

        database.accountDao().update(
            account.copy(
                username = character.username,
                displayName = character.displayName,
                bio = character.bio,
                accountType = "AI",
                isMain = false,
                isActive = character.isActive,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun validateAndNormalizeHandle(
        rawHandle: String
    ): String {
        val normalized = SocialHandleRules.normalize(rawHandle)

        SocialHandleRules.validationMessage(normalized)?.let {
            throw IllegalArgumentException(it)
        }

        return normalized
    }

    private fun validateDisplayName(
        displayName: String
    ) {
        val cleanName = displayName.trim()

        require(cleanName.isNotBlank()) {
            "Display name is required."
        }

        require(cleanName.length <= 40) {
            "Display names can contain at most 40 characters."
        }
    }
}
