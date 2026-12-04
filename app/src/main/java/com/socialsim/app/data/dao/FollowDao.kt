package com.socialsim.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.socialsim.app.data.entity.FollowEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FollowDao {

    // -----------------------------
    // FOLLOW LOOKUP
    // -----------------------------

    @Query(
        """
        SELECT EXISTS(
            SELECT 1
            FROM account_follows
            WHERE followerAccountId = :followerAccountId
            AND followedAccountId = :followedAccountId
        )
        """
    )
    suspend fun isFollowingNow(
        followerAccountId: String,
        followedAccountId: String
    ): Boolean

    @Query(
        """
        SELECT followedAccountId
        FROM account_follows
        WHERE followerAccountId = :accountId
        ORDER BY createdAt DESC
        """
    )
    fun getFollowingIds(
        accountId: String
    ): Flow<List<String>>

    @Query(
        """
        SELECT followerAccountId
        FROM account_follows
        WHERE followedAccountId = :accountId
        ORDER BY createdAt DESC
        """
    )
    fun getFollowerIds(
        accountId: String
    ): Flow<List<String>>

    // -----------------------------
    // FOLLOWER AND FOLLOWING COUNTS
    // -----------------------------

    @Query(
        """
        SELECT COUNT(*)
        FROM account_follows
        WHERE followedAccountId = :accountId
        """
    )
    fun getFollowerCount(
        accountId: String
    ): Flow<Int>

    @Query(
        """
        SELECT COUNT(*)
        FROM account_follows
        WHERE followerAccountId = :accountId
        """
    )
    fun getFollowingCount(
        accountId: String
    ): Flow<Int>

    // -----------------------------
    // FOLLOW STORAGE
    // -----------------------------

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFollow(
        follow: FollowEntity
    )

    @Query(
        """
        DELETE FROM account_follows
        WHERE followerAccountId = :followerAccountId
        AND followedAccountId = :followedAccountId
        """
    )
    suspend fun deleteFollow(
        followerAccountId: String,
        followedAccountId: String
    )

    @Transaction
    suspend fun toggleFollow(
        followerAccountId: String,
        followedAccountId: String
    ): Boolean {

        val alreadyFollowing = isFollowingNow(
            followerAccountId = followerAccountId,
            followedAccountId = followedAccountId
        )

        return if (alreadyFollowing) {

            deleteFollow(
                followerAccountId = followerAccountId,
                followedAccountId = followedAccountId
            )

            false

        } else {

            insertFollow(
                FollowEntity(
                    followerAccountId = followerAccountId,
                    followedAccountId = followedAccountId
                )
            )

            true
        }
    }
}
