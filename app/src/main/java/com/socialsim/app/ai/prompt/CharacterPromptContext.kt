package com.socialsim.app.ai.prompt

import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.data.entity.CharacterEntity

/**
 * One recent message supplied by the conversation system.
 *
 * Messages are supplied by the caller because the current database
 * stores conversation participants as account IDs, not character IDs.
 */
data class CharacterPromptMessage(
    val speaker: String,
    val content: String
)

/**
 * A readable relationship record for prompt construction.
 */
data class CharacterPromptRelationship(
    val targetCharacterId: String,
    val targetDisplayName: String,
    val relationshipLabel: String,
    val customLabel: String,
    val friendshipScore: Double,
    val romanceScore: Double,
    val rivalryScore: Double,
    val conflictScore: Double,
    val isOfficiallyDating: Boolean,
    val isMarried: Boolean,
    val isFrozen: Boolean
)

/**
 * Complete data package used to render one character prompt.
 *
 * Private diary content is deliberately not a field in this context.
 */
data class CharacterPromptContext(
    val character: CharacterEntity,
    val modelRole: ModelRole,
    val memoryContext: String,
    val relationships: List<CharacterPromptRelationship>,
    val recentMessages: List<CharacterPromptMessage>,
    val currentUserMessage: String,
    val interactionContext: String = ""
)
