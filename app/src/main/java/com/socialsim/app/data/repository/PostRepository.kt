package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.PostDao
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.model.FeedPost
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Handles local post creation and management, and supplies the Home timeline.
 *
 * The account is the database owner of every post. A character can optionally
 * be recorded as the visible author while the owning account remains attached.
 */
class PostRepository(
    private val postDao: PostDao,
    private val accountDao: AccountDao,
    private val characterDao: CharacterDao
) {
    val activeAccounts = accountDao.getActiveAccounts()

    val characters = characterDao.getAll()

    val publicTimeline: Flow<List<FeedPost>> =
        combine(
            postDao.getTimeline(),
            accountDao.getAll(),
            characterDao.getAll()
        ) { posts, accounts, characters ->
            val accountsById = accounts.associateBy { it.id }
            val charactersById = characters.associateBy { it.id }

            posts
                .asSequence()
                .filter { it.visibility.equals("PUBLIC", ignoreCase = true) }
                .sortedByDescending { it.createdAt }
                .map { post ->
                    FeedPost(
                        post = post,
                        author = accountsById[post.authorAccountId],
                        authorCharacter = post.authorCharacterId?.let(charactersById::get)
                    )
                }
                .toList()
        }

    fun postsForAccount(accountId: String): Flow<List<PostEntity>> {
        return postDao.getForAccount(accountId)
    }

    suspend fun createTextPost(
        accountId: String,
        characterId: String?,
        content: String
    ) {
        val cleanedContent = content.trim()
        require(cleanedContent.isNotEmpty()) {
            "A post cannot be empty."
        }

        require(accountDao.getById(accountId) != null) {
            "The selected account no longer exists."
        }

        if (characterId != null) {
            require(characterDao.getById(characterId) != null) {
                "The selected character no longer exists."
            }
        }

        postDao.insert(
            PostEntity(
                authorAccountId = accountId,
                authorCharacterId = characterId,
                content = cleanedContent,
                postType = "TEXT",
                visibility = "PUBLIC"
            )
        )
    }

    suspend fun updateTextPost(
        postId: String,
        accountId: String,
        characterId: String?,
        content: String
    ) {
        val cleanedContent = content.trim()
        require(cleanedContent.isNotEmpty()) {
            "A post cannot be empty."
        }

        val existingPost = postDao.getById(postId)
            ?: throw IllegalArgumentException("This post no longer exists.")

        require(existingPost.authorAccountId == accountId) {
            "You can only edit posts owned by the selected account."
        }

        require(!existingPost.isDeleted) {
            "An archived post cannot be edited."
        }

        if (characterId != null) {
            require(characterDao.getById(characterId) != null) {
                "The selected character no longer exists."
            }
        }

        postDao.update(
            existingPost.copy(
                authorCharacterId = characterId,
                content = cleanedContent,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun archivePost(
        postId: String,
        accountId: String
    ) {
        val existingPost = postDao.getById(postId)
            ?: throw IllegalArgumentException("This post no longer exists.")

        require(existingPost.authorAccountId == accountId) {
            "You can only delete posts owned by the selected account."
        }

        require(!existingPost.isDeleted) {
            "This post is already archived."
        }

        postDao.archive(postId)
    }
}
