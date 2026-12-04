package com.socialsim.app.ai.memory

import com.socialsim.app.data.entity.MemoryEntity
import com.socialsim.app.data.repository.MemoryRepository

class CharacterMemoryManager(
    private val memoryRepository: MemoryRepository
) {

    fun observeMemories(
        characterId: String
    ) = memoryRepository.observeCharacterMemories(characterId)

    fun observeLayer(
        characterId: String,
        type: MemoryType
    ) = memoryRepository.observeMemoriesByType(
        characterId = characterId,
        type = type
    )

    fun observePinnedMemories(
        characterId: String
    ) = memoryRepository.observePinnedMemories(characterId)

    fun observePrivateDiary(
        characterId: String
    ) = memoryRepository.observePrivateDiary(characterId)

    suspend fun remember(
        characterId: String,
        type: MemoryType,
        content: String,
        importance: Int = 0,
        relatedCharacterId: String? = null,
        sourceConversationId: String? = null,
        isPinned: Boolean = false
    ): MemoryEntity {
        return memoryRepository.saveMemory(
            characterId = characterId,
            type = type,
            content = content,
            importance = importance,
            relatedCharacterId = relatedCharacterId,
            sourceConversationId = sourceConversationId,
            isPinned = isPinned
        )
    }

    suspend fun updateMemory(
        memory: MemoryEntity
    ) {
        memoryRepository.updateMemory(memory)
    }

    suspend fun pinMemory(
        memoryId: String,
        pinned: Boolean
    ) {
        memoryRepository.setMemoryPinned(
            memoryId = memoryId,
            pinned = pinned
        )
    }

    suspend fun forgetMemory(
        memoryId: String
    ) {
        memoryRepository.deleteMemory(memoryId)
    }

    suspend fun forgetLayer(
        characterId: String,
        type: MemoryType
    ) {
        memoryRepository.deleteMemoriesByType(
            characterId = characterId,
            type = type
        )
    }

    /**
     * Builds organized memory context for one character.
     *
     * Private diary entries are excluded by default.
     * A caller must explicitly set includePrivateDiary = true
     * to include them.
     *
     * This method does not send data anywhere. It only
     * returns locally stored memory text.
     */
    suspend fun buildMemoryContext(
        characterId: String,
        includePrivateDiary: Boolean = false,
        maximumMemoriesPerLayer: Int = 10
    ): String {

        require(maximumMemoriesPerLayer >= 1) {
            "The memory limit must be at least 1."
        }

        val allMemories =
            memoryRepository.getCharacterMemoriesNow(characterId)

        val orderedTypes = listOf(
            MemoryType.PERMANENT,
            MemoryType.RELATIONSHIP,
            MemoryType.IMPORTANT_EVENT,
            MemoryType.USER_PINNED,
            MemoryType.RECENT_CONVERSATION,
            MemoryType.PRIVATE_DIARY
        )

        return buildString {

            appendLine("CHARACTER MEMORY CONTEXT")

            for (type in orderedTypes) {

                if (
                    type == MemoryType.PRIVATE_DIARY &&
                    !includePrivateDiary
                ) {
                    continue
                }

                val layerMemories = allMemories
                    .filter {
                        MemoryType.fromStorageKey(it.memoryType) == type
                    }
                    .sortedWith(
                        compareByDescending<MemoryEntity> {
                            it.importance
                        }.thenByDescending {
                            it.updatedAt
                        }
                    )
                    .take(maximumMemoriesPerLayer)

                if (layerMemories.isEmpty()) {
                    continue
                }

                appendLine()
                appendLine("${type.displayName.uppercase()}:")

                layerMemories.forEach { memory ->
                    append("- ")
                    appendLine(memory.content)
                }
            }
        }.trim()
    }
}
