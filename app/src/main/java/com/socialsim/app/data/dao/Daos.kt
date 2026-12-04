package com.socialsim.app.data.dao

import androidx.room.*
import com.socialsim.app.data.entity.*
import kotlinx.coroutines.flow.Flow

// =====================================================
// 1. ACCOUNT DAO
// =====================================================

@Dao
interface AccountDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(account: AccountEntity)

    @Update
    suspend fun update(account: AccountEntity)

    @Delete
    suspend fun delete(account: AccountEntity)

    @Query("SELECT * FROM accounts ORDER BY createdAt ASC")
    fun getAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE isMain = 1 LIMIT 1")
    suspend fun getMainAccount(): AccountEntity?

    @Query("SELECT * FROM accounts WHERE isActive = 1")
    fun getActiveAccounts(): Flow<List<AccountEntity>>
}

// =====================================================
// 2. CHARACTER DAO
// =====================================================

@Dao
interface CharacterDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(character: CharacterEntity)

    @Update
    suspend fun update(character: CharacterEntity)

    @Delete
    suspend fun delete(character: CharacterEntity)

    @Query("SELECT * FROM characters ORDER BY displayName ASC")
    fun getAll(): Flow<List<CharacterEntity>>

    @Query("SELECT * FROM characters WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CharacterEntity?

    @Query("SELECT * FROM characters WHERE isMajorCharacter = 1 AND isActive = 1")
    fun getMajorCharacters(): Flow<List<CharacterEntity>>

    @Query("SELECT * FROM characters WHERE isMajorCharacter = 0 AND isActive = 1")
    fun getNPCs(): Flow<List<CharacterEntity>>

    @Query("SELECT * FROM characters WHERE isPaused = 1")
    fun getPausedCharacters(): Flow<List<CharacterEntity>>

    @Query("UPDATE characters SET isPaused = :paused, updatedAt = :time WHERE id = :id")
    suspend fun setPaused(id: String, paused: Boolean, time: Long = System.currentTimeMillis())
}

// =====================================================
// 3. CHARACTER SNAPSHOT DAO
// =====================================================

@Dao
interface CharacterSnapshotDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(snapshot: CharacterSnapshotEntity)

    @Update
    suspend fun update(snapshot: CharacterSnapshotEntity)

    @Query("SELECT * FROM character_snapshots WHERE characterId = :characterId LIMIT 1")
    suspend fun getForCharacter(characterId: String): CharacterSnapshotEntity?

    @Query("DELETE FROM character_snapshots WHERE characterId = :characterId")
    suspend fun deleteForCharacter(characterId: String)
}

// =====================================================
// 4. MEMORY DAO
// =====================================================

@Dao
interface MemoryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(memory: MemoryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(memories: List<MemoryEntity>)

    @Update
    suspend fun update(memory: MemoryEntity)

    @Delete
    suspend fun delete(memory: MemoryEntity)

    @Query("SELECT * FROM memories WHERE characterId = :characterId ORDER BY createdAt DESC")
    fun getForCharacter(characterId: String): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE characterId = :characterId AND memoryType = :type ORDER BY createdAt DESC")
    fun getByType(characterId: String, type: String): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE characterId = :characterId AND isPinned = 1")
    fun getPinned(characterId: String): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE characterId = :characterId AND memoryType = 'PRIVATE_DIARY' ORDER BY createdAt DESC")
    fun getPrivateDiary(characterId: String): Flow<List<MemoryEntity>>

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM memories WHERE characterId = :characterId")
    suspend fun deleteAllForCharacter(characterId: String)

    @Query("DELETE FROM memories WHERE characterId = :characterId AND memoryType = :type")
    suspend fun deleteByType(characterId: String, type: String)

    @Query("UPDATE memories SET isPinned = :pinned, updatedAt = :time WHERE id = :id")
    suspend fun setPinned(
        id: String,
        pinned: Boolean,
        time: Long = System.currentTimeMillis()
    )
}

// =====================================================
// 5. RELATIONSHIP DAO
// =====================================================

@Dao
interface RelationshipDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(relationship: RelationshipEntity)

    @Update
    suspend fun update(relationship: RelationshipEntity)

    @Query("SELECT * FROM relationships WHERE fromCharacterId = :fromId")
    fun getOutgoing(fromId: String): Flow<List<RelationshipEntity>>

    @Query("SELECT * FROM relationships WHERE fromCharacterId = :fromId AND toCharacterId = :toId LIMIT 1")
    suspend fun getBetween(fromId: String, toId: String): RelationshipEntity?

    @Query("DELETE FROM relationships WHERE fromCharacterId = :fromId AND toCharacterId = :toId")
    suspend fun deleteBetween(fromId: String, toId: String)

    @Query("SELECT * FROM relationships WHERE fromCharacterId = :characterId OR toCharacterId = :characterId")
    suspend fun getInvolvingCharacter(characterId: String): List<RelationshipEntity>

    @Query("DELETE FROM relationships WHERE fromCharacterId = :characterId OR toCharacterId = :characterId")
    suspend fun deleteInvolvingCharacter(characterId: String)
}

// =====================================================
// 6. POST DAO
// =====================================================

@Dao
interface PostDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(post: PostEntity)

    @Update
    suspend fun update(post: PostEntity)

    @Query("SELECT * FROM posts WHERE isDeleted = 0 ORDER BY createdAt DESC")
    fun getTimeline(): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE authorAccountId = :accountId AND isDeleted = 0 ORDER BY createdAt DESC")
    fun getForAccount(accountId: String): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PostEntity?

    @Query("UPDATE posts SET isDeleted = 1, updatedAt = :time WHERE id = :id")
    suspend fun archive(id: String, time: Long = System.currentTimeMillis())

    @Query("UPDATE posts SET isDeleted = 0, updatedAt = :time WHERE id = :id")
    suspend fun restore(id: String, time: Long = System.currentTimeMillis())

    @Query("SELECT * FROM posts WHERE isDeleted = 1 ORDER BY updatedAt DESC")
    fun getArchived(): Flow<List<PostEntity>>
}

// =====================================================
// 7. POLL DAO
// =====================================================

@Dao
interface PollDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(poll: PollEntity)

    @Update
    suspend fun update(poll: PollEntity)

    @Query("SELECT * FROM polls WHERE postId = :postId LIMIT 1")
    suspend fun getForPost(postId: String): PollEntity?

    @Query("SELECT * FROM polls WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PollEntity?
}

// =====================================================
// 8. POLL OPTION DAO
// =====================================================

@Dao
interface PollOptionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(options: List<PollOptionEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(option: PollOptionEntity)

    @Query("SELECT * FROM poll_options WHERE pollId = :pollId")
    fun getOptions(pollId: String): Flow<List<PollOptionEntity>>

    @Query("UPDATE poll_options SET voteCount = voteCount + 1 WHERE id = :optionId")
    suspend fun incrementVotes(optionId: String)
}

// =====================================================
// 9. POLL VOTE DAO
// =====================================================

@Dao
interface PollVoteDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(vote: PollVoteEntity)

    @Query("SELECT * FROM poll_votes WHERE pollId = :pollId")
    fun getVotes(pollId: String): Flow<List<PollVoteEntity>>

    @Query("SELECT * FROM poll_votes WHERE pollId = :pollId AND voterAccountId = :accountId")
    suspend fun getVotesByAccount(
        pollId: String,
        accountId: String
    ): List<PollVoteEntity>
}

// =====================================================
// 10. CONVERSATION DAO
// =====================================================

@Dao
interface ConversationDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(conversation: ConversationEntity)

    @Update
    suspend fun update(conversation: ConversationEntity)

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun getAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: String)
}

// =====================================================
// 11. CONVERSATION PARTICIPANT DAO
// =====================================================

@Dao
interface ConversationParticipantDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(participant: ConversationParticipantEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(participants: List<ConversationParticipantEntity>)

    @Update
    suspend fun update(participant: ConversationParticipantEntity)

    @Query("SELECT * FROM conversation_participants WHERE conversationId = :conversationId")
    fun getParticipants(
        conversationId: String
    ): Flow<List<ConversationParticipantEntity>>

    @Query("SELECT * FROM conversation_participants WHERE accountId = :accountId")
    fun getForAccount(
        accountId: String
    ): Flow<List<ConversationParticipantEntity>>

    @Query("UPDATE conversation_participants SET isMuted = :muted WHERE conversationId = :conversationId AND accountId = :accountId")
    suspend fun setMuted(
        conversationId: String,
        accountId: String,
        muted: Boolean
    )
}

// =====================================================
// 12. DIRECT MESSAGE DAO
// =====================================================

@Dao
interface DirectMessageDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(message: DirectMessageEntity)

    @Update
    suspend fun update(message: DirectMessageEntity)

    @Query("SELECT * FROM direct_messages WHERE conversationId = :conversationId ORDER BY sentAt ASC")
    fun getMessages(
        conversationId: String
    ): Flow<List<DirectMessageEntity>>

    @Query("SELECT * FROM direct_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DirectMessageEntity?

    @Query("UPDATE direct_messages SET isDeleted = 1 WHERE id = :id")
    suspend fun deleteMessage(id: String)
}

// =====================================================
// 13. STORY DAO
// =====================================================

@Dao
interface StoryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(story: StoryEntity)

    @Update
    suspend fun update(story: StoryEntity)

    @Query("SELECT * FROM stories WHERE accountId = :accountId AND isArchived = 0 AND expiresAt > :now ORDER BY createdAt DESC")
    fun getActiveStories(
        accountId: String,
        now: Long = System.currentTimeMillis()
    ): Flow<List<StoryEntity>>

    @Query("UPDATE stories SET isArchived = 1 WHERE id = :id")
    suspend fun archive(id: String)
}

// =====================================================
// 14. MEDIA REFERENCE DAO
// =====================================================

@Dao
interface MediaReferenceDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(media: MediaReferenceEntity)

    @Update
    suspend fun update(media: MediaReferenceEntity)

    @Query("SELECT * FROM media_references WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaReferenceEntity?

    @Query("SELECT * FROM media_references WHERE ownerAccountId = :accountId")
    fun getForAccount(accountId: String): Flow<List<MediaReferenceEntity>>

    @Query("SELECT * FROM media_references WHERE ownerCharacterId = :characterId")
    fun getForCharacter(characterId: String): Flow<List<MediaReferenceEntity>>

    @Query("SELECT SUM(fileSizeBytes) FROM media_references WHERE isArchived = 0")
    fun getTotalStorageBytes(): Flow<Long?>

    @Query("UPDATE media_references SET isArchived = 1 WHERE id = :id")
    suspend fun archive(id: String)
}

// =====================================================
// 15. ACTIVITY LOG DAO
// =====================================================

@Dao
interface ActivityLogDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(log: ActivityLogEntity)

    @Query("SELECT * FROM activity_logs ORDER BY createdAt DESC")
    fun getAll(): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs WHERE characterId = :characterId ORDER BY createdAt DESC")
    fun getForCharacter(
        characterId: String
    ): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs WHERE activityType = :type ORDER BY createdAt DESC")
    fun getByType(type: String): Flow<List<ActivityLogEntity>>

    @Query("DELETE FROM activity_logs WHERE id = :id")
    suspend fun deleteById(id: String)
}
