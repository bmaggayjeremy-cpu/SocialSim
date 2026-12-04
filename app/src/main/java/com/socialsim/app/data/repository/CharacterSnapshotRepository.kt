package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.MemoryEntity
import com.socialsim.app.data.entity.RelationshipEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Restores a character to the immutable state captured when it was created.
 *
 * The reset is performed in one Room transaction. If any part fails, Room
 * rolls back the entire reset rather than leaving profile, memories, and
 * relationships in a partially restored state.
 */
class CharacterSnapshotRepository(
    private val database: AppDatabase
) {
    suspend fun resetCharacterToOriginalSnapshot(characterId: String) {
        database.withTransaction {
            val characterDao = database.characterDao()
            val snapshotDao = database.characterSnapshotDao()
            val memoryDao = database.memoryDao()
            val relationshipDao = database.relationshipDao()

            val currentCharacter = characterDao.getById(characterId)
                ?: throw IllegalArgumentException(
                    "This character could not be found."
                )

            val savedSnapshot = snapshotDao.getForCharacter(characterId)
                ?: throw IllegalStateException(
                    "No original creation snapshot exists for this character."
                )

            val root = JSONObject(savedSnapshot.snapshotJson)

            // Supports both the new versioned format and older profile-only
            // snapshots created by Phase 3 Batch 2/3.
            val profile = root.optJSONObject("profile") ?: root
            val memoryArray = root.optJSONArray("memories") ?: JSONArray()
            val relationshipArray =
                root.optJSONArray("relationships") ?: JSONArray()

            val restoredCharacter = currentCharacter.copy(
                username = profile.getString("username"),
                displayName = profile.getString("displayName"),
                bio = profile.optString("bio", ""),
                age = profile.optInt("age", 18),
                gender = profile.optString("gender", ""),
                sexuality = profile.optString("sexuality", ""),
                maritalStatus = profile.optString("maritalStatus", ""),
                personality = profile.optString("personality", ""),
                background = profile.optString("background", ""),
                likes = profile.optString("likes", ""),
                dislikes = profile.optString("dislikes", ""),
                additionalTraits = profile.optString("additionalTraits", ""),
                isMajorCharacter = profile.optBoolean(
                    "isMajorCharacter",
                    true
                ),
                isActive = profile.optBoolean("isActive", true),
                isPaused = profile.optBoolean("isPaused", false),
                profileMediaId = profile.nullableString("profileMediaId"),
                createdAt = profile.optLong(
                    "createdAt",
                    currentCharacter.createdAt
                ),
                updatedAt = profile.optLong(
                    "updatedAt",
                    savedSnapshot.createdAt
                )
            )

            // Preserve the character's database identity while restoring
            // every saved profile field.
            characterDao.update(restoredCharacter)

            // The original creation baseline contains the memories that
            // existed at creation (currently none in the Character Creator).
            memoryDao.deleteAllForCharacter(characterId)

            val restoredMemories = memoryArray.toMemoryEntities(characterId)
            if (restoredMemories.isNotEmpty()) {
                memoryDao.insertAll(restoredMemories)
            }

            // Remove both outgoing and incoming relationship records for
            // this character, without touching relationships between others.
            relationshipDao.deleteInvolvingCharacter(characterId)

            val restoredRelationships =
                relationshipArray.toRelationshipEntities(characterId)

            // A saved relationship can only be restored when both characters
            // still exist. This protects the Room foreign-key constraints.
            val validRelationships = restoredRelationships.filter { relation ->
                characterDao.getById(relation.fromCharacterId) != null &&
                    characterDao.getById(relation.toCharacterId) != null
            }

            validRelationships.forEach { relationship ->
                relationshipDao.insert(relationship)
            }
        }
    }

    private fun JSONArray.toMemoryEntities(
        expectedCharacterId: String
    ): List<MemoryEntity> {
        return buildList {
            for (index in 0 until length()) {
                val item = optJSONObject(index) ?: continue
                val ownerId = item.optString(
                    "characterId",
                    expectedCharacterId
                )

                if (ownerId != expectedCharacterId) continue

                add(
                    MemoryEntity(
                        id = item.optString("id"),
                        characterId = ownerId,
                        memoryType = item.optString("memoryType"),
                        content = item.optString("content"),
                        relatedCharacterId =
                            item.nullableString("relatedCharacterId"),
                        sourceConversationId =
                            item.nullableString("sourceConversationId"),
                        importance = item.optInt("importance", 0),
                        isPinned = item.optBoolean("isPinned", false),
                        createdAt = item.optLong(
                            "createdAt",
                            System.currentTimeMillis()
                        ),
                        updatedAt = item.optLong(
                            "updatedAt",
                            System.currentTimeMillis()
                        )
                    )
                )
            }
        }
    }

    private fun JSONArray.toRelationshipEntities(
        characterId: String
    ): List<RelationshipEntity> {
        return buildList {
            for (index in 0 until length()) {
                val item = optJSONObject(index) ?: continue
                val fromId = item.optString("fromCharacterId")
                val toId = item.optString("toCharacterId")

                // Only restore relationships that actually involve the
                // character being reset.
                if (fromId != characterId && toId != characterId) continue

                add(
                    RelationshipEntity(
                        id = item.optString("id"),
                        fromCharacterId = fromId,
                        toCharacterId = toId,
                        friendshipScore = item.optDouble(
                            "friendshipScore",
                            0.0
                        ),
                        romanceScore = item.optDouble("romanceScore", 0.0),
                        rivalryScore = item.optDouble("rivalryScore", 0.0),
                        conflictScore = item.optDouble("conflictScore", 0.0),
                        relationshipLabel = item.optString(
                            "relationshipLabel",
                            "STRANGERS"
                        ),
                        customLabel = item.optString("customLabel", ""),
                        isAutomatic = item.optBoolean("isAutomatic", true),
                        isFrozen = item.optBoolean("isFrozen", false),
                        isOfficiallyDating = item.optBoolean(
                            "isOfficiallyDating",
                            false
                        ),
                        isMarried = item.optBoolean("isMarried", false),
                        updatedAt = item.optLong(
                            "updatedAt",
                            System.currentTimeMillis()
                        )
                    )
                )
            }
        }
    }

    private fun JSONObject.nullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeUnless { it == "null" }
    }
}
