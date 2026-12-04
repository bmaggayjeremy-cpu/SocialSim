package com.socialsim.app.data.repository

import com.socialsim.app.ai.relationship.RelationshipEngine
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.MemoryDao
import com.socialsim.app.data.dao.RelationshipDao
import com.socialsim.app.data.entity.MemoryEntity
import com.socialsim.app.data.entity.RelationshipEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class RelationshipRepository(
    private val characterDao: CharacterDao,
    private val relationshipDao: RelationshipDao,
    private val memoryDao: MemoryDao
) {

    fun observeCharacters() = characterDao.getAll()

    fun observeOutgoingRelationships(
        characterId: String
    ): Flow<List<RelationshipEntity>> {
        return relationshipDao.getOutgoing(characterId)
    }

    suspend fun getRelationship(
        fromCharacterId: String,
        toCharacterId: String
    ): RelationshipEntity? {
        validateCharacterPair(fromCharacterId, toCharacterId)

        return relationshipDao.getBetween(
            fromId = fromCharacterId,
            toId = toCharacterId
        )
    }

    suspend fun saveManualRelationship(
        fromCharacterId: String,
        toCharacterId: String,
        friendshipScore: Double,
        romanceScore: Double,
        rivalryScore: Double,
        conflictScore: Double,
        customLabel: String,
        isOfficiallyDating: Boolean,
        isMarried: Boolean
    ): RelationshipEntity {
        validateCharacterPair(fromCharacterId, toCharacterId)

        val current = relationshipDao.getBetween(
            fromId = fromCharacterId,
            toId = toCharacterId
        ) ?: RelationshipEntity(
            fromCharacterId = fromCharacterId,
            toCharacterId = toCharacterId
        )

        val updated = RelationshipEngine.applyManualScores(
            current = current,
            friendshipScore = friendshipScore,
            romanceScore = romanceScore,
            rivalryScore = rivalryScore,
            conflictScore = conflictScore,
            customLabel = customLabel,
            isOfficiallyDating = isOfficiallyDating,
            isMarried = isMarried
        )

        relationshipDao.insert(updated)
        return updated
    }

    suspend fun setAutomaticMode(
        fromCharacterId: String,
        toCharacterId: String,
        enabled: Boolean
    ): RelationshipEntity {
        validateCharacterPair(fromCharacterId, toCharacterId)

        val current = getOrCreate(fromCharacterId, toCharacterId)

        val updated = current.copy(
            isAutomatic = enabled,
            updatedAt = System.currentTimeMillis()
        )

        relationshipDao.insert(updated)
        return updated
    }

    suspend fun setFrozen(
        fromCharacterId: String,
        toCharacterId: String,
        frozen: Boolean
    ): RelationshipEntity {
        validateCharacterPair(fromCharacterId, toCharacterId)

        val current = getOrCreate(fromCharacterId, toCharacterId)

        val updated = current.copy(
            isFrozen = frozen,
            updatedAt = System.currentTimeMillis()
        )

        relationshipDao.insert(updated)
        return updated
    }

    /**
     * Applies one automatic interaction to a directional relationship.
     *
     * The note is saved to the first character's RELATIONSHIP memory layer.
     * Private diary entries are never created or modified here.
     */
    suspend fun applyAutomaticInteraction(
        fromCharacterId: String,
        toCharacterId: String,
        friendshipDelta: Double = 0.0,
        romanceDelta: Double = 0.0,
        rivalryDelta: Double = 0.0,
        conflictDelta: Double = 0.0,
        memoryNote: String
    ): RelationshipEntity {
        validateCharacterPair(fromCharacterId, toCharacterId)

        require(memoryNote.isNotBlank()) {
            "A short interaction note is required."
        }

        val current = getOrCreate(fromCharacterId, toCharacterId)

        val updated = RelationshipEngine.applyChanges(
            current = current,
            friendshipDelta = friendshipDelta,
            romanceDelta = romanceDelta,
            rivalryDelta = rivalryDelta,
            conflictDelta = conflictDelta
        )

        relationshipDao.insert(updated)

        memoryDao.insert(
            MemoryEntity(
                id = UUID.randomUUID().toString(),
                characterId = fromCharacterId,
                memoryType = "RELATIONSHIP",
                content = memoryNote.trim(),
                relatedCharacterId = toCharacterId,
                importance = 20
            )
        )

        return updated
    }

    private suspend fun getOrCreate(
        fromCharacterId: String,
        toCharacterId: String
    ): RelationshipEntity {
        return relationshipDao.getBetween(
            fromId = fromCharacterId,
            toId = toCharacterId
        ) ?: RelationshipEntity(
            fromCharacterId = fromCharacterId,
            toCharacterId = toCharacterId
        )
    }

    private suspend fun validateCharacterPair(
        fromCharacterId: String,
        toCharacterId: String
    ) {
        require(fromCharacterId.isNotBlank()) {
            "Select the first character."
        }

        require(toCharacterId.isNotBlank()) {
            "Select the second character."
        }

        require(fromCharacterId != toCharacterId) {
            "A character cannot have a relationship with themselves."
        }

        require(characterDao.getById(fromCharacterId) != null) {
            "The first character could not be found."
        }

        require(characterDao.getById(toCharacterId) != null) {
            "The second character could not be found."
        }
    }
}
