package com.socialsim.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
        PostLikeEntity::class,
        FollowEntity::class,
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
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun accountDao(): AccountDao

    abstract fun characterDao(): CharacterDao

    abstract fun characterSnapshotDao(): CharacterSnapshotDao

    abstract fun memoryDao(): MemoryDao

    abstract fun relationshipDao(): RelationshipDao

    abstract fun postDao(): PostDao

    abstract fun postInteractionDao(): PostInteractionDao

    abstract fun followDao(): FollowDao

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

        private val MIGRATION_1_2 = object : Migration(1, 2) {

            override fun migrate(db: SupportSQLiteDatabase) {

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS post_likes (
                        id TEXT NOT NULL,
                        postId TEXT NOT NULL,
                        accountId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(postId)
                            REFERENCES posts(id)
                            ON UPDATE NO ACTION
                            ON DELETE CASCADE,
                        FOREIGN KEY(accountId)
                            REFERENCES accounts(id)
                            ON UPDATE NO ACTION
                            ON DELETE CASCADE
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS
                    index_post_likes_postId_accountId
                    ON post_likes(postId, accountId)
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS
                    index_post_likes_accountId
                    ON post_likes(accountId)
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {

            override fun migrate(db: SupportSQLiteDatabase) {

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS account_follows (
                        id TEXT NOT NULL,
                        followerAccountId TEXT NOT NULL,
                        followedAccountId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(followerAccountId)
                            REFERENCES accounts(id)
                            ON UPDATE NO ACTION
                            ON DELETE CASCADE,
                        FOREIGN KEY(followedAccountId)
                            REFERENCES accounts(id)
                            ON UPDATE NO ACTION
                            ON DELETE CASCADE
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS
                    index_account_follows_followerAccountId_followedAccountId
                    ON account_follows(
                        followerAccountId,
                        followedAccountId
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS
                    index_account_follows_followedAccountId
                    ON account_follows(followedAccountId)
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {

            return INSTANCE ?: synchronized(this) {

                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3
                    )
                    .build()

                INSTANCE = instance

                instance
            }
        }
    }
}
