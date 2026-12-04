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
        ActivityLogEntity::class,
        CharacterAccountLinkEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun accountDao(): AccountDao

    abstract fun characterDao(): CharacterDao

    abstract fun characterAccountLinkDao(): CharacterAccountLinkDao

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

        private val MIGRATION_3_4 = object : Migration(3, 4) {

            override fun migrate(db: SupportSQLiteDatabase) {

                createCharacterAccountLinkTable(db)

                backfillCharacterAccounts(db)

                createCharacterAutoLinkTrigger(db)
            }
        }

        /**
         * Creates the permanent one-to-one character/account link table.
         */
        private fun createCharacterAccountLinkTable(
            db: SupportSQLiteDatabase
        ) {

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS character_account_links (
                    characterId TEXT NOT NULL,
                    accountId TEXT NOT NULL,
                    createdAt INTEGER NOT NULL,
                    PRIMARY KEY(characterId),
                    FOREIGN KEY(characterId)
                        REFERENCES characters(id)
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
                index_character_account_links_accountId
                ON character_account_links(accountId)
                """.trimIndent()
            )
        }

        /**
         * One-time migration for characters that already exist.
         *
         * If an AI account has exactly the same username as a character,
         * it is reused. Otherwise, a new AI account is created.
         *
         * Existing Main and Alt accounts are never adopted.
         */
        private fun backfillCharacterAccounts(
            db: SupportSQLiteDatabase
        ) {

            db.execSQL(
                """
                INSERT OR IGNORE INTO accounts (
                    id,
                    username,
                    displayName,
                    bio,
                    accountType,
                    profileMediaId,
                    isMain,
                    isActive,
                    createdAt,
                    updatedAt
                )
                SELECT
                    'ai_' || c.id,
                    'ai_' || c.username || '_' || substr(c.id, 1, 6),
                    c.displayName,
                    c.bio,
                    'AI',
                    NULL,
                    0,
                    1,
                    c.createdAt,
                    c.updatedAt
                FROM characters c
                WHERE NOT EXISTS (
                    SELECT 1
                    FROM accounts a
                    WHERE UPPER(a.accountType) = 'AI'
                    AND a.username = c.username
                )
                AND NOT EXISTS (
                    SELECT 1
                    FROM accounts a
                    WHERE a.id = 'ai_' || c.id
                )
                """.trimIndent()
            )

            db.execSQL(
                """
                INSERT OR IGNORE INTO character_account_links (
                    characterId,
                    accountId,
                    createdAt
                )
                SELECT
                    c.id,
                    COALESCE(
                        (
                            SELECT a.id
                            FROM accounts a
                            WHERE UPPER(a.accountType) = 'AI'
                            AND a.username = c.username
                            LIMIT 1
                        ),
                        'ai_' || c.id
                    ),
                    c.createdAt
                FROM characters c
                """.trimIndent()
            )
        }

        /**
         * Automatically creates an AI account and link whenever
         * a new character row is inserted.
         *
         * This also covers imported characters because imports
         * are saved through the same character database table.
         */
        private fun createCharacterAutoLinkTrigger(
            db: SupportSQLiteDatabase
        ) {

            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS
                social_sim_character_ai_account_after_insert
                AFTER INSERT ON characters
                BEGIN

                    INSERT OR IGNORE INTO accounts (
                        id,
                        username,
                        displayName,
                        bio,
                        accountType,
                        profileMediaId,
                        isMain,
                        isActive,
                        createdAt,
                        updatedAt
                    )
                    SELECT
                        'ai_' || NEW.id,
                        'ai_' || NEW.username || '_' || substr(NEW.id, 1, 6),
                        NEW.displayName,
                        NEW.bio,
                        'AI',
                        NULL,
                        0,
                        1,
                        NEW.createdAt,
                        NEW.updatedAt
                    WHERE NOT EXISTS (
                        SELECT 1
                        FROM accounts a
                        WHERE UPPER(a.accountType) = 'AI'
                        AND a.username = NEW.username
                    )
                    AND NOT EXISTS (
                        SELECT 1
                        FROM accounts a
                        WHERE a.id = 'ai_' || NEW.id
                    );

                    INSERT OR IGNORE INTO character_account_links (
                        characterId,
                        accountId,
                        createdAt
                    )
                    SELECT
                        NEW.id,
                        COALESCE(
                            (
                                SELECT a.id
                                FROM accounts a
                                WHERE UPPER(a.accountType) = 'AI'
                                AND a.username = NEW.username
                                LIMIT 1
                            ),
                            'ai_' || NEW.id
                        ),
                        NEW.createdAt;

                END
                """.trimIndent()
            )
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
                        MIGRATION_2_3,
                        MIGRATION_3_4
                    )
                    .addCallback(
                        object : RoomDatabase.Callback() {

                            /**
                             * Fresh installations do not run migrations.
                             * Install the trigger after Room creates the tables.
                             */
                            override fun onCreate(
                                db: SupportSQLiteDatabase
                            ) {
                                super.onCreate(db)

                                createCharacterAutoLinkTrigger(db)
                            }
                        }
                    )
                    .build()

                INSTANCE = instance

                instance
            }
        }
    }
}
