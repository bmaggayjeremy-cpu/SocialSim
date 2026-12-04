package com.socialsim.app.ai.relationship

import com.socialsim.app.data.entity.RelationshipEntity

/**
 * Pure relationship calculations.
 *
 * Scores are kept independently because friendship, romance, rivalry,
 * and conflict do not represent the same feeling.
 */
object RelationshipEngine {

    fun applyChanges(
        current: RelationshipEntity,
        friendshipDelta: Double = 0.0,
        romanceDelta: Double = 0.0,
        rivalryDelta: Double = 0.0,
        conflictDelta: Double = 0.0
    ): RelationshipEntity {
        require(current.isAutomatic) {
            "This relationship is in manual mode."
        }

        require(!current.isFrozen) {
            "This relationship is frozen."
        }

        val updated = current.copy(
            friendshipScore = (current.friendshipScore + friendshipDelta)
                .coerceIn(0.0, 100.0),
            romanceScore = (current.romanceScore + romanceDelta)
                .coerceIn(0.0, 100.0),
            rivalryScore = (current.rivalryScore + rivalryDelta)
                .coerceIn(0.0, 100.0),
            conflictScore = (current.conflictScore + conflictDelta)
                .coerceIn(0.0, 100.0),
            updatedAt = System.currentTimeMillis()
        )

        return updateLabel(updated)
    }

    fun applyManualScores(
        current: RelationshipEntity,
        friendshipScore: Double,
        romanceScore: Double,
        rivalryScore: Double,
        conflictScore: Double,
        customLabel: String,
        isOfficiallyDating: Boolean,
        isMarried: Boolean
    ): RelationshipEntity {
        require(friendshipScore in 0.0..100.0)
        require(romanceScore in 0.0..100.0)
        require(rivalryScore in 0.0..100.0)
        require(conflictScore in 0.0..100.0)

        require(
            !isOfficiallyDating || romanceScore >= 75.0
        ) {
            "Romance must reach 75 before officially dating."
        }

        require(
            !isMarried || isOfficiallyDating
        ) {
            "A relationship must be officially dating before marriage can be set."
        }

        val updated = current.copy(
            friendshipScore = friendshipScore,
            romanceScore = romanceScore,
            rivalryScore = rivalryScore,
            conflictScore = conflictScore,
            customLabel = customLabel.trim(),
            isAutomatic = false,
            isOfficiallyDating = isOfficiallyDating,
            isMarried = isMarried,
            updatedAt = System.currentTimeMillis()
        )

        return updateLabel(updated)
    }

    fun updateLabel(
        relationship: RelationshipEntity
    ): RelationshipEntity {
        val label = when {
            relationship.isMarried -> "MARRIED"

            relationship.romanceScore >= 100.0 -> "OBSESSION"

            relationship.romanceScore >= 75.0 &&
                relationship.isOfficiallyDating -> "LOVERS"

            relationship.romanceScore >= 75.0 -> "CRUSH"

            relationship.friendshipScore >= 50.0 -> "BEST_FRIENDS"

            relationship.friendshipScore >= 25.0 -> "FRIENDS"

            else -> "STRANGERS"
        }

        return relationship.copy(
            relationshipLabel = label,
            updatedAt = System.currentTimeMillis()
        )
    }
}
