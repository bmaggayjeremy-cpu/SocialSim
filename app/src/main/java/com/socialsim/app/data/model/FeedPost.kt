package com.socialsim.app.data.model

import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity

/**
 * A timeline post paired with its owning account and optional character author.
 */
data class FeedPost(
    val post: PostEntity,
    val author: AccountEntity?,
    val authorCharacter: CharacterEntity? = null
)
