package com.socialsim.app.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// =====================================================
// 1. ACCOUNTS
// Stores Main, Alt, and AI account identities.
// =====================================================

@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["username"], unique = true)
    ]
)
data class AccountEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val username: String,
    val displayName: String,
    val bio: String = "",
    val accountType: String = "MAIN",
    val profileMediaId: String? = null,
    val isMain: Boolean = false,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

// =====================================================
// 2. CHARACTERS
// Stores major characters and NPCs.
// =====================================================

@Entity(
    tableName = "characters",
    indices = [
        Index(value = ["username"], unique = true),
        Index(value = ["isMajorCharacter"]),
        Index(value = ["isActive"])
    ]
)
data class CharacterEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val username: String,
    val displayName: String,
    val bio: String = "",
    val age: Int = 18,

    val gender: String = "",
    val sexuality: String = "",
    val maritalStatus: String = "",

    val personality: String = "",
    val background: String = "",
    val likes: String = "",
    val dislikes: String = "",
    val additionalTraits: String = "",

    val isMajorCharacter: Boolean = true,
    val isActive: Boolean = true,
    val isPaused: Boolean = false,

    val profileMediaId: String? = null,

    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

// =====================================================
// 3. CHARACTER CREATION SNAPSHOTS
// Preserves original character creation information.
// =====================================================

@Entity(
    tableName = "character_snapshots",
    indices = [
        Index(value = ["characterId"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["characterId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class CharacterSnapshotEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val characterId: String,

    // Serialized original character configuration.
    val snapshotJson: String,

    val createdAt: Long = System.currentTimeMillis()
)

// =====================================================
// 4. MEMORY LAYERS
// Six supported memory categories:
// RECENT_CONVERSATION
// PERMANENT
// RELATIONSHIP
// IMPORTANT_EVENT
// USER_PINNED
// PRIVATE_DIARY
// =====================================================

@Entity(
    tableName = "memories",
    indices = [
        Index(value = ["characterId"]),
        Index(value = ["memoryType"]),
        Index(value = ["relatedCharacterId"]),
        Index(value = ["isPinned"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["characterId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class MemoryEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val characterId: String,

    val memoryType: String,

    val content: String,

    val relatedCharacterId: String? = null,

    val sourceConversationId: String? = null,

    val importance: Int = 0,

    val isPinned: Boolean = false,

    val createdAt: Long = System.currentTimeMillis(),

    val updatedAt: Long = System.currentTimeMillis()
)

// =====================================================
// 5. RELATIONSHIPS
// Stores separate relationship measurements.
// =====================================================

@Entity(
    tableName = "relationships",
    indices = [
        Index(
            value = ["fromCharacterId", "toCharacterId"],
            unique = true
        )
    ],
    foreignKeys = [
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["fromCharacterId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["toCharacterId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class RelationshipEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val fromCharacterId: String,
    val toCharacterId: String,

    val friendshipScore: Double = 0.0,
    val romanceScore: Double = 0.0,
    val rivalryScore: Double = 0.0,
    val conflictScore: Double = 0.0,

    val relationshipLabel: String = "STRANGERS",
    val customLabel: String = "",

    val isAutomatic: Boolean = true,
    val isFrozen: Boolean = false,

    val isOfficiallyDating: Boolean = false,
    val isMarried: Boolean = false,

    val updatedAt: Long = System.currentTimeMillis()
)

// =====================================================
// 6. POSTS
// Stores social timeline posts.
// =====================================================

@Entity(
    tableName = "posts",
    indices = [
        Index(value = ["authorAccountId"]),
        Index(value = ["authorCharacterId"]),
        Index(value = ["createdAt"]),
        Index(value = ["parentPostId"]),
        Index(value = ["isDeleted"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["authorAccountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PostEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val authorAccountId: String,
    val authorCharacterId: String? = null,

    val content: String = "",

    val postType: String = "TEXT",

    val parentPostId: String? = null,
    val quotedPostId: String? = null,

    val mediaReferenceId: String? = null,

    val visibility: String = "PUBLIC",

    val likeCount: Int = 0,
    val repostCount: Int = 0,
    val replyCount: Int = 0,

    val isDeleted: Boolean = false,

    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

// =====================================================
// 7. POLLS
// Associates a poll with a social post.
// =====================================================

@Entity(
    tableName = "polls",
    indices = [
        Index(value = ["postId"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = PostEntity::class,
            parentColumns = ["id"],
            childColumns = ["postId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PollEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val postId: String,

    val question: String,

    val allowMultipleChoices: Boolean = false,

    val createdAt: Long = System.currentTimeMillis(),

    val closesAt: Long? = null
)

// =====================================================
// 8. POLL OPTIONS
// Stores individual voting choices.
// =====================================================

@Entity(
    tableName = "poll_options",
    indices = [
        Index(value = ["pollId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = PollEntity::class,
            parentColumns = ["id"],
            childColumns = ["pollId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PollOptionEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val pollId: String,

    val optionText: String,

    val voteCount: Int = 0
)

// =====================================================
// 9. POLL VOTES
// Prevents duplicate votes for the same option.
// =====================================================

@Entity(
    tableName = "poll_votes",
    indices = [
        Index(
            value = ["optionId", "voterAccountId"],
            unique = true
        ),
        Index(value = ["pollId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = PollEntity::class,
            parentColumns = ["id"],
            childColumns = ["pollId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PollOptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["optionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["voterAccountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PollVoteEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val pollId: String,
    val optionId: String,
    val voterAccountId: String,

    val createdAt: Long = System.currentTimeMillis()
)

// =====================================================
// 10. CONVERSATIONS
// Supports individual and group conversations.
// =====================================================

@Entity(
    tableName = "conversations",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["createdByAccountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ConversationEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val title: String = "",

    val conversationType: String = "DIRECT",

    val createdByAccountId: String,

    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

// =====================================================
// 11. CONVERSATION PARTICIPANTS
// Identifies accounts participating in conversations.
// =====================================================

@Entity(
    tableName = "conversation_participants",
    primaryKeys = ["conversationId", "accountId"],
    indices = [
        Index(value = ["accountId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ConversationParticipantEntity(
    val conversationId: String,
    val accountId: String,

    val joinedAt: Long = System.currentTimeMillis(),

    val lastReadAt: Long? = null,

    val isMuted: Boolean = false
)

// =====================================================
// 12. DIRECT MESSAGES
// Stores messages inside conversations.
// =====================================================

@Entity(
    tableName = "direct_messages",
    indices = [
        Index(value = ["conversationId"]),
        Index(value = ["senderAccountId"]),
        Index(value = ["sentAt"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["senderAccountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class DirectMessageEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val conversationId: String,

    val senderAccountId: String,

    val content: String = "",

    val messageType: String = "TEXT",

    val mediaReferenceId: String? = null,

    val sentAt: Long = System.currentTimeMillis(),

    val editedAt: Long? = null,

    val isDeleted: Boolean = false
)

// =====================================================
// 13. STORIES
// Stores temporary social stories.
// =====================================================

@Entity(
    tableName = "stories",
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["expiresAt"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class StoryEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val accountId: String,

    val content: String = "",

    val mediaReferenceId: String? = null,

    val createdAt: Long = System.currentTimeMillis(),

    val expiresAt: Long,

    val isArchived: Boolean = false
)

// =====================================================
// 14. MEDIA REFERENCES
// Tracks locally stored images and other media.
// =====================================================

@Entity(
    tableName = "media_references",
    indices = [
        Index(value = ["ownerAccountId"]),
        Index(value = ["ownerCharacterId"]),
        Index(value = ["mediaType"])
    ]
)
data class MediaReferenceEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val ownerAccountId: String? = null,

    val ownerCharacterId: String? = null,

    val localUri: String,

    val mimeType: String = "",

    val mediaType: String = "IMAGE",

    val fileSizeBytes: Long = 0L,

    val createdAt: Long = System.currentTimeMillis(),

    val isArchived: Boolean = false
)

// =====================================================
// 15. ACTIVITY LOGS
// Records character and system activity.
// Kept independent so historical logs can survive
// character removal when required.
// =====================================================

@Entity(
    tableName = "activity_logs",
    indices = [
        Index(value = ["characterId"]),
        Index(value = ["activityType"]),
        Index(value = ["createdAt"])
    ]
)
data class ActivityLogEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val characterId: String? = null,

    val activityType: String,

    val description: String,

    val relatedEntityType: String? = null,

    val relatedEntityId: String? = null,

    val createdAt: Long = System.currentTimeMillis()
)
