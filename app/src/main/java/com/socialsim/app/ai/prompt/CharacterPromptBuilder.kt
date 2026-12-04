package com.socialsim.app.ai.prompt

import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.RelationshipDao
import kotlinx.coroutines.flow.first

/**
 * Loads the local character data needed for a prompt and passes it
 * to PromptTemplate.
 *
 * This class does not generate AI responses itself.
 * The resulting prompt can be passed to LlamaModelSwapper.generate().
 */
class CharacterPromptBuilder(
    private val characterDao: CharacterDao,
    private val relationshipDao: RelationshipDao,
    private val memoryManager: CharacterMemoryManager
) {

    suspend fun buildPrompt(
        characterId: String,
        modelRole: ModelRole,
        currentUserMessage: String,
        recentMessages: List<CharacterPromptMessage> = emptyList(),
        interactionContext: String = "",
        maximumRecentMessages: Int = 12,
        maximumMemoriesPerLayer: Int = 10
    ): String {

        require(characterId.isNotBlank()) {
            "A character ID is required."
        }

        require(currentUserMessage.isNotBlank()) {
            "The current user message cannot be empty."
        }

        require(modelRole.usesGguf) {
            "Image generation does not use conversational prompts."
        }

        require(maximumRecentMessages >= 0) {
            "The recent message limit cannot be negative."
        }

        require(maximumMemoriesPerLayer >= 1) {
            "The memory limit must be at least one per layer."
        }

        val character = characterDao.getById(characterId)
            ?: throw IllegalArgumentException(
                "Character not found: $characterId"
            )

        when (modelRole) {
            ModelRole.MAJOR_SOCIAL -> {
                require(character.isMajorCharacter) {
                    "Major Character Social AI can only build prompts for major characters."
                }
            }

            ModelRole.NPC_SOCIAL -> {
                require(!character.isMajorCharacter) {
                    "NPC Social AI can only build prompts for NPCs."
                }
            }

            ModelRole.ROLEPLAY -> {
                // Roleplay can be used with either character type.
            }

            ModelRole.IMAGE_GENERATION -> {
                throw IllegalArgumentException(
                    "Image generation does not use conversational prompts."
                )
            }
        }

        /*
         * The memory manager excludes PRIVATE_DIARY by default.
         * This builder deliberately does not expose an option to include it.
         */
        val memoryContext =
            memoryManager.buildMemoryContext(
                characterId = characterId,
                includePrivateDiary = false,
                maximumMemoriesPerLayer = maximumMemoriesPerLayer
            )

        /*
         * The current relationship schema stores directional records.
         * We include outgoing relationships for this character.
         */
        val relationshipRecords =
            relationshipDao.getOutgoing(characterId).first()

        val promptRelationships =
            relationshipRecords.map { relationship ->

                val targetCharacter =
                    characterDao.getById(relationship.toCharacterId)

                CharacterPromptRelationship(
                    targetCharacterId = relationship.toCharacterId,
                    targetDisplayName = targetCharacter?.displayName
                        ?: "Unknown character",
                    relationshipLabel = relationship.relationshipLabel,
                    customLabel = relationship.customLabel,
                    friendshipScore = relationship.friendshipScore,
                    romanceScore = relationship.romanceScore,
                    rivalryScore = relationship.rivalryScore,
                    conflictScore = relationship.conflictScore,
                    isOfficiallyDating = relationship.isOfficiallyDating,
                    isMarried = relationship.isMarried,
                    isFrozen = relationship.isFrozen
                )
            }

        /*
         * The caller supplies recent messages because the existing
         * conversation database does not directly associate character
         * IDs with conversation participants.
         *
         * The supplied list should be in chronological order.
         */
        val selectedRecentMessages =
            if (maximumRecentMessages == 0) {
                emptyList()
            } else {
                recentMessages
                    .filter {
                        it.speaker.isNotBlank() &&
                            it.content.isNotBlank()
                    }
                    .takeLast(maximumRecentMessages)
            }

        val promptContext = CharacterPromptContext(
            character = character,
            modelRole = modelRole,
            memoryContext = memoryContext,
            relationships = promptRelationships,
            recentMessages = selectedRecentMessages,
            currentUserMessage = currentUserMessage.trim(),
            interactionContext = interactionContext.trim()
        )

        return PromptTemplate.render(promptContext)
    }
}
