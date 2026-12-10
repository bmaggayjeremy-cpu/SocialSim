
package com.socialsim.app.data.repository

import com.socialsim.app.ai.model.ModelRole
import com.socialsim.app.ai.prompt.CharacterPromptBuilder
import com.socialsim.app.ai.prompt.CharacterPromptMessage
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.ActivityLogEntity
import com.socialsim.app.data.model.RoleplaySession
import com.socialsim.app.data.model.RoleplaySessionCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.UUID

data class RoleplaySessionSummary(
    val session: RoleplaySession,
    val characterName: String
)

data class RoleplaySceneTurn(
    val id: String,
    val sessionId: String,
    val speakerType: String,
    val speakerName: String,
    val actions: String,
    val dialogue: String,
    val createdAt: Long
)

class RoleplaySceneRepository(
    private val database: AppDatabase,
    private val promptBuilder: CharacterPromptBuilder,
    private val modelSwapper: LlamaModelSwapper,
    private val presenceStore: CharacterPresenceStore? = null
) {

    private val activityLogDao = database.activityLogDao()
    private val characterDao = database.characterDao()

    companion object {
        private const val SESSION_TYPE = "ROLEPLAY_SESSION"
        private const val TURN_TYPE = "ROLEPLAY_TURN"
        private const val TURN_FORMAT = "SOCIALSIM_ROLEPLAY_TURN"
        private const val MAX_RECENT_TURNS = 12
        private const val ROLEPLAY_AWAY_WINDOW_HOURS = 12L
    }

    fun observeSessions(): Flow<List<RoleplaySessionSummary>> {
        return combine(
            activityLogDao.getByType(SESSION_TYPE),
            characterDao.getAll()
        ) { logs, characters ->

            logs.mapNotNull { log ->

                val session = RoleplaySessionCodec.decodeOrNull(
                    log.description
                ) ?: return@mapNotNull null

                if (
                    !session.status.equals(
                        "ACTIVE",
                        ignoreCase = true
                    )
                ) {
                    return@mapNotNull null
                }

                val character = characters.firstOrNull {
                    it.id == session.characterId
                } ?: return@mapNotNull null

                RoleplaySessionSummary(
                    session = session,
                    characterName = character.displayName
                )
            }.sortedByDescending {
                it.session.createdAt
            }
        }
    }

    fun observeTurns(
        sessionId: String
    ): Flow<List<RoleplaySceneTurn>> {

        return activityLogDao.getByType(TURN_TYPE).map { logs ->

            logs.mapNotNull { log ->
                decodeTurn(log.description)
            }
                .filter { it.sessionId == sessionId }
                .sortedBy { it.createdAt }
        }
    }

    /**
     * Unload any cached social model before Roleplay attempts to load
     * Alice-Qwen3-4B. The Roleplay screen calls this immediately on entry,
     * before a scene can start or the model RAM check can run.
     */
    suspend fun prepareForRoleplay() {
        modelSwapper.prepareRoleplayModel()
    }

    suspend fun startSession(
        sessionId: String
    ) {

        require(sessionId.isNotBlank()) {
            "A roleplay session ID is required."
        }

        val session = getSession(sessionId)

        validateCharacter(session)
        markRoleplayAway(session.characterId)

        val existingTurns = observeTurns(sessionId).first()

        // Avoid generating duplicate opening scenes.
        if (
            existingTurns.any {
                it.speakerType == "CHARACTER"
            }
        ) {
            return
        }

        generateCharacterTurn(
            session = session,
            recentTurns = existingTurns,
            openingScene = true
        )
    }

    suspend fun sendUserTurn(
        sessionId: String,
        dialogue: String
    ) {

        val cleanedDialogue = dialogue.trim()

        require(cleanedDialogue.isNotEmpty()) {
            "Enter an action or dialogue before sending."
        }

        require(cleanedDialogue.length <= 3000) {
            "Your roleplay message is too long. Please keep it under 3,000 characters."
        }

        val session = getSession(sessionId)

        val character = validateCharacter(session)
        markRoleplayAway(character.id)

        val userTurn = RoleplaySceneTurn(
            id = UUID.randomUUID().toString(),
            sessionId = session.id,
            speakerType = "USER",
            speakerName = "You",
            actions = "",
            dialogue = cleanedDialogue,
            createdAt = System.currentTimeMillis()
        )

        saveTurn(
            characterId = character.id,
            turn = userTurn
        )

        val recentTurns = observeTurns(sessionId).first()

        generateCharacterTurn(
            session = session,
            recentTurns = recentTurns,
            openingScene = false
        )
    }

    /**
     * Keeps an actively roleplayed character Away for up to 12 hours.
     * Each roleplay turn refreshes this window. The sleep schedule still
     * takes priority inside CharacterPresenceStore.
     *
     * The store is optional for compatibility with the current
     * MainActivity constructor call. MainActivity must pass the shared
     * CharacterPresenceStore to enable this behavior at runtime.
     */
    private suspend fun markRoleplayAway(characterId: String) {
        presenceStore?.setAwayUntil(
            characterId = characterId,
            untilEpochMillis = System.currentTimeMillis() +
                ROLEPLAY_AWAY_WINDOW_HOURS * 60L * 60_000L
        )
    }

    private suspend fun getSession(
        sessionId: String
    ): RoleplaySession {

        val logs = activityLogDao
            .getByType(SESSION_TYPE)
            .first()

        return logs
            .asSequence()
            .mapNotNull {
                RoleplaySessionCodec.decodeOrNull(
                    it.description
                )
            }
            .firstOrNull {
                it.id == sessionId
            } ?: throw IllegalArgumentException(
                "This roleplay session could not be found."
            )
    }

    private suspend fun validateCharacter(
        session: RoleplaySession
    ): com.socialsim.app.data.entity.CharacterEntity {

        require(
            session.status.equals(
                "ACTIVE",
                ignoreCase = true
            )
        ) {
            "This roleplay session is no longer active."
        }

        val character = characterDao.getById(
            session.characterId
        ) ?: throw IllegalStateException(
            "The character for this session could not be found."
        )

        require(character.isActive) {
            "This character is inactive."
        }

        require(!character.isPaused) {
            "This character is currently paused."
        }

        return character
    }

    private suspend fun generateCharacterTurn(
        session: RoleplaySession,
        recentTurns: List<RoleplaySceneTurn>,
        openingScene: Boolean
    ) {

        val character = validateCharacter(session)

        val promptMessages = recentTurns
            .takeLast(MAX_RECENT_TURNS)
            .map { turn ->

                val content = buildString {

                    if (turn.actions.isNotBlank()) {
                        appendLine("Actions: ${turn.actions}")
                    }

                    if (turn.dialogue.isNotBlank()) {
                        append("Dialogue: ${turn.dialogue}")
                    }
                }.trim()

                CharacterPromptMessage(
                    speaker = turn.speakerName,
                    content = content
                )
            }

        val currentInstruction = (if (openingScene) {
            """
            Begin the roleplay scene immediately.
            In 2–4 concise sentences, establish the invited activity and location,
            describe your character's first natural action, and give one short
            spoken line that invites the user into the scene.
            Do not control or write dialogue for the user's character.
            """.trimIndent()
        } else {
            """
            Continue directly from the latest user contribution.
            Respond naturally as your character in a concise scene turn.
            React only to what the user actually said or did.
            Never decide the user's thoughts, feelings, actions, or dialogue.
            """.trimIndent()
        }) + "\n/no_think"

        val interactionContext = """
            DEDICATED ROLEPLAY SCENE

            Activity or scenario:
            ${session.activityScenario}

            Location:
            ${session.location}

            You are playing:
            ${character.displayName}

            This is an interactive roleplay, not a summary or
            ordinary social-media conversation.

            CHARACTER CONTROL RULES:

            1. You control only your own character.
            2. Never write the user's dialogue.
            3. Never decide the user's thoughts, feelings,
               actions, or reactions.
            4. You may describe your own character's movements,
               expressions, gestures, and surroundings.
            5. Keep the scene continuous and consistent.
            6. Use established character personality and memories.
            7. Never reveal private diary entries.
            8. Do not suddenly skip major events or time.
            9. Do not repeat the user's last message.
            10. Do not turn the response into a narrative summary.

            RESPONSE FORMAT:

            Return ONLY one valid JSON object:

            {
              "actions": "Describe your character's actions.",
              "dialogue": "Your character's spoken words."
            }

            The actions and dialogue must be separate.

            Actions should be written in third person or natural
            roleplay action style.

            Dialogue should contain only spoken words.
            Do not include quotation marks around the JSON itself.

            Keep both fields natural and consistent with the scene.
        """.trimIndent()

        val prompt = promptBuilder.buildPrompt(
            characterId = character.id,
            modelRole = ModelRole.ROLEPLAY,
            currentUserMessage = currentInstruction,
            recentMessages = promptMessages,
            interactionContext = interactionContext,
            maximumRecentMessages = MAX_RECENT_TURNS,
            maximumMemoriesPerLayer = 4
        )

        val rawResponse = modelSwapper.generate(
            role = ModelRole.ROLEPLAY,
            prompt = prompt,
            maxTokens = 180,
            contextSize = 2048,
            priority = com.socialsim.app.ai.runtime.LlamaGenerationPriority.ROLEPLAY
        ).getOrElse { error ->

            throw IllegalStateException(
                error.message
                    ?: "Roleplay AI could not generate a response."
            )
        }

        val responseJson = extractJsonObject(rawResponse)

        val actions = responseJson
            .optString("actions")
            .trim()

        val dialogue = responseJson
            .optString("dialogue")
            .trim()

        require(
            actions.isNotBlank() || dialogue.isNotBlank()
        ) {
            "Roleplay AI returned an empty scene response."
        }

        val characterTurn = RoleplaySceneTurn(
            id = UUID.randomUUID().toString(),
            sessionId = session.id,
            speakerType = "CHARACTER",
            speakerName = character.displayName,
            actions = actions,
            dialogue = dialogue,
            createdAt = System.currentTimeMillis()
        )

        saveTurn(
            characterId = character.id,
            turn = characterTurn
        )
    }

    private suspend fun saveTurn(
        characterId: String,
        turn: RoleplaySceneTurn
    ) {

        val json = JSONObject()
            .put("formatType", TURN_FORMAT)
            .put("id", turn.id)
            .put("sessionId", turn.sessionId)
            .put("speakerType", turn.speakerType)
            .put("speakerName", turn.speakerName)
            .put("actions", turn.actions)
            .put("dialogue", turn.dialogue)
            .put("createdAt", turn.createdAt)
            .toString()

        activityLogDao.insert(
            ActivityLogEntity(
                characterId = characterId,
                activityType = TURN_TYPE,
                description = json,
                relatedEntityType = SESSION_TYPE,
                relatedEntityId = turn.sessionId,
                createdAt = turn.createdAt
            )
        )
    }

    private fun decodeTurn(
        content: String
    ): RoleplaySceneTurn? {

        return try {

            val json = JSONObject(content)

            if (json.optString("formatType") != TURN_FORMAT) {
                return null
            }

            val sessionId = json.optString("sessionId")
            val speakerType = json.optString("speakerType")
            val speakerName = json.optString("speakerName")

            if (
                sessionId.isBlank() ||
                speakerType !in setOf("USER", "CHARACTER") ||
                speakerName.isBlank()
            ) {
                return null
            }

            RoleplaySceneTurn(
                id = json.optString("id").ifBlank {
                    UUID.randomUUID().toString()
                },
                sessionId = sessionId,
                speakerType = speakerType,
                speakerName = speakerName,
                actions = json.optString("actions"),
                dialogue = json.optString("dialogue"),
                createdAt = json.optLong(
                    "createdAt",
                    System.currentTimeMillis()
                )
            )

        } catch (_: Exception) {
            null
        }
    }

    private fun extractJsonObject(
        rawResponse: String
    ): JSONObject {

        val start = rawResponse.indexOf('{')
        val end = rawResponse.lastIndexOf('}')

        require(start >= 0 && end > start) {
            "Roleplay AI did not return the required actions and dialogue."
        }

        return try {
            JSONObject(
                rawResponse.substring(start, end + 1)
            )
        } catch (_: Exception) {
            throw IllegalStateException(
                "Roleplay AI returned unreadable scene data."
            )
        }
    }
}
