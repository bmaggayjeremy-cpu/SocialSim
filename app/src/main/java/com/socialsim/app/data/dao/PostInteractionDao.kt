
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
    // POST LOOKUP / COUNT RECONCILIATION
    // -----------------------------

    @Query(
        """
        SELECT * FROM posts
        WHERE id = :postId
        LIMIT 1
        """
    )
    suspend fun getPostForCountMaintenance(postId: String): PostEntity?

    @Query(
        """
        UPDATE posts
        SET likeCount = (
            SELECT COUNT(*)
            FROM post_likes
            WHERE postId = :postId
        )
        WHERE id = :postId
        """
    )
    suspend fun recalculateLikeCount(postId: String)

    @Query(
        """
        UPDATE posts
        SET repostCount = (
            SELECT COUNT(*)
            FROM posts AS reposts
            WHERE reposts.quotedPostId = :originalPostId
            AND UPPER(reposts.postType) = 'REPOST'
            AND reposts.isDeleted = 0
        ),
        updatedAt = :updatedAt
        WHERE id = :originalPostId
        """
    )
    suspend fun recalculateRepostCount(
        originalPostId: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE posts
        SET replyCount = (
            SELECT COUNT(*)
            FROM posts AS replies
            WHERE replies.parentPostId = :parentPostId
            AND replies.isDeleted = 0
            AND UPPER(replies.postType) != 'REPOST'
            AND (
                TRIM(replies.content) != ''
                OR (
                    replies.mediaReferenceId IS NOT NULL
                    AND TRIM(replies.mediaReferenceId) != ''
                )
            )
        ),
        updatedAt = :updatedAt
        WHERE id = :parentPostId
        """
    )
    suspend fun recalculateReplyCount(
        parentPostId: String,
        updatedAt: Long = System.currentTimeMillis()
    )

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

    // Keep these existing methods and signatures for compatibility.
    // They now reconcile against the actual interaction rows instead
    // of blindly changing a potentially stale denormalized count.

    @Query(
        """
        UPDATE posts
        SET likeCount = (
            SELECT COUNT(*)
            FROM post_likes
            WHERE postId = :postId
        )
        WHERE id = :postId
        """
    )
    suspend fun incrementLikeCount(postId: String)

    @Query(
        """
        UPDATE posts
        SET likeCount = (
            SELECT COUNT(*)
            FROM post_likes
            WHERE postId = :postId
        )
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
        AND UPPER(posts.postType) NOT IN ('COMMENT', 'REPLY', 'REPOST')
        AND (
            TRIM(posts.content) != ''
            OR (
                posts.mediaReferenceId IS NOT NULL
                AND TRIM(posts.mediaReferenceId) != ''
            )
        )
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
        val post = getPostForCountMaintenance(postId)
            ?: throw IllegalArgumentException("This post no longer exists.")

        require(!post.isDeleted) {
            "This post is no longer available."
        }

        val existing = getLike(
            postId = postId,
            accountId = accountId
        )

        if (existing != null) {
            deleteLike(
                postId = postId,
                accountId = accountId
            )
        } else {
            insertLike(
                PostLikeEntity(
                    postId = postId,
                    accountId = accountId
                )
            )
        }

        recalculateLikeCount(postId)
    }

    // -----------------------------
    // REPOSTS
    // -----------------------------

    @Query(
        """
        SELECT * FROM posts
        WHERE authorAccountId = :accountId
        AND quotedPostId = :originalPostId
        AND UPPER(postType) = 'REPOST'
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

    // Keep the existing method signature.
    // The count is reconciled from active repost records.
    @Query(
        """
        UPDATE posts
        SET repostCount = (
            SELECT COUNT(*)
            FROM posts AS reposts
            WHERE reposts.quotedPostId = :originalPostId
            AND UPPER(reposts.postType) = 'REPOST'
            AND reposts.isDeleted = 0
        ),
        updatedAt = :updatedAt
        WHERE id = :originalPostId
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
        require(repost.postType.equals("REPOST", ignoreCase = true)) {
            "The supplied post is not a repost."
        }

        require(repost.quotedPostId == originalPostId) {
            "The repost does not reference the supplied original post."
        }

        val originalPost = getPostForCountMaintenance(originalPostId)
            ?: throw IllegalArgumentException("The original post no longer exists.")

        require(!originalPost.isDeleted) {
            "This post is no longer available."
        }

        val existing = getRepost(
            originalPostId = originalPostId,
            accountId = repost.authorAccountId
        )

        if (existing != null) {
            recalculateRepostCount(
                originalPostId = originalPostId
            )
            return false
        }

        insertRepost(repost)

        recalculateRepostCount(
            originalPostId = originalPostId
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
        AND UPPER(postType) NOT IN ('REPOST')
        AND (
            TRIM(content) != ''
            OR (
                mediaReferenceId IS NOT NULL
                AND TRIM(mediaReferenceId) != ''
            )
        )
        ORDER BY createdAt ASC
        """
    )
    fun getChildPosts(
        parentPostId: String
    ): Flow<List<PostEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertComment(comment: PostEntity)

    // Keep the existing method signature.
    // Recalculate instead of assuming every inserted row is valid.
    @Query(
        """
        UPDATE posts
        SET replyCount = (
            SELECT COUNT(*)
            FROM posts AS replies
            WHERE replies.parentPostId = :parentPostId
            AND replies.isDeleted = 0
            AND UPPER(replies.postType) != 'REPOST'
            AND (
                TRIM(replies.content) != ''
                OR (
                    replies.mediaReferenceId IS NOT NULL
                    AND TRIM(replies.mediaReferenceId) != ''
                )
            )
        ),
        updatedAt = :updatedAt
        WHERE id = :parentPostId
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
        val parentPostId = comment.parentPostId
            ?: throw IllegalArgumentException(
                "A comment needs a parent post."
            )

        require(
            comment.content.isNotBlank() ||
                !comment.mediaReferenceId.isNullOrBlank()
        ) {
            "A reply needs text or an image/GIF attachment."
        }

        require(!comment.postType.equals("REPOST", ignoreCase = true)) {
            "A repost cannot be inserted as a reply."
        }

        val parentPost = getPostForCountMaintenance(parentPostId)
            ?: throw IllegalArgumentException(
                "The parent post or comment no longer exists."
            )

        require(!parentPost.isDeleted) {
            "You cannot reply to an archived post or comment."
        }

        insertComment(comment)

        recalculateReplyCount(
            parentPostId = parentPostId
        )
    }

    // -----------------------------
    // ARCHIVE / RESTORE
    // -----------------------------

    @Query(
        """
        UPDATE posts
        SET isDeleted = 1,
            updatedAt = :time
        WHERE id = :postId
        AND isDeleted = 0
        """
    )
    suspend fun markPostArchived(
        postId: String,
        time: Long
    )

    @Query(
        """
        UPDATE posts
        SET isDeleted = 0,
            updatedAt = :time
        WHERE id = :postId
        AND isDeleted = 1
        """
    )
    suspend fun markPostRestored(
        postId: String,
        time: Long
    )

    /**
     * Archives a post and reconciles the denormalized counts affected
     * by removing that post from active content.
     *
     * - Replies/comments decrement their parent's effective reply count.
     * - Repost entries decrement their original post's repost count.
     * - The archived post retains its own likes and child records so
     *   restoring it does not destroy interaction history.
     */
    @Transaction
    suspend fun archivePostAndUpdateCounts(
        postId: String,
        time: Long = System.currentTimeMillis()
    ): Boolean {
        val post = getPostForCountMaintenance(postId)
            ?: return false

        if (post.isDeleted) {
            return false
        }

        markPostArchived(
            postId = postId,
            time = time
        )

        post.parentPostId
            ?.takeIf { it.isNotBlank() }
            ?.let { parentId ->
                recalculateReplyCount(
                    parentPostId = parentId,
                    updatedAt = time
                )
            }

        if (
            post.postType.equals("REPOST", ignoreCase = true) &&
            !post.quotedPostId.isNullOrBlank()
        ) {
            recalculateRepostCount(
                originalPostId = post.quotedPostId,
                updatedAt = time
            )
        }

        return true
    }

    /**
     * Restores an archived post and reconciles its own counts plus
     * the parent/original post count affected by restoring it.
     */
    @Transaction
    suspend fun restorePostAndUpdateCounts(
        postId: String,
        time: Long = System.currentTimeMillis()
    ): Boolean {
        val post = getPostForCountMaintenance(postId)
            ?: return false

        if (!post.isDeleted) {
            return false
        }

        markPostRestored(
            postId = postId,
            time = time
        )

        recalculateLikeCount(postId)

        recalculateReplyCount(
            parentPostId = postId,
            updatedAt = time
        )

        recalculateRepostCount(
            originalPostId = postId,
            updatedAt = time
        )

        post.parentPostId
            ?.takeIf { it.isNotBlank() }
            ?.let { parentId ->
                recalculateReplyCount(
                    parentPostId = parentId,
                    updatedAt = time
                )
            }

        if (
            post.postType.equals("REPOST", ignoreCase = true) &&
            !post.quotedPostId.isNullOrBlank()
        ) {
            recalculateRepostCount(
                originalPostId = post.quotedPostId,
                updatedAt = time
            )
        }

        return true
    }
}
