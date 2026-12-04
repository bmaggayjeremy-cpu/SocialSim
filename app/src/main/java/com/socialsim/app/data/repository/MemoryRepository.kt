package com.socialsim.app.data.repository

import com.socialsim.app.ai.memory.MemoryType
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.MemoryDao
import com.socialsim.app.data.entity.MemoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class MemoryRepository(
    private val memoryDao: MemoryDao,
    private val characterDao: CharacterDao
) {

    fun observeCharacterMemories(
        characterId: String
    ): Flow<List<MemoryEntity>> {
        return memoryDao.getForCharacter(characterId)
    }

    fun observeMemoriesByType(
        characterId: String,
        type: MemoryType
    ): Flow<List<MemoryEntity>> {
        return memoryDao.getByType(
            characterId = characterId,
            type = type.storageKey
        )
    }

    fun observePinnedMemories(
        characterId: String
    ): Flow<List<MemoryEntity>> {
        return memoryDao.getPinned(characterId)
    }

    fun observePrivateDiary(
        characterId: String
    ): Flow<List<MemoryEntity>> {
        return memoryDao.getPrivateDiary(characterId)
    }

    suspend fun getCharacterMemoriesNow(
        characterId: String
    ): List<MemoryEntity> {
        return memoryDao.getForCharacter(characterId).first()
    }

    suspend fun getMemoriesByTypeNow(
        characterId: String,
        type: MemoryType
    ): List<MemoryEntity> {
        return memoryDao.getByType(
            characterId = characterId,
            type = type.storageKey
        ).first()
    }

    suspend fun getPinnedMemoriesNow(
        characterId: String
    ): List<MemoryEntity> {
        return memoryDao.getPinned(characterId).first()
    }

    suspend fun getPrivateDiaryNow(
        characterId: String
    ): List<MemoryEntity> {
        return memoryDao.getPrivateDiary(characterId).first()
    }

    suspend fun saveMemory(
        characterId: String,
        type: MemoryType,
        content: String,
        importance: Int = 0,
        relatedCharacterId: String? = null,
        sourceConversationId: String? = null,
        isPinned: Boolean = false
    ): MemoryEntity {

        require(content.isNotBlank()) {
            "Memory content cannot be empty."
        }

        require(characterDao.getById(characterId) != null) {
            "The character for this memory could not be found."
        }

        if (relatedCharacterId != null) {
            require(characterDao.getById(relatedCharacterId) != null) {
                "The related character could not be found."
            }
        }

        val memory = MemoryEntity(
            characterId = characterId,
            memoryType = type.storageKey,
            content = content.trim(),
            relatedCharacterId = relatedCharacterId,
            sourceConversationId = sourceConversationId,
            importance = importance.coerceIn(0, 100),
            isPinned = isPinned || type == MemoryType.USER_PINNED
        )

        memoryDao.insert(memory)

        return memory
    }

    suspend fun updateMemory(
        memory: MemoryEntity
    ) {
        require(memory.content.isNotBlank()) {
            "Memory content cannot be empty."
        }

        require(characterDao.getById(memory.characterId) != null) {
            "The character for this memory could not be found."
        }

        val validType = MemoryType.fromStorageKey(memory.memoryType)

        require(validType != null) {
            "This memory has an unsupported memory type."
        }

        if (memory.relatedCharacterId != null) {
            require(
                characterDao.getById(memory.relatedCharacterId) != null
            ) {
                "The related character could not be found."
            }
        }

        memoryDao.update(
            memory.copy(
                content = memory.content.trim(),
                importance = memory.importance.coerceIn(0, 100),
                isPinned = memory.isPinned ||
                    validType == MemoryType.USER_PINNED,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun setMemoryPinned(
        memoryId: String,
        pinned: Boolean
    ) {
        memoryDao.setPinned(
            id = memoryId,
            pinned = pinned
        )
    }

    suspend fun deleteMemory(
        memoryId: String
    ) {
        memoryDao.deleteById(memoryId)
    }

    suspend fun deleteMemoriesByType(
        characterId: String,
        type: MemoryType
    ) {
        require(characterDao.getById(characterId) != null) {
            "The character for these memories could not be found."
        }

        memoryDao.deleteByType(
            characterId = characterId,
            type = type.storageKey
        )
    }
}
