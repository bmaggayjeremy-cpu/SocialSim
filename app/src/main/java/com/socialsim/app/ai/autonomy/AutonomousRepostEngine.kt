package com.socialsim.app.ai.autonomy

import androidx.room.withTransaction
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.repository.MemoryRepository
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.RelationshipRepository
import com.socialsim.app.data.repository.SocialSimulationRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Locale

/**
 * Allows an autonomous character to choose a relevant public post
 * and repost it using the existing quotedPostId/REPOST representation.
 *
 * All database operations use existing Room v4 entities and DAOs.
 */
class AutonomousRepostEngine(
    private val database: AppDatabase,
    private val modelSwapper: LlamaModelSwapper,
    private val postViewStore: PostViewStore
) {

    companion object {
        private const val MAX_CANDIDATES = 8
        private const val MAX_GENERATION_TOKENS = 112
        private const val MODEL_CONTEXT_SIZE = 2048
    }

    private val characterDao = database.characterDao()
    private val accountDao = database.accountDao()
    private val linkDao = database.characterAccountLinkDao()
    private val postDao = database.postDao()
    private val interactionDao = database.postInteractionDao()

    private val memoryManager = CharacterMemoryManager(
        MemoryRepository(
            memoryDao = database.memoryDao(),
            characterDao = characterDao
        )
    )

    private val promptBuilder = CharacterPromptBuilder(
        characterDao = characterDao,
        relationshipDao = database.relationshipDao(),
        memoryManager = memoryManager
    )

    private val relationshipRepository =
        RelationshipRepository(
            characterDao = characterDao,
            relationshipDao = database.relationshipDao(),
            memoryDao = database.memoryDao()
        )

    private val simulationRepository =
        SocialSimulationRepository(
            database = database,
            relationshipRepository = relationshipRepository
        )

    private suspend fun recordAutonomyPostView(postId: String) {
        val post = postDao.getById(postId) ?: return
        val interactionCount = (
            post.likeCount.toLong() +
                post.repostCount.toLong() +
                post.replyCount.toLong()
            ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
        try {
            postViewStore.recordAutonomyView(postId, interactionCount)
        } catch (_: Exception) {
            // View telemetry must never prevent an autonomous repost.
        }
    }

    suspend fun tryRepost(
        characterId: String
    ): Boolean {

        if (characterId.isBlank()) return false

        val character =
            characterDao.getById(characterId) ?: return false

        if (!character.isActive || character.isPaused) {
            return false
        }

        val link =
            linkDao.getByCharacterId(characterId) ?: return false

        val account =
            accountDao.getById(link.accountId) ?: return false

        if (
            !account.isActive ||
            !account.accountType.equals("AI", ignoreCase = true)
        ) {
            return false
        }

        val candidates = postDao.getTimeline()
            .first()
            .asSequence()
            .filter { post ->
                !post.isDeleted &&
                    post.visibility.equals("PUBLIC", true) &&
                    !post.postType.equals("REPOST", true) &&
                    post.authorAccountId != account.id
            }
            .sortedByDescending { it.createdAt }
            .take(MAX_CANDIDATES)
            .toList()

        for (candidate in candidates) {
            recordAutonomyPostView(candidate.id)
        }

        if (candidates.isEmpty()) return false

        val role = if (character.isMajorCharacter) {
            ModelRole.MAJOR_SOCIAL
        } else {
            ModelRole.NPC_SOCIAL
        }

        val candidateContext = buildString {
            appendLine("PUBLIC POSTS AVAILABLE FOR REPOSTING:")

            candidates.forEachIndexed { index, post ->
                appendLine("${index + 1}. POST_ID=${post.id}")
                appendLine("Author account ID: ${post.authorAccountId}")
                appendLine("Post type: ${post.postType}")
                appendLine("Content: ${post.content.take(350)}")
                appendLine()
            }
        }

        val basePrompt = promptBuilder.buildPrompt(
            characterId = character.id,
            modelRole = role,
            currentUserMessage =
                "Decide whether you would naturally repost one of these public posts.",
            recentMessages = emptyList(),
            interactionContext = candidateContext,
            maximumRecentMessages = 0,
            maximumMemoriesPerLayer = 5
        )

        val prompt = buildString {
            appendLine(
                "You are one specific fictional social-media character."
            )
            appendLine(
                "Choose whether this character would genuinely want to repost a supplied post."
            )
            appendLine(
                "Consider the character's personality, background, interests, dislikes, and relationships."
            )
            appendLine(
                "Do not repost merely to appear active."
            )
            appendLine(
                "Only choose a POST_ID from the supplied candidate list."
            )
            appendLine()
            appendLine("Return exactly one JSON object.")
            appendLine("""Repost: {"action":"REPOST","postId":"..."}""")
            appendLine("""Do nothing: {"action":"NONE"}""")
            appendLine()
            appendLine("CHARACTER CONTEXT:")
            appendLine(basePrompt)
        }

        val generated = modelSwapper.generate(
            role = role,
            prompt = prompt,
            maxTokens = MAX_GENERATION_TOKENS,
            contextSize = MODEL_CONTEXT_SIZE
        ).getOrThrow()

        val start = generated.indexOf('{')
        val end = generated.lastIndexOf('}')

        if (start < 0 || end <= start) {
            return false
        }

        val action = try {
            JSONObject(generated.substring(start, end + 1))
        } catch (_: Exception) {
            return false
        }

        if (
            action.optString("action", "NONE")
                .uppercase(Locale.ROOT) != "REPOST"
        ) {
            return false
        }

        val selectedPostId =
            action.optString("postId", "").trim()

        val selectedCandidate =
            candidates.firstOrNull { it.id == selectedPostId }
                ?: return false

        val originalPost =
            postDao.getById(selectedCandidate.id) ?: return false

        if (
            originalPost.isDeleted ||
            !originalPost.visibility.equals("PUBLIC", true) ||
            originalPost.postType.equals("REPOST", true) ||
            originalPost.authorAccountId == account.id
        ) {
            return false
        }

        if (
            interactionDao.getRepost(
                originalPostId = originalPost.id,
                accountId = account.id
            ) != null
        ) {
            return false
        }

        val repost = PostEntity(
            authorAccountId = account.id,
            authorCharacterId = character.id,
            content = "",
            postType = "REPOST",
            quotedPostId = originalPost.id,
            visibility = originalPost.visibility
        )

        val created = database.withTransaction {
            interactionDao.insertRepostAndUpdateCount(
                repost = repost,
                originalPostId = originalPost.id
            )
        }

        if (!created) return false
        recordAutonomyPostView(originalPost.id)

        simulationRepository.recordActivity(
            characterId = character.id,
            activityType = "REPOSTED",
            description =
                "Reposted a public post by account ${originalPost.authorAccountId}.",
            relatedEntityType = "POST",
            relatedEntityId = originalPost.id
        )

        return true
    }
}
