package com.socialsim.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.socialsim.app.data.dao.*
import com.socialsim.app.data.entity.*

@Database(
    entities = [
        AccountEntity::class,
        CharacterEntity::class,
        CharacterSnapshotEntity::class,
        MemoryEntity::class,
        RelationshipEntity::class,
        PostEntity::class,
        PollEntity::class,
        PollOptionEntity::class,
        PollVoteEntity::class,
        ConversationEntity::class,
        ConversationParticipantEntity::class,
        DirectMessageEntity::class,
        StoryEntity::class,
        MediaReferenceEntity::class,
        ActivityLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun accountDao(): AccountDao

    abstract fun characterDao(): CharacterDao

    abstract fun characterSnapshotDao(): CharacterSnapshotDao

    abstract fun memoryDao(): MemoryDao

    abstract fun relationshipDao(): RelationshipDao

    abstract fun postDao(): PostDao

    abstract fun pollDao(): PollDao

    abstract fun pollOptionDao(): PollOptionDao

    abstract fun pollVoteDao(): PollVoteDao

    abstract fun conversationDao(): ConversationDao

    abstract fun conversationParticipantDao(): ConversationParticipantDao

    abstract fun directMessageDao(): DirectMessageDao

    abstract fun storyDao(): StoryDao

    abstract fun mediaReferenceDao(): MediaReferenceDao

    abstract fun activityLogDao(): ActivityLogDao

    companion object {

        const val DATABASE_NAME = "socialsim_database"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {

            return INSTANCE ?: synchronized(this) {

                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()

                INSTANCE = instance

                instance
            }
        }
    }
}
