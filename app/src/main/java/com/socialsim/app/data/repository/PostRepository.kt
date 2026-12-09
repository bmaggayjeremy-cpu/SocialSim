
package com.socialsim.app.data.repository

import com.socialsim.app.ai.autonomy.LiveAutonomyRuntime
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
    val authorCharacter: CharacterEntity?,
    val parentHandle: String = "unknown"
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

    /**
     * A post is suitable for a standalone card when it has text
     * or a media reference. Media-only posts remain valid.
     */
    private fun PostEntity.hasRenderableContent(): Boolean {
        return content.isNotBlank() ||
            !mediaReferenceId.isNullOrBlank()
    }

    private fun PostEntity.isRepostEntry(): Boolean {
        return postType.equals("REPOST", ignoreCase = true)
    }

    private fun PostEntity.isReplyEntry(): Boolean {
        return parentPostId != null &&
            !isRepostEntry()
    }

    val publicTimeline: Flow<List<FeedPost>> =
        combine(
            postDao.getTimeline(),
            accountDao.getAll(),
            characterDao.getAll()
        ) { posts, accounts, characters ->
            val accountsById = accounts.associateBy { it.id }
            val charactersById = characters.associateBy { it.id }

            posts.asSequence()
                .filter { post ->
                    post.parentPostId == null &&
                        !post.postType.equals("COMMENT", ignoreCase = true) &&
                        !post.postType.equals("REPLY", ignoreCase = true) &&
                        !post.isRepostEntry() &&
                        post.hasRenderableContent() &&
                        post.visibility.equals("PUBLIC", ignoreCase = true)
                }
                .sortedByDescending { it.createdAt }
                .map { post ->
                    FeedPost(
                        post = post,
                        author = accountsById[post.authorAccountId],
                        authorCharacter = post.authorCharacterId
                            ?.let(charactersById::get)
                    )
                }
                .toList()
        }

    /**
     * Returns account posts that are suitable for their respective
     * profile tabs. Empty repost records are retained because repost
     * entries intentionally have no body of their own.
     */
    fun postsForAccount(accountId: String): Flow<List<PostEntity>> =
        postDao.getForAccount(accountId).map { posts ->
            posts.filter { post ->
                post.isRepostEntry() || post.hasRenderableContent()
            }
        }

    fun repostsForAccount(accountId: String): Flow<List<PostEntity>> =
        postsForAccount(accountId).map { posts ->
            posts.filter { post ->
                post.isRepostEntry() &&
                    !post.quotedPostId.isNullOrBlank() &&
                    !post.isDeleted
            }
        }

    fun repliesForAccount(accountId: String): Flow<List<PostEntity>> =
        postsForAccount(accountId).map { posts ->
            posts.filter { post ->
                post.isReplyEntry() &&
                    !post.isDeleted &&
                    post.hasRenderableContent()
            }
        }

    fun likedPostsForAccount(accountId: String): Flow<List<PostEntity>> =
        interactionDao.getLikedPostsForAccount(accountId)

    fun mediaUriForPost(mediaReferenceId: String?): Flow<String?> {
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

        // Wake the foreground autonomy loop immediately after the post is saved.
        LiveAutonomyRuntime.requestImmediateCycle()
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

        val archived = interactionDao.archivePostAndUpdateCounts(postId)

        require(archived) {
            "This post could not be archived because it is no longer available."
        }
    }

    /**
     * Restores an archived post through the same transactional
     * count-reconciliation path used by the DAO.
     */
    suspend fun restorePost(
        postId: String,
        accountId: String
    ) {
        val existingPost = postDao.getById(postId)
            ?: throw IllegalArgumentException(
                "This post no longer exists."
            )

        require(existingPost.authorAccountId == accountId) {
            "You can only restore posts owned by the selected account."
        }

        require(existingPost.isDeleted) {
            "This post is not archived."
        }

        val restored = interactionDao.restorePostAndUpdateCounts(postId)

        require(restored) {
            "This post could not be restored."
        }
    }

    fun isLiked(
        postId: String,
        accountId: String
    ): Flow<Boolean> =
        interactionDao.isLiked(postId, accountId)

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

        require(!originalPost.isRepostEntry()) {
            "A repost entry cannot be reposted again."
        }

        require(originalPost.hasRenderableContent()) {
            "This post has no text or available media to repost."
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

    fun commentsForPost(
        parentPostId: String
    ): Flow<List<FeedComment>> =
        combine(
            postDao.getTimeline(),
            accountDao.getAll(),
            characterDao.getAll()
        ) { allPosts, accounts, characters ->
            val accountsById = accounts.associateBy { it.id }
            val charactersById = characters.associateBy { it.id }
            val postsById = allPosts.associateBy { it.id }
            val descendants = mutableListOf<PostEntity>()
            var parentIds = setOf(parentPostId)
            val visited = mutableSetOf(parentPostId)

            // Walk every depth of the reply tree, not only direct children.
            while (parentIds.isNotEmpty()) {
                val children = allPosts.filter { post ->
                    post.parentPostId != null &&
                        post.parentPostId in parentIds &&
                        post.id !in visited &&
                        !post.isDeleted &&
                        !post.isRepostEntry() &&
                        post.hasRenderableContent()
                }.sortedBy { it.createdAt }
                if (children.isEmpty()) break
                descendants.addAll(children)
                visited.addAll(children.map { it.id })
                parentIds = children.map { it.id }.toSet()
            }

            descendants.map { post ->
                val parent = post.parentPostId?.let(postsById::get)
                val parentHandle = parent?.let { parentPost ->
                    val parentCharacter = parentPost.authorCharacterId
                        ?.let(charactersById::get)
                    parentCharacter?.username
                        ?: accountsById[parentPost.authorAccountId]?.username
                        ?: "unknown"
                } ?: "unknown"

                FeedComment(
                    post = post,
                    author = accountsById[post.authorAccountId],
                    authorCharacter = post.authorCharacterId?.let(charactersById::get),
                    parentHandle = parentHandle
                )
            }
        }

    suspend fun createComment(
        parentPostId: String,
        accountId: String,
        characterId: String?,
        content: String,
        mediaReferenceId: String? = null
    ) {
        val cleanedContent = content.trim()

        require(
            cleanedContent.isNotEmpty() ||
                !mediaReferenceId.isNullOrBlank()
        ) {
            "A reply needs text or an image/GIF attachment."
        }

        val authorAccount = accountDao.getById(accountId)
            ?: throw IllegalArgumentException(
                "The selected account no longer exists."
            )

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

        require(!parentPost.isRepostEntry()) {
            "You cannot reply directly to a repost entry."
        }

        require(parentPost.hasRenderableContent()) {
            "You cannot reply to an empty or unavailable post."
        }

        if (!mediaReferenceId.isNullOrBlank()) {
            val media = mediaReferenceDao.getById(mediaReferenceId)
                ?: throw IllegalArgumentException(
                    "The selected attachment could not be found."
                )

            require(media.ownerAccountId == accountId) {
                "The selected attachment does not belong to this account."
            }

            require(media.mediaType.equals("IMAGE", ignoreCase = true)) {
                "Replies can only include image or GIF attachments."
            }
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
            mediaReferenceId = mediaReferenceId,
            visibility = parentPost.visibility
        )

        interactionDao.insertCommentAndUpdateCount(comment)

        // Only a human MAIN/ALT reply should wake the AI social feed.
        if (
            authorAccount.accountType.equals("MAIN", ignoreCase = true) ||
            authorAccount.accountType.equals("ALT", ignoreCase = true)
        ) {
            LiveAutonomyRuntime.requestImmediateCycle()
        }
    }
}
