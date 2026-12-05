
package com.socialsim.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.entity.PostLikeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PostInteractionDao {

    // -----------------------------
    // LIKE LOOKUP
    // -----------------------------

    @Query(
        """
        SELECT * FROM post_likes
        WHERE postId = :postId
        AND accountId = :accountId
        LIMIT 1
        """
    )
    suspend fun getLike(
        postId: String,
        accountId: String
    ): PostLikeEntity?

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM post_likes
            WHERE postId = :postId
            AND accountId = :accountId
        )
        """
    )
    fun isLiked(
        postId: String,
        accountId: String
    ): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLike(like: PostLikeEntity)

    @Query(
        """
        DELETE FROM post_likes
        WHERE postId = :postId
        AND accountId = :accountId
        """
    )
    suspend fun deleteLike(
        postId: String,
        accountId: String
    )

    @Query(
        """
        UPDATE posts
        SET likeCount = likeCount + 1
        WHERE id = :postId
        """
    )
    suspend fun incrementLikeCount(postId: String)

    @Query(
        """
        UPDATE posts
        SET likeCount = CASE
            WHEN likeCount > 0 THEN likeCount - 1
            ELSE 0
        END
        WHERE id = :postId
        """
    )
    suspend fun decrementLikeCount(postId: String)

    @Query(
        """
        SELECT posts.*
        FROM posts
        INNER JOIN post_likes
            ON post_likes.postId = posts.id
        WHERE post_likes.accountId = :accountId
        AND posts.isDeleted = 0
        AND posts.parentPostId IS NULL
        ORDER BY post_likes.createdAt DESC
        """
    )
    fun getLikedPostsForAccount(
        accountId: String
    ): Flow<List<PostEntity>>

    @Transaction
    suspend fun toggleLike(
        postId: String,
        accountId: String
    ) {
        val existing = getLike(
            postId = postId,
            accountId = accountId
        )

        if (existing != null) {
            deleteLike(
                postId = postId,
                accountId = accountId
            )
            decrementLikeCount(postId)
        } else {
            insertLike(
                PostLikeEntity(
                    postId = postId,
                    accountId = accountId
                )
            )
            incrementLikeCount(postId)
        }
    }

    // -----------------------------
    // REPOSTS
    // -----------------------------

    @Query(
        """
        SELECT * FROM posts
        WHERE authorAccountId = :accountId
        AND quotedPostId = :originalPostId
        AND postType = 'REPOST'
        AND isDeleted = 0
        LIMIT 1
        """
    )
    suspend fun getRepost(
        originalPostId: String,
        accountId: String
    ): PostEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRepost(repost: PostEntity)

    @Query(
        """
        UPDATE posts
        SET repostCount = repostCount + 1,
            updatedAt = :updatedAt
        WHERE id = :originalPostId
        AND isDeleted = 0
        """
    )
    suspend fun incrementRepostCount(
        originalPostId: String,
        updatedAt: Long
    )

    @Transaction
    suspend fun insertRepostAndUpdateCount(
        repost: PostEntity,
        originalPostId: String
    ): Boolean {
        val existing = getRepost(
            originalPostId = originalPostId,
            accountId = repost.authorAccountId
        )

        if (existing != null) {
            return false
        }

        insertRepost(repost)

        incrementRepostCount(
            originalPostId = originalPostId,
            updatedAt = System.currentTimeMillis()
        )

        return true
    }

    // -----------------------------
    // COMMENTS AND REPLIES
    // -----------------------------

    @Query(
        """
        SELECT * FROM posts
        WHERE parentPostId = :parentPostId
        AND isDeleted = 0
        ORDER BY createdAt ASC
        """
    )
    fun getChildPosts(
        parentPostId: String
    ): Flow<List<PostEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertComment(comment: PostEntity)

    @Query(
        """
        UPDATE posts
        SET replyCount = replyCount + 1,
            updatedAt = :updatedAt
        WHERE id = :parentPostId
        AND isDeleted = 0
        """
    )
    suspend fun incrementReplyCount(
        parentPostId: String,
        updatedAt: Long
    )

    @Transaction
    suspend fun insertCommentAndUpdateCount(
        comment: PostEntity
    ) {
        insertComment(comment)

        incrementReplyCount(
            parentPostId = comment.parentPostId
                ?: throw IllegalArgumentException(
                    "A comment needs a parent post."
                ),
            updatedAt = System.currentTimeMillis()
        )
    }
}
