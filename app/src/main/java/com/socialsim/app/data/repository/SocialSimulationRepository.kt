package com.socialsim.app.data.repository

import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.ActivityLogEntity
import com.socialsim.app.data.entity.RelationshipEntity
import kotlinx.coroutines.flow.Flow

data class SocialInteractionResult(
    val activityLogId: String,
    val relationshipUpdated: Boolean,
    val relationshipLabel: String?
)

/**
 * Coordinates character activity, relationship changes,
 * relationship memories, and activity history.
 *
 * This repository deliberately accepts character IDs rather
 * than guessing which character belongs to an account.
 *
 * It does not generate AI responses or schedule autonomous
 * activities. Those responsibilities belong to later phases.
 */
class SocialSimulationRepository(
    private val database: AppDatabase,
    private val relationshipRepository: RelationshipRepository
) {

    private val characterDao = database.characterDao()
    private val activityLogDao = database.activityLogDao()

    /**
     * Observe all recorded character and system activities.
     */
    fun observeAllActivities(): Flow<List<ActivityLogEntity>> {
        return activityLogDao.getAll()
    }

    /**
     * Observe activities belonging to one character.
     */
    fun observeCharacterActivities(
        characterId: String
    ): Flow<List<ActivityLogEntity>> {

        require(characterId.isNotBlank()) {
            "A character ID is required."
        }

        return activityLogDao.getForCharacter(characterId)
    }

    /**
     * Record an activity without changing a relationship.
     *
     * Examples:
     * - CREATED_POST
     * - LIKED_POST
     * - COMMENTED
     * - SHARED_ACTIVITY
     * - COMPLETED_ACTIVITY
     */
    suspend fun recordActivity(
        characterId: String,
        activityType: String,
        description: String,
        relatedEntityType: String? = null,
        relatedEntityId: String? = null
    ): String {

        require(characterId.isNotBlank()) {
            "Select a character for this activity."
        }

        require(activityType.isNotBlank()) {
            "An activity type is required."
        }

        require(description.isNotBlank()) {
            "An activity description is required."
        }

        require(characterDao.getById(characterId) != null) {
            "The character for this activity could not be found."
        }

        val activity = ActivityLogEntity(
            characterId = characterId,
            activityType = activityType.trim().uppercase(),
            description = description.trim(),
            relatedEntityType = relatedEntityType
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            relatedEntityId = relatedEntityId
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        )

        activityLogDao.insert(activity)

        return activity.id
    }

    /**
     * Record an interaction between two characters.
     *
     * The interaction is always added to the activity log.
     *
     * Relationship changes are applied only when the
     * actor's directional relationship is automatic
     * and not frozen.
     *
     * The existing RelationshipRepository also saves
     * the interaction note to relationship memory.
     *
     * Private diary entries are never modified.
     */
    suspend fun recordInteraction(
        actorCharacterId: String,
        targetCharacterId: String,
        activityType: String,
        description: String,
        friendshipDelta: Double = 0.0,
        romanceDelta: Double = 0.0,
        rivalryDelta: Double = 0.0,
        conflictDelta: Double = 0.0,
        relatedEntityType: String? = "CHARACTER",
        relatedEntityId: String? = null
    ): SocialInteractionResult {

        require(actorCharacterId.isNotBlank()) {
            "Select the character performing the interaction."
        }

        require(targetCharacterId.isNotBlank()) {
            "Select the character involved in the interaction."
        }

        require(actorCharacterId != targetCharacterId) {
            "A character cannot interact with themselves."
        }

        require(activityType.isNotBlank()) {
            "An activity type is required."
        }

        require(description.isNotBlank()) {
            "Describe the interaction."
        }

        require(
            friendshipDelta.isFinite() &&
                romanceDelta.isFinite() &&
                rivalryDelta.isFinite() &&
                conflictDelta.isFinite()
        ) {
            "Relationship changes must be valid numbers."
        }

        val actor = characterDao.getById(actorCharacterId)
            ?: throw IllegalArgumentException(
                "The character performing this interaction could not be found."
            )

        val target = characterDao.getById(targetCharacterId)
            ?: throw IllegalArgumentException(
                "The other character could not be found."
            )

        /*
         * Record the event first.
         * Even if relationship changes are disabled,
         * the interaction remains part of the activity history.
         */
        val activityLogId = recordActivity(
            characterId = actorCharacterId,
            activityType = activityType,
            description = description,
            relatedEntityType = relatedEntityType,
            relatedEntityId = relatedEntityId
                ?: targetCharacterId
        )

        /*
         * Relationship records are directional.
         * This interaction updates actor -> target only.
         */
        val currentRelationship =
            relationshipRepository.getRelationship(
                fromCharacterId = actorCharacterId,
                toCharacterId = targetCharacterId
            )

        /*
         * Manual and frozen relationships are respected.
         * The activity is still recorded, but scores remain unchanged.
         */
        if (
            currentRelationship != null &&
            (!currentRelationship.isAutomatic ||
                currentRelationship.isFrozen)
        ) {
            return SocialInteractionResult(
                activityLogId = activityLogId,
                relationshipUpdated = false,
                relationshipLabel = currentRelationship.relationshipLabel
            )
        }

        val memoryNote =
            "${actor.displayName} interacted with " +
                "${target.displayName}: ${description.trim()}"

        val updatedRelationship =
            relationshipRepository.applyAutomaticInteraction(
                fromCharacterId = actorCharacterId,
                toCharacterId = targetCharacterId,
                friendshipDelta = friendshipDelta,
                romanceDelta = romanceDelta,
                rivalryDelta = rivalryDelta,
                conflictDelta = conflictDelta,
                memoryNote = memoryNote
            )

        return SocialInteractionResult(
            activityLogId = activityLogId,
            relationshipUpdated = true,
            relationshipLabel = updatedRelationship.relationshipLabel
        )
    }
}
