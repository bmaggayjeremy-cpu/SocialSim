package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.PostDao
import com.socialsim.app.data.dao.PostInteractionDao
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.PostEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class ModeratableMajorContent(
    val post: PostEntity,
    val account: AccountEntity,
    val character: CharacterEntity
)

class MajorAIModerationRepository(
    private val postDao: PostDao,
    private val accountDao: AccountDao,
    private val characterDao: CharacterDao,
    private val postInteractionDao: PostInteractionDao
) {

    /**
     * Only content meeting BOTH conditions is included:
     *
     * 1. The owning account is an AI account.
     * 2. The linked character is a major character.
     *
     * NPC content and Main/Alt account content are excluded.
     *
     * PostDao.getTimeline() includes top-level posts, comments,
     * and replies, while excluding already archived content.
     */
    val moderatableContent: Flow<List<ModeratableMajorContent>> =
        combine(
            postDao.getTimeline(),
            accountDao.getAll(),
            characterDao.getAll()
        ) { posts, accounts, characters ->

            val accountsById = accounts.associateBy { it.id }
            val charactersById = characters.associateBy { it.id }

            posts.mapNotNull { post ->

                val account = accountsById[post.authorAccountId]
                    ?: return@mapNotNull null

                val characterId = post.authorCharacterId
                    ?: return@mapNotNull null

                val character = charactersById[characterId]
                    ?: return@mapNotNull null

                val isAIAccount = account.accountType
                    .trim()
                    .equals("AI", ignoreCase = true)

                if (!isAIAccount || !character.isMajorCharacter) {
                    return@mapNotNull null
                }

                ModeratableMajorContent(
                    post = post,
                    account = account,
                    character = character
                )
            }.sortedByDescending { it.post.createdAt }
        }

    /**
     * Archives content only when it still belongs to an AI account
     * and a major character.
     *
     * The interaction DAO performs the archive and all affected
     * parent/original count reconciliation in one Room transaction.
     *
     * This check deliberately rejects NPCs and Main/Alt accounts.
     */
    suspend fun archiveMajorAIContent(postId: String) {

        val post = postDao.getById(postId)
            ?: throw IllegalArgumentException(
                "This post or comment no longer exists."
            )

        require(!post.isDeleted) {
            "This content is already archived."
        }

        val account = accountDao.getById(post.authorAccountId)
            ?: throw IllegalArgumentException(
                "The owning account no longer exists."
            )

        require(
            account.accountType.trim()
                .equals("AI", ignoreCase = true)
        ) {
            "Only AI account content can be moderated here."
        }

        val characterId = post.authorCharacterId
            ?: throw IllegalArgumentException(
                "This content is not linked to a major character."
            )

        val character = characterDao.getById(characterId)
            ?: throw IllegalArgumentException(
                "The author character no longer exists."
            )

        require(character.isMajorCharacter) {
            "NPC content cannot be moderated through major AI controls."
        }

        val archived = postInteractionDao.archivePostAndUpdateCounts(
            postId = postId
        )

        require(archived) {
            "This content could not be archived because it is no longer available."
        }
    }
}
