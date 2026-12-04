package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.dao.PostDao
import com.socialsim.app.data.model.FeedPost
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Provides the read-only foundation for the Home timeline.
 *
 * Batch 1 deliberately displays PUBLIC posts only. Following-based filtering,
 * private/follower visibility, and post creation are handled in later batches.
 */
class PostRepository(
    private val postDao: PostDao,
    private val accountDao: AccountDao
) {
    val publicTimeline: Flow<List<FeedPost>> =
        combine(
            postDao.getTimeline(),
            accountDao.getAll()
        ) { posts, accounts ->
            val accountsById = accounts.associateBy { it.id }

            posts
                .asSequence()
                .filter { it.visibility.equals("PUBLIC", ignoreCase = true) }
                .sortedByDescending { it.createdAt }
                .map { post ->
                    FeedPost(
                        post = post,
                        author = accountsById[post.authorAccountId]
                    )
                }
                .toList()
        }
}
