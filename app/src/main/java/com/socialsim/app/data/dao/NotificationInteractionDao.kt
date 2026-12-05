
package com.socialsim.app.data.dao

import androidx.room.Dao
import androidx.room.Query
import com.socialsim.app.data.entity.PostLikeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationInteractionDao {

    @Query(
        """
        SELECT post_likes.*
        FROM post_likes
        INNER JOIN posts
            ON posts.id = post_likes.postId
        WHERE posts.authorAccountId = :ownerAccountId
            AND post_likes.accountId != :ownerAccountId
            AND posts.isDeleted = 0
        ORDER BY post_likes.createdAt DESC
        """
    )
    fun observeLikesOnAccountPosts(
        ownerAccountId: String
    ): Flow<List<PostLikeEntity>>
}
