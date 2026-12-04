package com.socialsim.app.data.model

import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.PostEntity

/**
 * A timeline post paired with its author account.
 *
 * The author is nullable so older or inconsistent rows can still be
 * represented safely instead of crashing the feed.
 */
data class FeedPost(
    val post: PostEntity,
    val author: AccountEntity?
)
