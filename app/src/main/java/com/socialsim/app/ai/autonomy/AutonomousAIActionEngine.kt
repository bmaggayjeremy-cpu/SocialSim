package com.socialsim.app.ai.autonomy

import androidx.room.withTransaction
import com.socialsim.app.ai.memory.CharacterMemoryManager
import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.ConversationEntity
import com.socialsim.app.data.entity.ConversationParticipantEntity
import com.socialsim.app.data.entity.DirectMessageEntity
import com.socialsim.app.data.entity.PostEntity
import com.socialsim.app.data.entity.PostLikeEntity
import com.socialsim.app.data.repository.MemoryRepository
import com.socialsim.app.data.repository.RelationshipRepository
import com.socialsim.app.data.repository.SocialSimulationRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.math.min

/**
 * Generates and executes one autonomous social action for one character.
 *
 * Each character gets an individually ranked timeline and account list.
 * Their own generated writing is also guided by their character profile,
 * interests, dislikes, personality, age/persona and relationships.
 *
 * This class does not schedule itself. WorkManager integration belongs
 * to the next Phase 6 batch.
 */
class AutonomousAIActionEngine(
    private val database: AppDatabase,
    private val modelSwapper: LlamaModelSwapper
) {

    companion object {
        const val MAX_CANDIDATE_POSTS = 8
        const val MAX_CANDIDATE_ACCOUNTS = 8

        const val MAX_POST_LENGTH = 2000
        const val MAX_COMMENT_LENGTH = 1000
        const val MAX_MESSAGE_LENGTH = 1500

        private const val MAX_TIMELINE_SCAN = 100
        private const val MAX_PROFILE_MEMORIES = 8
        private const val MAX_GENERATION_TOKENS = 320
        private const val MODEL_CONTEXT_SIZE = 2048
    }

    data class AutonomousActionResult(
        val actionType: String,
        val performed: Boolean,
        val detail: String
    )

    private data class RelationshipSignal(
        val characterId: String,
        val displayName: String,
        val label: String,
        val customLabel: String,
        val friendship: Double,
        val romance: Double,
        val rivalry: Double,
        val conflict: Double
    )

    private data class ScoredPost(
        val post: PostEntity,
        val score: Double,
        val authorName: String,
        val relationshipDescription: String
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

    private val characterDao = database.characterDao()
    private val accountDao = database.accountDao()
    private val linkDao = database.characterAccountLinkDao()
    private val relationshipDao = database.relationshipDao()
    private val postDao = database.postDao()
    private val interactionDao = database.postInteractionDao()
    private val conversationDao = database.conversationDao()
    private val participantDao = database.conversationParticipantDao()
    private val messageDao = database.directMessageDao()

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

    /**
     * Generates and attempts to execute one action.
     *
     * The correct social model is selected dynamically:
     * - Major character -> MAJOR_SOCIAL
     * - NPC -> NPC_SOCIAL
     *
     * An NPC promoted to a major character automatically uses
     * the major-character model on its next action.
     */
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

        val candidatePosts =
            selectPersonalizedPosts(
                character = character,
                ownAccountId = account.id,
                profileWeights = profileWeights,
                relationships = relationshipSignals
            )

        val candidateAccounts =
            selectPersonalizedAccounts(
                character = character,
                ownAccountId = account.id,
                profileWeights = profileWeights,
                relationships = relationshipSignals
            )

        val interactionContext =
            buildInteractionContext(
                character = character,
                profileWeights = profileWeights,
                relationships = relationshipSignals,
                candidatePosts = candidatePosts,
                candidateAccounts = candidateAccounts
            )

        val basePrompt =
            promptBuilder.buildPrompt(
                characterId = character.id,
                modelRole = modelRole,
                currentUserMessage =
                    "Choose and perform one natural autonomous social-network action.",
                recentMessages = emptyList(),
                interactionContext = interactionContext,
                maximumRecentMessages = 0,
                maximumMemoriesPerLayer = MAX_PROFILE_MEMORIES
            )

        val finalPrompt =
            buildPersonalizedGenerationPrompt(
                character = character,
                profileWeights = profileWeights,
                basePrompt = basePrompt,
                candidatePosts = candidatePosts,
                candidateAccounts = candidateAccounts
            )

        val generated =
            modelSwapper.generate(
                role = modelRole,
                prompt = finalPrompt,
                maxTokens = MAX_GENERATION_TOKENS,
                contextSize = MODEL_CONTEXT_SIZE
            ).getOrThrow()

        val action =
            parseAction(generated)

        return executeAction(
            character = character,
            account = account,
            action = action,
            candidatePosts = candidatePosts,
            candidateAccounts = candidateAccounts
        )
    }

    // =========================================================
    // CHARACTER PERSONALIZATION
    // =========================================================

    private fun buildCharacterProfileWeights(
        character: CharacterEntity
    ): CharacterProfileWeights {

        val positive = mutableMapOf<String, Double>()
        val negative = mutableMapOf<String, Double>()

        addWeightedTerms(
            positive,
            character.likes,
            6.0
        )

        addWeightedTerms(
            positive,
            character.additionalTraits,
            3.5
        )

        addWeightedTerms(
            positive,
            character.personality,
            2.5
        )

        addWeightedTerms(
            positive,
            character.background,
            2.0
        )

        addWeightedTerms(
            positive,
            character.bio,
            1.5
        )

        addWeightedTerms(
            negative,
            character.dislikes,
            8.0
        )

        val personaText =
            listOf(
                character.displayName,
                character.bio,
                character.personality,
                character.background,
                character.additionalTraits,
                character.likes,
                character.dislikes
            ).joinToString(" ")
                .lowercase(Locale.ROOT)

        /*
         * Age-based interests are relevance hints, not restrictions.
         * Explicit character interests always have stronger weights.
         */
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

    private fun extractKeywords(
        text: String
    ): Set<String> {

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

        val words =
            extractKeywords(text)

        var score = 0.0

        for (word in words) {
            score += weights.positive[word] ?: 0.0
            score -= weights.negative[word] ?: 0.0
        }

        return score
    }

    // =========================================================
    // RELATIONSHIP PERSONALIZATION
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
                    conflict = record.conflictScore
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

        val recentPosts =
            postDao.getTimeline()
                .first()
                .asSequence()
                .filter { !it.isDeleted }
                .filter { it.visibility == "PUBLIC" }
                .filter { it.authorAccountId != ownAccountId }
                .take(MAX_TIMELINE_SCAN)
                .toList()

        val now =
            System.currentTimeMillis()

        val scored =
            recentPosts.mapNotNull { post ->

                val authorAccount =
                    accountDao.getById(post.authorAccountId)
                        ?: return@mapNotNull null

                if (!authorAccount.isActive) {
                    return@mapNotNull null
                }

                val authorCharacterId =
                    post.authorCharacterId
                        ?: linkDao.getByAccountId(authorAccount.id)
                            ?.characterId

                val authorCharacter =
                    authorCharacterId?.let {
                        characterDao.getById(it)
                    }

                val relationship =
                    authorCharacterId?.let {
                        relationships[it]
                    }

                val contentScore =
                    scoreText(
                        text = post.content,
                        weights = profileWeights
                    )

                val ageInHours =
                    ((now - post.createdAt).coerceAtLeast(0L) /
                        3_600_000.0)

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
                            text = listOf(
                                authorCharacter.displayName,
                                authorCharacter.bio,
                                authorCharacter.personality,
                                authorCharacter.likes,
                                authorCharacter.additionalTraits
                            ).joinToString(" "),
                            weights = profileWeights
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

                ScoredPost(
                    post = post,
                    score = totalScore,
                    authorName =
                        authorCharacter?.displayName
                            ?: authorAccount.displayName,
                    relationshipDescription =
                        describeRelationship(relationship)
                )
            }

        return scored
            .sortedWith(
                compareByDescending<ScoredPost> { it.score }
                    .thenByDescending { it.post.createdAt }
            )
            .take(MAX_CANDIDATE_POSTS)
    }

    // =========================================================
    // PERSONALIZED ACCOUNT SELECTION
    // =========================================================

    private suspend fun selectPersonalizedAccounts(
        character: CharacterEntity,
        ownAccountId: String,
        profileWeights: CharacterProfileWeights,
        relationships: Map<String, RelationshipSignal>
    ): List<ScoredAccount> {

        val activeAccounts =
            accountDao.getActiveAccounts().first()

        val scored =
            activeAccounts
                .asSequence()
                .filter { it.id != ownAccountId }
                .filter { it.accountType == "AI" && it.isActive }
                .mapNotNull { account ->

                    val linkedCharacterId =
                        linkDao.getByAccountId(account.id)
                            ?.characterId

                    val linkedCharacter =
                        linkedCharacterId?.let {
                            characterDao.getById(it)
                        }

                    if (
                        linkedCharacter != null &&
                        (!linkedCharacter.isActive ||
                            linkedCharacter.isPaused)
                    ) {
                        return@mapNotNull null
                    }

                    val relationship =
                        linkedCharacterId?.let {
                            relationships[it]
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
                        scoreText(
                            text = accountText,
                            weights = profileWeights
                        )

                    val relationshipBonus =
                        relationshipScore(relationship)

                    ScoredAccount(
                        account = account,
                        character = linkedCharacter,
                        score = interestScore + relationshipBonus,
                        relationshipDescription =
                            describeRelationship(relationship)
                    )
                }
                .sortedWith(
                    compareByDescending<ScoredAccount> { it.score }
                        .thenBy {
                            it.account.displayName.lowercase(Locale.ROOT)
                        }
                )
                .take(MAX_CANDIDATE_ACCOUNTS)
                .toList()

        return scored
    }

    // =========================================================
    // PERSONALIZED PROMPT
    // =========================================================

    private fun buildInteractionContext(
        character: CharacterEntity,
        profileWeights: CharacterProfileWeights,
        relationships: Map<String, RelationshipSignal>,
        candidatePosts: List<ScoredPost>,
        candidateAccounts: List<ScoredAccount>
    ): String {

        return buildString {

            appendLine("AUTONOMOUS SOCIAL FEED — PERSONALIZED VIEW")
            appendLine()
            appendLine("This feed was ranked specifically for ${character.displayName}.")
            appendLine("Do not treat it as a generic shared timeline.")
            appendLine()

            appendLine("CHARACTER PROFILE:")
            appendLine(profileWeights.personaDescription)
            appendLine()

            appendLine("RELEVANT RELATIONSHIPS:")

            if (relationships.isEmpty()) {
                appendLine("No established relationships yet.")
            } else {
                relationships.values
                    .sortedByDescending {
                        relationshipScore(it)
                    }
                    .take(MAX_CANDIDATE_ACCOUNTS)
                    .forEach {
                        appendLine(
                            "- ${it.displayName}: " +
                                describeRelationship(it)
                        )
                    }
            }

            appendLine()
            appendLine("PERSONALIZED POST CANDIDATES:")

            if (candidatePosts.isEmpty()) {
                appendLine("No suitable public posts are available.")
            } else {
                candidatePosts.forEachIndexed { index, item ->
                    appendLine(
                        "${index + 1}. ID=${item.post.id}"
                    )
                    appendLine("Author: ${item.authorName}")
                    appendLine(
                        "Relationship: ${item.relationshipDescription}"
                    )
                    appendLine(
                        "Relevance score: ${"%.2f".format(Locale.US, item.score)}"
                    )
                    appendLine(
                        "Content: ${item.post.content.take(500)}"
                    )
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
                        "Relevance score: ${"%.2f".format(Locale.US, item.score)}"
                    )
                    appendLine()
                }
            }
        }
    }

    private fun buildPersonalizedGenerationPrompt(
        character: CharacterEntity,
        profileWeights: CharacterProfileWeights,
        basePrompt: String,
        candidatePosts: List<ScoredPost>,
        candidateAccounts: List<ScoredAccount>
    ): String {

        return buildString {

            appendLine("You are controlling one specific fictional social-media character.")
            appendLine("You must behave as this character, not as a generic assistant.")
            appendLine()

            appendLine("IDENTITY AND PERSONALITY:")
            appendLine(profileWeights.personaDescription)
            appendLine()

            appendLine("IMPORTANT WRITING RULES:")
            appendLine(
                "- Keep the character's established personality and individual voice."
            )
            appendLine(
                "- Use their age and life experience naturally and respectfully."
            )
            appendLine(
                "- Use their stated likes, hobbies, background and interests."
            )
            appendLine(
                "- Avoid topics that conflict with their stated dislikes."
            )
            appendLine(
                "- Do not invent interests or life experiences that contradict the profile."
            )
            appendLine(
                "- Do not make every character sound trendy, young, formal or cheerful."
            )
            appendLine(
                "- Do not force age stereotypes. Use the actual character profile."
            )
            appendLine(
                "- Make posts specific, believable and varied."
            )
            appendLine(
                "- Comments must respond to the selected post's actual content."
            )
            appendLine(
                "- DMs must consider the recipient's personality and relationship with this character."
            )
            appendLine(
                "- Use relationship context naturally. Do not assume romance or intimacy."
            )
            appendLine(
                "- Do not mention internal relevance scores or ranking algorithms."
            )
            appendLine()

            appendLine("ACTION SELECTION:")
            appendLine(
                "Choose one action that this character would naturally perform."
            )
            appendLine("Allowed actions: POST, LIKE, COMMENT, DM, NONE.")
            appendLine(
                "Prefer a relevant action over an action performed only to stay active."
            )
            appendLine(
                "If nothing feels natural, choose NONE."
            )
            appendLine()

            appendLine("CONTENT LENGTH LIMITS:")
            appendLine("POST: at most $MAX_POST_LENGTH characters.")
            appendLine("COMMENT: at most $MAX_COMMENT_LENGTH characters.")
            appendLine("DM: at most $MAX_MESSAGE_LENGTH characters.")
            appendLine()

            appendLine("OUTPUT FORMAT:")
            appendLine("Return exactly one JSON object.")
            appendLine("Do not use Markdown fences or explanations.")
            appendLine(
                """POST: {"action":"POST","content":"..."}"""
            )
            appendLine(
                """LIKE: {"action":"LIKE","postId":"..."}"""
            )
            appendLine(
                """COMMENT: {"action":"COMMENT","postId":"...","content":"..."}"""
            )
            appendLine(
                """DM: {"action":"DM","accountId":"...","content":"..."}"""
            )
            appendLine(
                """NONE: {"action":"NONE"}"""
            )
            appendLine()

            appendLine("Only use post IDs and account IDs from the supplied candidate lists.")
            appendLine("Never invent an ID.")
            appendLine()

            appendLine("CHARACTER-SPECIFIC GUIDANCE:")
            appendLine(
                "A character who enjoys gaming should naturally notice gaming-related posts."
            )
            appendLine(
                "A character interested in family, cooking, gardening or practical technology " +
                    "should be more likely to notice those subjects."
            )
            appendLine(
                "A character with niche hobbies should favor those interests over unrelated trends."
            )
            appendLine(
                "A character's personality should shape how they express opinions, humor, " +
                    "affection, curiosity and disagreement."
            )
            appendLine()

            appendLine("CURRENT CHARACTER CONTEXT:")
            appendLine(basePrompt)
            appendLine()

            appendLine("FINAL INSTRUCTION:")
            appendLine(
                "Make this action unmistakably consistent with this character's identity."
            )
        }
    }

    // =========================================================
    // MODEL RESPONSE PARSING
    // =========================================================

    private data class GeneratedAction(
        val action: String,
        val content: String = "",
        val postId: String = "",
        val accountId: String = ""
    )

    private fun parseAction(
        generatedText: String
    ): GeneratedAction {

        val start =
            generatedText.indexOf('{')

        val end =
            generatedText.lastIndexOf('}')

        if (start < 0 || end <= start) {
            return GeneratedAction(action = "NONE")
        }

        val jsonText =
            generatedText.substring(start, end + 1)

        val json =
            JSONObject(jsonText)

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

            else -> AutonomousActionResult(
                actionType = "NONE",
                performed = false,
                detail = "The character chose not to perform an action."
            )
        }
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
            candidates.firstOrNull {
                it.post.id == postId
            } ?: return invalidCandidate("LIKE")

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
            candidates.firstOrNull {
                it.post.id == postId
            } ?: return invalidCandidate("COMMENT")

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
            detail = "Published a character-specific comment."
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

        val existing =
            conversationDao.getAll()
                .first()
                .filter {
                    it.conversationType == "DIRECT"
                }
                .firstOrNull { conversation ->

                    val participants =
                        participantDao.getParticipants(
                            conversation.id
                        ).first()

                    val participantIds =
                        participants.map { it.accountId }.toSet()

                    participantIds ==
                        setOf(senderAccountId, recipientAccountId)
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
        detail = "The selected item was unavailable or was not an approved candidate."
    )
}
