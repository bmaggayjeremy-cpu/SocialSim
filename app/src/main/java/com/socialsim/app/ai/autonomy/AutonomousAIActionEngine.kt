package com.socialsim.app.ai.autonomy

import androidx.room.withTransaction
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.ai.runtime.LlamaGenerationPriority
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.ConversationEntity
import com.socialsim.app.data.entity.ConversationParticipantEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.entity.PostLikeEntity
import com.socialsim.app.data.repository.MemoryRepository
import com.socialsim.app.data.repository.PostBookmarkStore
import com.socialsim.app.data.repository.PostViewStore
import com.socialsim.app.data.repository.RoleplayImageRepository
import com.socialsim.app.data.repository.RelationshipMetrics
import com.socialsim.app.data.repository.RelationshipMetricsStore
import com.socialsim.app.data.repository.RelationshipRepository
import com.socialsim.app.data.repository.SocialSimulationRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.math.min
import kotlin.random.Random

class AutonomousAIActionEngine(
    private val database: AppDatabase,
    private val modelSwapper: LlamaModelSwapper,
    private val relationshipMetricsStore: RelationshipMetricsStore? = null,
    private val bookmarkStore: PostBookmarkStore? = null,
    private val postViewStore: PostViewStore,
    private val localDreamBridge: LocalDreamBridge? = null,
    private val roleplayImageRepository: RoleplayImageRepository? = null
) {

    companion object {
        const val MAX_CANDIDATE_POSTS = 5
        const val MAX_CANDIDATE_ACCOUNTS = 4

        const val MAX_POST_LENGTH = 2000
        const val MAX_COMMENT_LENGTH = 1000
        const val MAX_MESSAGE_LENGTH = 1500

        private const val MAX_TIMELINE_SCAN = 100
        private const val MAX_PROFILE_MEMORIES = 3
        private const val MAX_GENERATION_TOKENS = 256
        private const val MODEL_CONTEXT_SIZE = 1536
        private const val LONELINESS_ACTIVITY_WINDOW_MILLIS =
            7L * 24L * 60L * 60L * 1000L
    }

    data class AutonomousActionResult(
        val actionType: String,
        val performed: Boolean,
        val detail: String,
        val shouldNotifyUser: Boolean = false
    )

    private data class RelationshipSignal(
        val characterId: String,
        val displayName: String,
        val label: String,
        val customLabel: String,
        val friendship: Double,
        val romance: Double,
        val rivalry: Double,
        val conflict: Double,
        val isObsessionSignal: Boolean = false
    )

    private data class DirectedMetricsSignal(
        val targetKey: String,
        val targetName: String,
        val metrics: RelationshipMetrics,
        val lonelinessScore: Int,
        val lonelinessTriggeredNow: Boolean
    )

    private data class ScoredPost(
        val post: PostEntity,
        val score: Double,
        val authorName: String,
        val relationshipDescription: String,
        val isPriorityHumanReply: Boolean = false
    )

    private data class ScoredAccount(
        val account: AccountEntity,
        val character: CharacterEntity?,
        val score: Double,
        val relationshipDescription: String
    )

    private data class CharacterProfileWeights(
        val positive: Map<String, Double>,
        val negative: Map<String, Double>,
        val personaDescription: String
    )

    private data class GeneratedAction(
        val action: String,
        val content: String = "",
        val postId: String = "",
        val accountId: String = ""
    )

    private val characterDao = database.characterDao()
    private val accountDao = database.accountDao()
    private val linkDao = database.characterAccountLinkDao()
    private val relationshipDao = database.relationshipDao()
    private val postDao = database.postDao()
    private val interactionDao = database.postInteractionDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()

    // Shared by the foreground runtime so adjacent characters naturally vary actions.
    private var lastCycleAction: String? = null

    private val relationshipRepository =
        RelationshipRepository(
            characterDao = characterDao,
            relationshipDao = relationshipDao,
            memoryDao = database.memoryDao()
        )

    private val simulationRepository =
        SocialSimulationRepository(
            database = database,
            relationshipRepository = relationshipRepository
        )

    private val memoryManager =
        CharacterMemoryManager(
            MemoryRepository(
                memoryDao = database.memoryDao(),
                characterDao = characterDao
            )
        )

    private val promptBuilder =
        CharacterPromptBuilder(
            characterDao = characterDao,
            relationshipDao = relationshipDao,
            memoryManager = memoryManager
        )

    suspend fun performOneAction(
        characterId: String
    ): Result<AutonomousActionResult> {
        return try {
            Result.success(
                performOneActionInternal(characterId)
            )
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    private suspend fun performOneActionInternal(
        characterId: String
    ): AutonomousActionResult {

        require(characterId.isNotBlank()) {
            "A character ID is required."
        }

        val character =
            characterDao.getById(characterId)
                ?: throw IllegalArgumentException(
                    "The character could not be found."
                )

        require(character.isActive && !character.isPaused) {
            "This character is inactive or paused."
        }

        val link =
            linkDao.getByCharacterId(character.id)
                ?: throw IllegalStateException(
                    "This character does not have a linked AI account."
                )

        val account =
            accountDao.getById(link.accountId)
                ?: throw IllegalStateException(
                    "The character's linked account could not be found."
                )

        require(account.isActive && account.accountType == "AI") {
            "The linked account is not an active AI account."
        }

        val modelRole =
            if (character.isMajorCharacter) {
                ModelRole.MAJOR_SOCIAL
            } else {
                ModelRole.NPC_SOCIAL
            }

        val profileWeights =
            buildCharacterProfileWeights(character)

        val relationshipSignals =
            loadRelationshipSignals(character)

        val directedMetricsSignals =
            loadDirectedMetricsSignals(
                character = character,
                ownAccount = account
            )

        val candidatePosts =
            selectPersonalizedPosts(
                character = character,
                ownAccountId = account.id,
                profileWeights = profileWeights,
                relationships = relationshipSignals
            )

        // Every candidate in this bounded set was read/evaluated by this character.
        for (candidate in candidatePosts) {
            recordAutonomyPostView(candidate.post.id)
        }

        val candidateAccounts =
            selectPersonalizedAccounts(
                ownAccountId = account.id,
                profileWeights = profileWeights,
                relationships = relationshipSignals
            )

        // Human replies to this character's own posts keep priority over
        // the ordinary randomized feed-action mix.
        val priorityHumanReply = candidatePosts.firstOrNull {
            it.isPriorityHumanReply
        }
        val selectedAction = if (priorityHumanReply != null) {
            GeneratedAction(
                action = "COMMENT",
                postId = priorityHumanReply.post.id
            )
        } else {
            selectCycleAction(
                account = account,
                candidatePosts = candidatePosts
            )
        }

        if (selectedAction.action == "POST" || selectedAction.action == "COMMENT") {
            val selectedPost = candidatePosts.firstOrNull { it.post.id == selectedAction.postId }
            val generationPrompt = buildString {
                append("You are ").append(character.displayName.take(28))
                    .append(", a real person using a social app. ")
                append("Personality: ").append(character.personality.take(110)).append(". ")
                if (character.likes.isNotBlank()) {
                    append("Interests: ").append(character.likes.take(80)).append(". ")
                }
                if (selectedAction.action == "POST") {
                    append("Write one original, natural public timeline post in your own voice. ")
                    append("Vary phrasing; avoid generic templates, repeated openings, and engagement-bait endings. ")
                    append("Sound casual and specific to your personality. ")
                    append("""Return JSON: {"action":"POST","content":"your post text"}. """)
                } else {
                    append("Write a natural, relevant comment on this public post by ")
                        .append(selectedPost?.authorName?.take(30) ?: "another user")
                        .append(": ")
                        .append(selectedPost?.post?.content?.take(240) ?: "")
                        .append(". Keep it conversational and specific; do not restate the whole post. ")
                    append("""Return JSON: {"action":"COMMENT","content":"your comment"}. """)
                }
                append("Content must be only the actual post or comment: no labels, quotes, asterisk actions, ")
                append("stage directions, or narration. Never mention being an AI, bot, actor, or in character.")
            }.take(900)

            val generated = modelSwapper.generate(
                role = modelRole,
                prompt = generationPrompt,
                maxTokens = MAX_GENERATION_TOKENS,
                contextSize = MODEL_CONTEXT_SIZE,
                priority = if (character.isMajorCharacter) {
                    LlamaGenerationPriority.MAJOR_CHARACTER
                } else {
                    LlamaGenerationPriority.NPC_AUTONOMY
                }
            ).getOrThrow()

            val parsed = parseAction(generated)
            val generatedContent = if (parsed.action == selectedAction.action) {
                parsed.content
            } else {
                ""
            }
            val cleanedContent = cleanGeneratedSocialText(
                generatedContent,
                if (selectedAction.action == "POST") MAX_POST_LENGTH else MAX_COMMENT_LENGTH
            )
            if (cleanedContent.isBlank()) {
                return AutonomousActionResult(
                    actionType = selectedAction.action,
                    performed = false,
                    detail = "The model did not return usable original text; no canned fallback was used."
                )
            }

            return executeAction(
                character = character,
                account = account,
                action = selectedAction.copy(content = cleanedContent),
                candidatePosts = candidatePosts,
                candidateAccounts = candidateAccounts
            )
        }

        return executeAction(
            character = character,
            account = account,
            action = selectedAction,
            candidatePosts = candidatePosts,
            candidateAccounts = candidateAccounts
        )
    }

    private suspend fun selectCycleAction(
        account: AccountEntity,
        candidatePosts: List<ScoredPost>
    ): GeneratedAction {
        val eligiblePosts = candidatePosts.filter {
            it.post.authorAccountId != account.id &&
                !it.post.isDeleted &&
                it.post.visibility.equals("PUBLIC", ignoreCase = true) &&
                !it.post.postType.equals("REPOST", ignoreCase = true)
        }
        val unliked = mutableListOf<ScoredPost>()
        val unreposted = mutableListOf<ScoredPost>()
        for (candidate in eligiblePosts) {
            if (interactionDao.getLike(candidate.post.id, account.id) == null) {
                unliked += candidate
            }
            if (interactionDao.getRepost(candidate.post.id, account.id) == null) {
                unreposted += candidate
            }
        }
        val favorites = bookmarkStore
            ?.observeFavoritePostIds(account.id)
            ?.first()
            .orEmpty()
        val notFavorited = eligiblePosts.filter { it.post.id !in favorites }

        val options = mutableListOf<Triple<String, Int, List<ScoredPost>>>()
        if (unliked.isNotEmpty()) options += Triple("LIKE", 20, unliked)
        if (eligiblePosts.isNotEmpty()) options += Triple("COMMENT", 20, eligiblePosts)
        if (unreposted.isNotEmpty()) options += Triple("REPOST", 20, unreposted)
        if (bookmarkStore != null && notFavorited.isNotEmpty()) {
            options += Triple("BOOKMARK", 20, notFavorited)
        }
        options += Triple("POST", 20, emptyList())

        // Avoid consecutive identical choices when another eligible action exists.
        // Equal weights give every available action a fair chance over time.
        val variedOptions = options.filterNot { it.first == lastCycleAction }
            .ifEmpty { options }

        var roll = Random.nextInt(variedOptions.sumOf { it.second })
        val selected = variedOptions.first { option ->
            roll -= option.second
            roll < 0
        }
        lastCycleAction = selected.first

        if (selected.first == "POST") return GeneratedAction(action = "POST")

        val target = selected.third.random()
        return GeneratedAction(action = selected.first, postId = target.post.id)
    }

    private fun cleanGeneratedSocialText(
        generatedText: String,
        maximumLength: Int
    ): String {
        var cleaned = generatedText.trim()
        cleaned = Regex("(?i)^(?:post|comment|content)\\s*:\\s*")
            .replaceFirst(cleaned, "")
            .trim()
        if (
            cleaned.length >= 2 &&
            ((cleaned.first() == '"' && cleaned.last() == '"') ||
                (cleaned.startsWith("“") && cleaned.endsWith("”")) ||
                (cleaned.startsWith("'") && cleaned.endsWith("'")))
        ) {
            cleaned = cleaned.substring(1, cleaned.length - 1).trim()
        }
        cleaned = Regex("\\*[^*\\r\\n]{1,120}\\*")
            .replace(cleaned, " ")
            .replace("*", "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.take(maximumLength).trim()
    }

    private suspend fun recordAutonomyPostView(postId: String) {
        val post = postDao.getById(postId) ?: return
        val interactionCount = (
            post.likeCount.toLong() +
                post.repostCount.toLong() +
                post.replyCount.toLong()
            ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
        try {
            postViewStore.recordAutonomyView(
                postId = postId,
                minimumViewCount = interactionCount
            )
        } catch (_: Exception) {
            // View telemetry must never prevent a character action.
        }
    }

    // =========================================================
    // CHARACTER PERSONALIZATION
    // =========================================================

    private fun buildCharacterProfileWeights(
        character: CharacterEntity
    ): CharacterProfileWeights {

        val positive = mutableMapOf<String, Double>()
        val negative = mutableMapOf<String, Double>()

        addWeightedTerms(positive, character.likes, 6.0)
        addWeightedTerms(positive, character.additionalTraits, 3.5)
        addWeightedTerms(positive, character.personality, 2.5)
        addWeightedTerms(positive, character.background, 2.0)
        addWeightedTerms(positive, character.bio, 1.5)

        addWeightedTerms(negative, character.dislikes, 8.0)

        val personaText =
            listOf(
                character.displayName,
                character.bio,
                character.personality,
                character.background,
                character.additionalTraits,
                character.likes,
                character.dislikes
            ).joinToString(" ").lowercase(Locale.ROOT)

        when {
            character.age <= 29 -> {
                addWeightedTerms(
                    positive,
                    """
                    trends viral videos memes gaming music fashion
                    pop culture creators challenges social media
                    entertainment technology
                    """,
                    2.0
                )
            }

            character.age >= 60 -> {
                addWeightedTerms(
                    positive,
                    """
                    news family community gardening cooking history
                    practical advice phone tutorials technology
                    local events safety hobbies grandchildren
                    """,
                    2.0
                )
            }

            else -> {
                addWeightedTerms(
                    positive,
                    """
                    career home family hobbies travel cooking
                    technology finance community entertainment
                    """,
                    1.5
                )
            }
        }

        val grandparentPersona =
            personaText.contains("grandparent") ||
                personaText.contains("grandmother") ||
                personaText.contains("grandfather") ||
                personaText.contains("grandma") ||
                personaText.contains("grandpa")

        if (grandparentPersona) {
            addWeightedTerms(
                positive,
                """
                grandchildren family memories family activities
                recipes gardening life advice community
                """,
                3.5
            )
        }

        val studentPersona =
            personaText.contains("student") ||
                personaText.contains("college") ||
                personaText.contains("university") ||
                personaText.contains("school")

        if (studentPersona) {
            addWeightedTerms(
                positive,
                """
                studying school campus exams classmates
                student life entertainment music gaming
                """,
                2.5
            )
        }

        return CharacterProfileWeights(
            positive = positive,
            negative = negative,
            personaDescription = buildString {
                appendLine("Age: ${character.age}")
                appendLine("Gender: ${character.gender}")
                appendLine("Personality: ${character.personality}")
                appendLine("Background: ${character.background}")
                appendLine("Likes: ${character.likes}")
                appendLine("Dislikes: ${character.dislikes}")
                appendLine("Additional traits: ${character.additionalTraits}")
                appendLine("Bio: ${character.bio}")
            }.trim()
        )
    }

    private fun addWeightedTerms(
        destination: MutableMap<String, Double>,
        source: String,
        weight: Double
    ) {
        extractKeywords(source).forEach { word ->
            destination[word] =
                (destination[word] ?: 0.0) + weight
        }
    }

    private fun extractKeywords(text: String): Set<String> {

        val ignored = setOf(
            "the", "and", "for", "with", "from", "that",
            "this", "they", "them", "their", "have", "has",
            "her", "his", "she", "him", "are", "was", "were",
            "been", "being", "very", "really", "just", "also",
            "about", "into", "over", "under", "when", "what",
            "where", "which", "who", "how", "you", "your",
            "character", "personality", "likes", "dislikes"
        )

        return Regex("[\\p{L}\\p{N}]{3,}")
            .findAll(text.lowercase(Locale.ROOT))
            .map { it.value }
            .filterNot { it in ignored }
            .toSet()
    }

    private fun scoreText(
        text: String,
        weights: CharacterProfileWeights
    ): Double {

        var score = 0.0

        for (word in extractKeywords(text)) {
            score += weights.positive[word] ?: 0.0
            score -= weights.negative[word] ?: 0.0
        }

        return score
    }

    // =========================================================
    // RELATIONSHIPS
    // =========================================================

    private suspend fun loadRelationshipSignals(
        character: CharacterEntity
    ): Map<String, RelationshipSignal> {

        val records =
            relationshipDao.getInvolvingCharacter(character.id)

        val result =
            mutableMapOf<String, RelationshipSignal>()

        for (record in records) {

            val otherCharacterId =
                if (record.fromCharacterId == character.id) {
                    record.toCharacterId
                } else {
                    record.fromCharacterId
                }

            val otherCharacter =
                characterDao.getById(otherCharacterId)
                    ?: continue

            result[otherCharacterId] =
                RelationshipSignal(
                    characterId = otherCharacterId,
                    displayName = otherCharacter.displayName,
                    label = record.relationshipLabel,
                    customLabel = record.customLabel,
                    friendship = record.friendshipScore,
                    romance = record.romanceScore,
                    rivalry = record.rivalryScore,
                    conflict = record.conflictScore,
                    isObsessionSignal = record.romanceScore >= 98.0 ||
                        record.relationshipLabel.contains("OBSESS", ignoreCase = true) ||
                        record.customLabel.contains("OBSESS", ignoreCase = true)
                )
        }

        return result
    }

    /**
     * Reads directed character -> account/character metrics from DataStore.
     *
     * The loneliness score is intentionally simple and explainable:
     * start at 100, subtract 10 for each recent DM and 5 for each
     * recent post/comment involving either side of the pair, then clamp.
     * The scan uses existing Room v4 DAOs only; it adds no schema objects.
     */
    private suspend fun loadDirectedMetricsSignals(
        character: CharacterEntity,
        ownAccount: AccountEntity
    ): List<DirectedMetricsSignal> {
        val store = relationshipMetricsStore ?: return emptyList()

        val fromKey = "character:${character.id}"
        val now = System.currentTimeMillis()
        val windowStart = now - LONELINESS_ACTIVITY_WINDOW_MILLIS

        val accounts = accountDao.getAll().first()
            .filter {
                it.isActive &&
                    it.id != ownAccount.id &&
                    !it.accountType.equals("AI", ignoreCase = true)
            }

        val characters = characterDao.getAll().first()
            .filter { it.isActive && it.id != character.id }

        val conversations = conversationDao.getAll().first()
        val timeline = postDao.getTimeline().first()
            .asSequence()
            .filter { !it.isDeleted && it.createdAt >= windowStart }
            .take(MAX_TIMELINE_SCAN)
            .toList()

        val result = mutableListOf<DirectedMetricsSignal>()

        suspend fun addTarget(
            targetKey: String,
            targetName: String,
            targetAccountId: String?
        ) {
            var dmCount = 0

            if (!targetAccountId.isNullOrBlank()) {
                for (conversation in conversations) {
                    if (!conversation.conversationType.equals("DIRECT", true)) {
                        continue
                    }

                    val participants =
                        participantDao.getParticipants(conversation.id).first()

                    val participantIds = participants.map { it.accountId }.toSet()
                    if (
                        ownAccount.id !in participantIds ||
                        targetAccountId !in participantIds
                    ) {
                        continue
                    }

                    dmCount += messageDao.getMessages(conversation.id)
                        .first()
                        .count { message ->
                            !message.isDeleted &&
                                message.sentAt >= windowStart &&
                                (
                                    message.senderAccountId == ownAccount.id ||
                                        message.senderAccountId == targetAccountId
                                )
                        }
                }
            }

            val pairAccountIds = buildSet {
                add(ownAccount.id)
                if (!targetAccountId.isNullOrBlank()) add(targetAccountId)
            }

            val authoredPairPosts = timeline.filter {
                it.authorAccountId in pairAccountIds
            }
            val authoredPairPostIds = authoredPairPosts.map { it.id }.toSet()

            // Count posts by either side, plus comments/replies on either side's posts.
            val postInteractionCount = timeline.count { post ->
                post.authorAccountId in pairAccountIds ||
                    (!post.parentPostId.isNullOrBlank() &&
                        post.parentPostId in authoredPairPostIds)
            }

            val lonelinessScore =
                (100 - dmCount * 10 - postInteractionCount * 5)
                    .coerceIn(0, 100)

            var metrics = store.get(fromKey, targetKey)
            val triggered = store.evaluateLonelinessTrigger(
                fromId = fromKey,
                toId = targetKey,
                lonelinessScore = lonelinessScore,
                now = now
            )
            if (triggered) {
                metrics = store.get(fromKey, targetKey)
            }

            val targetIsConfigured =
                metrics.affinity != 0 ||
                    metrics.trust != 0 ||
                    metrics.respect != 0 ||
                    metrics.bondStrength != 0 ||
                    metrics.intimacy != 0 ||
                    metrics.passion != 0 ||
                    metrics.rivalry != 0 ||
                    metrics.resentment != 0 ||
                    metrics.obsession != 0 ||
                    metrics.obsessionEnabled ||
                    metrics.lonelinessTriggerEnabled

            if (
                targetIsConfigured &&
                (
                    metrics.obsessionEnabled ||
                        metrics.obsession > 0 ||
                        metrics.affinity > 100 ||
                        triggered
                )
            ) {
                result += DirectedMetricsSignal(
                    targetKey = targetKey,
                    targetName = targetName,
                    metrics = metrics,
                    lonelinessScore = lonelinessScore,
                    lonelinessTriggeredNow = triggered
                )
            }
        }

        for (target in accounts) {
            addTarget(
                targetKey = "account:${target.id}",
                targetName = target.displayName.ifBlank { target.username },
                targetAccountId = target.id
            )
        }

        for (target in characters) {
            val targetLink = linkDao.getByCharacterId(target.id)
            addTarget(
                targetKey = "character:${target.id}",
                targetName = target.displayName,
                targetAccountId = targetLink?.accountId
            )
        }

        return result
    }


    private fun relationshipScore(
        signal: RelationshipSignal?
    ): Double {

        if (signal == null) return 0.0

        return (
            signal.friendship.coerceIn(0.0, 100.0) * 0.045 +
                signal.romance.coerceIn(0.0, 100.0) * 0.025 +
                signal.rivalry.coerceIn(0.0, 100.0) * 0.008 -
                signal.conflict.coerceIn(0.0, 100.0) * 0.035
            ).coerceIn(-4.0, 7.0)
    }

    private fun describeRelationship(
        signal: RelationshipSignal?
    ): String {

        if (signal == null) {
            return "No established relationship"
        }

        return buildString {
            append(signal.label)

            if (signal.customLabel.isNotBlank()) {
                append(" / ")
                append(signal.customLabel)
            }

            append(
                " (friendship ${signal.friendship.toInt()}, " +
                    "romance ${signal.romance.toInt()}, " +
                    "rivalry ${signal.rivalry.toInt()}, " +
                    "conflict ${signal.conflict.toInt()})"
            )
        }
    }

    // =========================================================
    // PERSONALIZED POST SELECTION
    // =========================================================

    private suspend fun selectPersonalizedPosts(
        character: CharacterEntity,
        ownAccountId: String,
        profileWeights: CharacterProfileWeights,
        relationships: Map<String, RelationshipSignal>
    ): List<ScoredPost> {

        val now = System.currentTimeMillis()
        val timeline = postDao.getTimeline()
            .first()
            .asSequence()
            .filter { !it.isDeleted && it.visibility == "PUBLIC" }
            .take(MAX_TIMELINE_SCAN)
            .toList()

        // A recent MAIN/ALT reply to one of this character's own posts is
        // an actionable notification. Exclude replies already liked or
        // answered by this character so cycles do not repeat the same action.
        val replyWindowStart = now - 7L * 24L * 60L * 60L * 1000L
        val ownRecentPostIds = timeline.asSequence()
            .filter {
                it.authorAccountId == ownAccountId &&
                    it.parentPostId.isNullOrBlank() &&
                    !it.postType.equals("REPOST", ignoreCase = true) &&
                    it.createdAt >= replyWindowStart
            }
            .map { it.id }
            .toSet()
        val alreadyAnsweredReplyIds = timeline.asSequence()
            .filter { it.authorAccountId == ownAccountId }
            .mapNotNull { it.parentPostId }
            .toSet()
        val priorityHumanReplyIds = linkedSetOf<String>()

        for (reply in timeline) {
            if (
                reply.parentPostId.isNullOrBlank() || reply.parentPostId !in ownRecentPostIds ||
                reply.authorAccountId == ownAccountId ||
                reply.createdAt < replyWindowStart ||
                reply.id in alreadyAnsweredReplyIds
            ) {
                continue
            }

            val replyAuthor = accountDao.getById(reply.authorAccountId)
                ?: continue
            val isMainOrAlt = replyAuthor.accountType.equals("MAIN", true) ||
                replyAuthor.accountType.equals("ALT", true)
            if (!isMainOrAlt || !replyAuthor.isActive) continue
            if (interactionDao.getLike(reply.id, ownAccountId) != null) continue

            priorityHumanReplyIds += reply.id
        }

        val recentPosts = timeline
            .filter { it.authorAccountId != ownAccountId }
        val scored = mutableListOf<ScoredPost>()

        // IMPORTANT: These lookups are suspend functions.
        // A regular for loop allows them to be called safely.
        for (post in recentPosts) {

            val authorAccount =
                accountDao.getById(post.authorAccountId)
                    ?: continue

            if (!authorAccount.isActive) continue

            val authorCharacterId =
                post.authorCharacterId
                    ?: linkDao.getByAccountId(authorAccount.id)
                        ?.characterId

            val authorCharacter =
                if (authorCharacterId != null) {
                    characterDao.getById(authorCharacterId)
                } else {
                    null
                }

            val relationship =
                if (authorCharacterId != null) {
                    relationships[authorCharacterId]
                } else {
                    null
                }

            val contentScore =
                scoreText(post.content, profileWeights)

            val ageInHours =
                (now - post.createdAt)
                    .coerceAtLeast(0L) / 3_600_000.0

            val recencyScore =
                when {
                    ageInHours <= 1 -> 3.0
                    ageInHours <= 6 -> 2.5
                    ageInHours <= 24 -> 2.0
                    ageInHours <= 72 -> 1.0
                    else -> 0.0
                }

            val engagementScore =
                min(post.likeCount, 100) * 0.025 +
                    min(post.replyCount, 50) * 0.04

            val relationshipBonus =
                relationshipScore(relationship)

            val authorProfileScore =
                if (authorCharacter != null) {
                    scoreText(
                        listOf(
                            authorCharacter.displayName,
                            authorCharacter.bio,
                            authorCharacter.personality,
                            authorCharacter.likes,
                            authorCharacter.additionalTraits
                        ).joinToString(" "),
                        profileWeights
                    ) * 0.25
                } else {
                    0.0
                }

            val totalScore =
                contentScore +
                    recencyScore +
                    engagementScore +
                    relationshipBonus +
                    authorProfileScore

            scored.add(
                ScoredPost(
                    post = post,
                    score = totalScore,
                    authorName =
                        authorCharacter?.displayName
                            ?: authorAccount.displayName,
                    relationshipDescription =
                        describeRelationship(relationship),
                    isPriorityHumanReply = post.id in priorityHumanReplyIds
                )
            )
        }

        return scored
            .sortedWith(
                compareByDescending<ScoredPost> { it.isPriorityHumanReply }
                    .thenByDescending { it.score }
                    .thenByDescending { it.post.createdAt }
            )
            .take(MAX_CANDIDATE_POSTS)
    }

    // =========================================================
    // PERSONALIZED ACCOUNT SELECTION
    // =========================================================

    private suspend fun selectPersonalizedAccounts(
        ownAccountId: String,
        profileWeights: CharacterProfileWeights,
        relationships: Map<String, RelationshipSignal>
    ): List<ScoredAccount> {

        val activeAccounts =
            accountDao.getActiveAccounts().first()

        val scored = mutableListOf<ScoredAccount>()

        // IMPORTANT: Character/account lookups are suspend functions.
        // Do not put them inside mapNotNull or another regular lambda.
        for (account in activeAccounts) {

            if (account.id == ownAccountId) continue
            if (account.accountType != "AI" || !account.isActive) continue

            val linkedCharacterId =
                linkDao.getByAccountId(account.id)
                    ?.characterId

            val linkedCharacter =
                if (linkedCharacterId != null) {
                    characterDao.getById(linkedCharacterId)
                } else {
                    null
                }

            if (
                linkedCharacter != null &&
                (!linkedCharacter.isActive || linkedCharacter.isPaused)
            ) {
                continue
            }

            val relationship =
                if (linkedCharacterId != null) {
                    relationships[linkedCharacterId]
                } else {
                    null
                }

            val accountText =
                buildString {
                    append(account.displayName)
                    append(' ')
                    append(account.username)
                    append(' ')
                    append(account.bio)

                    linkedCharacter?.let {
                        append(' ')
                        append(it.displayName)
                        append(' ')
                        append(it.bio)
                        append(' ')
                        append(it.personality)
                        append(' ')
                        append(it.background)
                        append(' ')
                        append(it.likes)
                        append(' ')
                        append(it.additionalTraits)
                    }
                }

            val interestScore =
                scoreText(accountText, profileWeights)

            val relationshipBonus =
                relationshipScore(relationship)

            scored.add(
                ScoredAccount(
                    account = account,
                    character = linkedCharacter,
                    score = interestScore + relationshipBonus,
                    relationshipDescription =
                        describeRelationship(relationship)
                )
            )
        }

        return scored
            .sortedWith(
                compareByDescending<ScoredAccount> { it.score }
                    .thenBy {
                        it.account.displayName.lowercase(Locale.ROOT)
                    }
            )
            .take(MAX_CANDIDATE_ACCOUNTS)
    }

    // =========================================================
    // PERSONALIZED CONTEXT
    // =========================================================

    private fun buildInteractionContext(
        character: CharacterEntity,
        profileWeights: CharacterProfileWeights,
        relationships: Map<String, RelationshipSignal>,
        directedMetricsSignals: List<DirectedMetricsSignal>,
        candidatePosts: List<ScoredPost>,
        candidateAccounts: List<ScoredAccount>
    ): String {

        return buildString {

            appendLine("AUTONOMOUS SOCIAL FEED — PERSONALIZED VIEW")
            appendLine()
            appendLine(
                "This feed was ranked specifically for ${character.displayName}."
            )
            appendLine("Do not treat it as a generic shared timeline.")
            appendLine()

            appendLine("CHARACTER PROFILE:")
            appendLine(profileWeights.personaDescription)
            appendLine()

            appendLine("RELEVANT RELATIONSHIPS:")
            appendLine("Relationship directions are independent; these signals describe this character's feelings toward each named character.")
            appendLine("Treat very high romance or an explicitly OBSESSED relationship label as an obsession signal, not as permission to override consent or safety.")

            if (relationships.isEmpty()) {
                appendLine("No established relationships yet.")
            } else {
                relationships.values
                    .sortedByDescending { relationshipScore(it) }
                    .take(MAX_CANDIDATE_ACCOUNTS)
                    .forEach {
                        appendLine(
                            "- ${it.displayName}: " +
                                describeRelationship(it)
                        )
                    }
            }

            relationships.values
                .filter { it.isObsessionSignal }
                .forEach {
                    appendLine("OBSESSION SIGNAL: ${it.displayName} is a possible obsession target for this character. Consider fast replies, follow-up DMs, or indirect posts only when natural.")
                }

            appendLine()
            appendLine("DIRECTED ACCOUNT / CHARACTER METRICS:")
            appendLine("The keys below use the exact Relationship Engine IDs. These describe this character's feelings toward that target only.")
            if (directedMetricsSignals.isEmpty()) {
                appendLine("No active DataStore obsession settings are configured for this character.")
            } else {
                directedMetricsSignals.forEach { signal ->
                    val metrics = signal.metrics
                    appendLine(
                        "- TARGET_KEY=${signal.targetKey}; TARGET=${signal.targetName}; " +
                            "AFFINITY=${metrics.affinity}; TRUST=${metrics.trust}; " +
                            "RESPECT=${metrics.respect}; BOND=${metrics.bondStrength}; " +
                            "INTIMACY=${metrics.intimacy}; PASSION=${metrics.passion}; " +
                            "RIVALRY=${metrics.rivalry}; RESENTMENT=${metrics.resentment}; " +
                            "OBSESSION=${metrics.obsession}; ENABLED=${metrics.obsessionEnabled}; " +
                            "LONELINESS_SCORE=${signal.lonelinessScore}"
                    )
                    if (signal.lonelinessTriggeredNow) {
                        appendLine("A rare loneliness trigger just enabled Obsession for ${signal.targetName}.")
                    }
                    if (metrics.obsessionEnabled || metrics.obsession > 0 || metrics.affinity > 100) {
                        appendLine(
                            "OBSESSION TARGET: ${signal.targetName} (${signal.targetKey}). " +
                                "When natural, prioritize this target for quick replies, follow-up messages, " +
                                "or indirect posts. Do not force unrelated actions."
                        )
                    }
                }
            }

            appendLine()
            appendLine("PERSONALIZED POST CANDIDATES:")

            if (candidatePosts.isEmpty()) {
                appendLine("No suitable public posts are available.")
            } else {
                candidatePosts.forEachIndexed { index, item ->
                    appendLine("${index + 1}. ID=${item.post.id}")
                    appendLine("Author: ${item.authorName}")
                    appendLine(
                        "Relationship: ${item.relationshipDescription}"
                    )
                    appendLine(
                        "Relevance score: " +
                            "%.2f".format(Locale.US, item.score)
                    )
                    appendLine("Content: ${item.post.content.take(500)}")
                    appendLine()
                }
            }

            appendLine("PERSONALIZED ACCOUNT CANDIDATES:")

            if (candidateAccounts.isEmpty()) {
                appendLine("No other active AI accounts are available.")
            } else {
                candidateAccounts.forEachIndexed { index, item ->
                    appendLine(
                        "${index + 1}. ACCOUNT_ID=${item.account.id}"
                    )
                    appendLine(
                        "Name: ${item.character?.displayName ?: item.account.displayName}"
                    )
                    appendLine(
                        "Bio: ${item.character?.bio ?: item.account.bio}"
                    )
                    appendLine(
                        "Personality: ${item.character?.personality ?: "Not specified"}"
                    )
                    appendLine(
                        "Interests: ${item.character?.likes ?: "Not specified"}"
                    )
                    appendLine(
                        "Relationship: ${item.relationshipDescription}"
                    )
                    appendLine(
                        "Relevance score: " +
                            "%.2f".format(Locale.US, item.score)
                    )
                    appendLine()
                }
            }
        }
    }

    private fun parseAction(
        generatedText: String
    ): GeneratedAction {

        val start = generatedText.indexOf('{')
        val end = generatedText.lastIndexOf('}')

        if (start < 0 || end <= start) {
            return GeneratedAction(action = "NONE")
        }

        val jsonText =
            generatedText.substring(start, end + 1)

        val json = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return GeneratedAction(action = "NONE")
        }

        val action =
            json.optString("action", "NONE")
                .uppercase(Locale.ROOT)

        return when (action) {

            "POST" -> GeneratedAction(
                action = action,
                content = json.optString("content", "")
                    .take(MAX_POST_LENGTH)
            )

            "LIKE" -> GeneratedAction(
                action = action,
                postId = json.optString("postId", "")
            )

            "COMMENT" -> GeneratedAction(
                action = action,
                postId = json.optString("postId", ""),
                content = json.optString("content", "")
                    .take(MAX_COMMENT_LENGTH)
            )

            "DM" -> GeneratedAction(
                action = action,
                accountId = json.optString("accountId", ""),
                content = json.optString("content", "")
                    .take(MAX_MESSAGE_LENGTH)
            )

            "REPOST", "BOOKMARK" -> GeneratedAction(
                action = action,
                postId = json.optString("postId", "")
            )

            else -> GeneratedAction(action = "NONE")
        }
    }

    // =========================================================
    // ACTION EXECUTION
    // =========================================================

    private suspend fun executeAction(
        character: CharacterEntity,
        account: AccountEntity,
        action: GeneratedAction,
        candidatePosts: List<ScoredPost>,
        candidateAccounts: List<ScoredAccount>
    ): AutonomousActionResult {

        return when (action.action) {

            "POST" -> executePost(
                character = character,
                account = account,
                content = action.content
            )

            "LIKE" -> executeLike(
                character = character,
                account = account,
                postId = action.postId,
                candidates = candidatePosts
            )

            "COMMENT" -> executeComment(
                character = character,
                account = account,
                postId = action.postId,
                content = action.content,
                candidates = candidatePosts
            )

            "DM" -> executeDirectMessage(
                character = character,
                account = account,
                targetAccountId = action.accountId,
                content = action.content,
                candidates = candidateAccounts
            )

            "BOOKMARK" -> executeBookmark(character, account, action.postId, candidatePosts)

            "REPOST" -> executeRepost(character, account, action.postId, candidatePosts)

            else -> AutonomousActionResult(
                actionType = "NONE",
                performed = false,
                detail = "The character chose not to perform an action."
            )
        }
    }

    private suspend fun executeBookmark(
        character: CharacterEntity,
        account: AccountEntity,
        postId: String,
        candidates: List<ScoredPost>
    ): AutonomousActionResult {
        val selected = candidates.firstOrNull { it.post.id == postId }
            ?: return invalidCandidate("BOOKMARK")
        val post = postDao.getById(selected.post.id)
            ?: return invalidCandidate("BOOKMARK")
        if (post.isDeleted || !post.visibility.equals("PUBLIC", true)) {
            return invalidCandidate("BOOKMARK")
        }
        val store = bookmarkStore
            ?: throw IllegalStateException("The local bookmark store is unavailable.")
        val alreadySaved = store.observeFavoritePostIds(account.id).first()
        if (post.id in alreadySaved) {
            return AutonomousActionResult("BOOKMARK", false, "This post is already in Favorites.")
        }
        store.setFavorite(account.id, post.id, true)
        recordAutonomyPostView(post.id)
        simulationRepository.recordActivity(
            characterId = character.id,
            activityType = "BOOKMARKED_POST",
            description = "Saved a public post by ${selected.authorName} to Favorites.",
            relatedEntityType = "POST",
            relatedEntityId = post.id
        )
        return AutonomousActionResult("BOOKMARK", true, "Saved a post to Favorites.")
    }

    private suspend fun executeRepost(
        character: CharacterEntity,
        account: AccountEntity,
        postId: String,
        candidates: List<ScoredPost>
    ): AutonomousActionResult {
        val selected = candidates.firstOrNull { it.post.id == postId }
            ?: return invalidCandidate("REPOST")
        val original = postDao.getById(selected.post.id)
            ?: return invalidCandidate("REPOST")
        if (
            original.isDeleted ||
            !original.visibility.equals("PUBLIC", true) ||
            original.postType.equals("REPOST", true) ||
            original.authorAccountId == account.id
        ) return invalidCandidate("REPOST")
        if (interactionDao.getRepost(original.id, account.id) != null) {
            return AutonomousActionResult("REPOST", false, "This character already reposted that post.")
        }
        val repost = PostEntity(
            authorAccountId = account.id,
            authorCharacterId = character.id,
            content = "",
            postType = "REPOST",
            quotedPostId = original.id,
            visibility = original.visibility
        )
        val created = database.withTransaction {
            interactionDao.insertRepostAndUpdateCount(
                repost = repost,
                originalPostId = original.id
            )
        }
        if (!created) {
            return AutonomousActionResult("REPOST", false, "The repost could not be saved.")
        }
        recordAutonomyPostView(original.id)
        simulationRepository.recordActivity(
            characterId = character.id,
            activityType = "REPOSTED",
            description = "Reposted a public post by ${selected.authorName}.",
            relatedEntityType = "POST",
            relatedEntityId = original.id
        )
        return AutonomousActionResult("REPOST", true, "Reposted a public post.")
    }

    private suspend fun executePost(
        character: CharacterEntity,
        account: AccountEntity,
        content: String
    ): AutonomousActionResult {

        val cleaned =
            content.trim().take(MAX_POST_LENGTH)

        require(cleaned.isNotBlank()) {
            "The generated post was empty."
        }

        // Occasionally add a Local Dream photo that illustrates the post.
        // Skip image work whenever Roleplay, a DM, Major Character work, or
        // another native generation is pending.
        val imageBridge = localDreamBridge
        val imageRepository = roleplayImageRepository
        val mayGeneratePhoto =
            Random.nextInt(100) < 15 &&
                imageBridge != null &&
                imageRepository != null &&
                !LlamaModelSwapper.isRoleplaySessionActive() &&
                !LlamaModelSwapper.hasPendingHighPriorityRequests() &&
                !LlamaModelSwapper.isNativeGenerationBusy()

        if (mayGeneratePhoto) {
            try {
                if (
                    !LlamaModelSwapper.isRoleplaySessionActive() &&
                    !LlamaModelSwapper.hasPendingHighPriorityRequests() &&
                    !LlamaModelSwapper.isNativeGenerationBusy() &&
                    imageBridge!!.checkHealth()
                ) {
                    val photoPrompt =
                        "Photorealistic candid smartphone photograph illustrating this social media post by " +
                            character.displayName + ": " + cleaned.take(500) +
                            ". Character visual and lifestyle context: " +
                            listOf(character.personality, character.background, character.likes)
                                .filter { it.isNotBlank() }.joinToString(". ").take(500) +
                            ". Real-world photography, believable details, natural light, " +
                            "authentic composition, no text, no logo, no watermark."
                    val bitmap = imageBridge.generateImage(
                        prompt = photoPrompt,
                        negativePrompt = "illustration, anime, cartoon, painting, 3d render, text, logo, watermark, blurry",
                        steps = 26,
                        cfg = 7.0f,
                        size = 512
                    ).getOrNull()

                    if (bitmap != null) {
                        try {
                            val saved = imageRepository!!.approveImage(
                                characterId = character.id,
                                bitmap = bitmap,
                                caption = cleaned,
                                postToCharacterProfile = true
                            )
                            val photoPostId = saved.postId
                            if (!photoPostId.isNullOrBlank()) {
                                simulationRepository.recordActivity(
                                    characterId = character.id,
                                    activityType = "CREATED_POST",
                                    description = "Created a photo post: ${cleaned.take(180)}",
                                    relatedEntityType = "POST",
                                    relatedEntityId = photoPostId
                                )
                                return AutonomousActionResult(
                                    actionType = "PHOTO_POST",
                                    performed = true,
                                    detail = "Created a personalized post with a realistic Local Dream photo."
                                )
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            } catch (_: Exception) {
                // A failed photo attempt falls back to the normal text post.
            }
        }

        val post =
            PostEntity(
                authorAccountId = account.id,
                authorCharacterId = character.id,
                content = cleaned,
                postType = "TEXT",
                visibility = "PUBLIC"
            )

        postDao.insert(post)

        simulationRepository.recordActivity(
            characterId = character.id,
            activityType = "CREATED_POST",
            description = "Created a public post: ${cleaned.take(180)}",
            relatedEntityType = "POST",
            relatedEntityId = post.id
        )

        return AutonomousActionResult(
            actionType = "POST",
            performed = true,
            detail = "Created a personalized public post."
        )
    }

    private suspend fun executeLike(
        character: CharacterEntity,
        account: AccountEntity,
        postId: String,
        candidates: List<ScoredPost>
    ): AutonomousActionResult {

        val selected =
            candidates.firstOrNull { it.post.id == postId }
                ?: return invalidCandidate("LIKE")

        val post =
            postDao.getById(selected.post.id)
                ?: return invalidCandidate("LIKE")

        if (post.isDeleted || post.visibility != "PUBLIC") {
            return invalidCandidate("LIKE")
        }

        if (interactionDao.getLike(post.id, account.id) != null) {
            return AutonomousActionResult(
                actionType = "LIKE",
                performed = false,
                detail = "This character already liked that post."
            )
        }

        database.withTransaction {
            interactionDao.insertLike(
                PostLikeEntity(
                    postId = post.id,
                    accountId = account.id
                )
            )

            interactionDao.incrementLikeCount(post.id)
        }
        recordAutonomyPostView(post.id)

        val targetCharacterId =
            post.authorCharacterId
                ?: linkDao.getByAccountId(post.authorAccountId)
                    ?.characterId

        if (
            targetCharacterId != null &&
            targetCharacterId != character.id
        ) {
            simulationRepository.recordInteraction(
                actorCharacterId = character.id,
                targetCharacterId = targetCharacterId,
                activityType = "LIKED_POST",
                description =
                    "${character.displayName} liked a post by ${selected.authorName}.",
                friendshipDelta = 0.2,
                relatedEntityType = "POST",
                relatedEntityId = post.id
            )
        } else {
            simulationRepository.recordActivity(
                characterId = character.id,
                activityType = "LIKED_POST",
                description = "Liked a public post by ${selected.authorName}.",
                relatedEntityType = "POST",
                relatedEntityId = post.id
            )
        }

        return AutonomousActionResult(
            actionType = "LIKE",
            performed = true,
            detail = "Liked a post selected for this character."
        )
    }

    private suspend fun executeComment(
        character: CharacterEntity,
        account: AccountEntity,
        postId: String,
        content: String,
        candidates: List<ScoredPost>
    ): AutonomousActionResult {

        val selected =
            candidates.firstOrNull { it.post.id == postId }
                ?: return invalidCandidate("COMMENT")

        val parentPost =
            postDao.getById(selected.post.id)
                ?: return invalidCandidate("COMMENT")

        if (parentPost.isDeleted || parentPost.visibility != "PUBLIC") {
            return invalidCandidate("COMMENT")
        }

        val cleaned =
            content.trim().take(MAX_COMMENT_LENGTH)

        require(cleaned.isNotBlank()) {
            "The generated comment was empty."
        }

        val commentType =
            if (parentPost.parentPostId == null) {
                "COMMENT"
            } else {
                "REPLY"
            }

        val comment =
            PostEntity(
                authorAccountId = account.id,
                authorCharacterId = character.id,
                content = cleaned,
                postType = commentType,
                parentPostId = parentPost.id,
                visibility = parentPost.visibility
            )

        interactionDao.insertCommentAndUpdateCount(comment)
        recordAutonomyPostView(parentPost.id)

        val parentAuthorAccount =
            accountDao.getById(parentPost.authorAccountId)

        val shouldNotifyUser =
            parentAuthorAccount?.isActive == true &&
                parentAuthorAccount.accountType.trim().uppercase(Locale.ROOT) in
                    setOf("MAIN", "ALT")

        val targetCharacterId =
            parentPost.authorCharacterId
                ?: linkDao.getByAccountId(parentPost.authorAccountId)
                    ?.characterId

        if (
            targetCharacterId != null &&
            targetCharacterId != character.id
        ) {
            simulationRepository.recordInteraction(
                actorCharacterId = character.id,
                targetCharacterId = targetCharacterId,
                activityType = "COMMENTED",
                description =
                    "${character.displayName} commented: ${cleaned.take(180)}",
                friendshipDelta = 0.5,
                relatedEntityType = "POST",
                relatedEntityId = parentPost.id
            )
        } else {
            simulationRepository.recordActivity(
                characterId = character.id,
                activityType = "COMMENTED",
                description = "Commented: ${cleaned.take(180)}",
                relatedEntityType = "POST",
                relatedEntityId = parentPost.id
            )
        }

        return AutonomousActionResult(
            actionType = "COMMENT",
            performed = true,
            detail = "Published a character-specific comment.",
            shouldNotifyUser = shouldNotifyUser
        )
    }

    private suspend fun executeDirectMessage(
        character: CharacterEntity,
        account: AccountEntity,
        targetAccountId: String,
        content: String,
        candidates: List<ScoredAccount>
    ): AutonomousActionResult {

        val selected =
            candidates.firstOrNull {
                it.account.id == targetAccountId
            } ?: return invalidCandidate("DM")

        val recipient =
            accountDao.getById(selected.account.id)
                ?: return invalidCandidate("DM")

        if (
            recipient.id == account.id ||
            !recipient.isActive ||
            recipient.accountType != "AI"
        ) {
            return invalidCandidate("DM")
        }

        val cleaned =
            content.trim().take(MAX_MESSAGE_LENGTH)

        require(cleaned.isNotBlank()) {
            "The generated direct message was empty."
        }

        val conversation =
            findOrCreateDirectConversation(
                senderAccountId = account.id,
                recipientAccountId = recipient.id
            )

        database.withTransaction {

            messageDao.insert(
                DirectMessageEntity(
                    conversationId = conversation.id,
                    senderAccountId = account.id,
                    content = cleaned,
                    messageType = "TEXT"
                )
            )

            conversationDao.update(
                conversation.copy(
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        val targetCharacterId =
            linkDao.getByAccountId(recipient.id)
                ?.characterId

        if (
            targetCharacterId != null &&
            targetCharacterId != character.id
        ) {
            simulationRepository.recordInteraction(
                actorCharacterId = character.id,
                targetCharacterId = targetCharacterId,
                activityType = "SENT_DM",
                description =
                    "${character.displayName} sent a message to " +
                        "${selected.character?.displayName ?: recipient.displayName}.",
                friendshipDelta = 0.5,
                relatedEntityType = "CONVERSATION",
                relatedEntityId = conversation.id
            )
        } else {
            simulationRepository.recordActivity(
                characterId = character.id,
                activityType = "SENT_DM",
                description =
                    "Sent a direct message to ${recipient.displayName}.",
                relatedEntityType = "CONVERSATION",
                relatedEntityId = conversation.id
            )
        }

        return AutonomousActionResult(
            actionType = "DM",
            performed = true,
            detail = "Sent a personalized direct message."
        )
    }

    private suspend fun findOrCreateDirectConversation(
        senderAccountId: String,
        recipientAccountId: String
    ): ConversationEntity {

        val conversations =
            conversationDao.getAll()
                .first()
                .filter { it.conversationType == "DIRECT" }

        var existing: ConversationEntity? = null

        for (conversation in conversations) {

            val participants =
                participantDao.getParticipants(conversation.id)
                    .first()

            val participantIds =
                participants.map { it.accountId }.toSet()

            if (
                participantIds ==
                setOf(senderAccountId, recipientAccountId)
            ) {
                existing = conversation
                break
            }
        }

        if (existing != null) {
            return existing
        }

        val conversation =
            ConversationEntity(
                title = "",
                conversationType = "DIRECT",
                createdByAccountId = senderAccountId
            )

        database.withTransaction {

            conversationDao.insert(conversation)

            participantDao.insertAll(
                listOf(
                    ConversationParticipantEntity(
                        conversationId = conversation.id,
                        accountId = senderAccountId
                    ),
                    ConversationParticipantEntity(
                        conversationId = conversation.id,
                        accountId = recipientAccountId
                    )
                )
            )
        }

        return conversation
    }

    private fun invalidCandidate(
        action: String
    ) = AutonomousActionResult(
        actionType = action,
        performed = false,
        detail =
            "The selected item was unavailable or was not an approved candidate."
    )
} 
