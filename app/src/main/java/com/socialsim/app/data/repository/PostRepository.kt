
package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.MediaReferenceDao
import com.socialsim.app.data.dao.PostDao
import com.socialsim.app.data.dao.PostInteractionDao
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.model.FeedPost
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

data class FeedComment(
    val post: PostEntity,
    val author: AccountEntity?,
    val authorCharacter: CharacterEntity?
)

class PostRepository(
    private val postDao: PostDao,
    private val accountDao: AccountDao,
    private val characterDao: CharacterDao,
    private val interactionDao: PostInteractionDao,
    private val mediaReferenceDao: MediaReferenceDao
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
                .filter { post ->
                    post.parentPostId == null &&
                        post.visibility.equals(
                            "PUBLIC",
                            ignoreCase = true
                        )
                }
                .sortedByDescending { it.createdAt }
                .map { post ->
                    FeedPost(
                        post = post,
                        author = accountsById[post.authorAccountId],
                        authorCharacter = post.authorCharacterId?.let(
                            charactersById::get
                        )
                    )
                }
                .toList()
        }

    fun postsForAccount(
        accountId: String
    ): Flow<List<PostEntity>> {
        return postDao.getForAccount(accountId)
    }

    fun repostsForAccount(
        accountId: String
    ): Flow<List<PostEntity>> {
        return postDao.getForAccount(accountId).map { posts ->
            posts.filter { post ->
                post.postType.equals(
                    "REPOST",
                    ignoreCase = true
                ) && post.quotedPostId != null
            }
        }
    }

    fun likedPostsForAccount(
        accountId: String
    ): Flow<List<PostEntity>> {
        return interactionDao.getLikedPostsForAccount(accountId)
    }

    fun mediaUriForPost(
        mediaReferenceId: String?
    ): Flow<String?> {
        if (mediaReferenceId.isNullOrBlank()) {
            return flowOf(null)
        }

        return flow {
            emit(
                mediaReferenceDao
                    .getById(mediaReferenceId)
                    ?.localUri
            )
        }
    }

    // -----------------------------
    // POST CREATION AND MANAGEMENT
    // -----------------------------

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
            ?: throw IllegalArgumentException(
                "This post no longer exists."
            )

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
            ?: throw IllegalArgumentException(
                "This post no longer exists."
            )

        require(existingPost.authorAccountId == accountId) {
            "You can only delete posts owned by the selected account."
        }

        require(!existingPost.isDeleted) {
            "This post is already archived."
        }

        postDao.archive(postId)
    }

    // -----------------------------
    // LIKES
    // -----------------------------

    fun isLiked(
        postId: String,
        accountId: String
    ): Flow<Boolean> {
        return interactionDao.isLiked(postId, accountId)
    }

    suspend fun toggleLike(
        postId: String,
        accountId: String
    ) {
        require(accountDao.getById(accountId) != null) {
            "The selected account no longer exists."
        }

        val post = postDao.getById(postId)
            ?: throw IllegalArgumentException(
                "This post no longer exists."
            )

        require(!post.isDeleted) {
            "This post is no longer available."
        }

        interactionDao.toggleLike(
            postId = postId,
            accountId = accountId
        )
    }

    // -----------------------------
    // REPOSTS
    // -----------------------------

    suspend fun repost(
        postId: String,
        accountId: String,
        characterId: String?
    ): Boolean {
        require(accountDao.getById(accountId) != null) {
            "The selected account no longer exists."
        }

        if (characterId != null) {
            require(characterDao.getById(characterId) != null) {
                "The selected character no longer exists."
            }
        }

        val originalPost = postDao.getById(postId)
            ?: throw IllegalArgumentException(
                "This post no longer exists."
            )

        require(!originalPost.isDeleted) {
            "This post is no longer available."
        }

        require(originalPost.parentPostId == null) {
            "Comments and replies cannot be reposted."
        }

        require(
            !originalPost.postType.equals(
                "REPOST",
                ignoreCase = true
            )
        ) {
            "A repost entry cannot be reposted again."
        }

        val repostEntry = PostEntity(
            authorAccountId = accountId,
            authorCharacterId = characterId,
            content = "",
            postType = "REPOST",
            quotedPostId = originalPost.id,
            visibility = originalPost.visibility
        )

        return interactionDao.insertRepostAndUpdateCount(
            repost = repostEntry,
            originalPostId = originalPost.id
        )
    }

    // -----------------------------
    // COMMENTS AND REPLIES
    // -----------------------------

    fun commentsForPost(
        parentPostId: String
    ): Flow<List<FeedComment>> {

        return combine(
            interactionDao.getChildPosts(parentPostId),
            accountDao.getAll(),
            characterDao.getAll()
        ) { posts, accounts, characters ->

            val accountsById = accounts.associateBy { it.id }
            val charactersById = characters.associateBy { it.id }

            posts.map { post ->
                FeedComment(
                    post = post,
                    author = accountsById[post.authorAccountId],
                    authorCharacter = post.authorCharacterId?.let(
                        charactersById::get
                    )
                )
            }
        }
    }

    suspend fun createComment(
        parentPostId: String,
        accountId: String,
        characterId: String?,
        content: String
    ) {
        val cleanedContent = content.trim()

        require(cleanedContent.isNotEmpty()) {
            "A comment cannot be empty."
        }

        require(accountDao.getById(accountId) != null) {
            "The selected account no longer exists."
        }

        if (characterId != null) {
            require(characterDao.getById(characterId) != null) {
                "The selected character no longer exists."
            }
        }

        val parentPost = postDao.getById(parentPostId)
            ?: throw IllegalArgumentException(
                "The post or comment no longer exists."
            )

        require(!parentPost.isDeleted) {
            "You cannot reply to an archived post or comment."
        }

        val newPostType = if (parentPost.parentPostId == null) {
            "COMMENT"
        } else {
            "REPLY"
        }

        val comment = PostEntity(
            authorAccountId = accountId,
            authorCharacterId = characterId,
            content = cleanedContent,
            postType = newPostType,
            parentPostId = parentPostId,
            visibility = parentPost.visibility
        )

        interactionDao.insertCommentAndUpdateCount(comment)
    }
}
