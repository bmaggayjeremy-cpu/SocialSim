package com.socialsim.app.ai.importer

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

/**
 * Supports:
 * - TavernAI / SillyTavern V1 flat character-card JSON
 * - SillyTavern V2 character-card JSON (the character fields are under "data")
 * - SocialSim's native JSON fields
 * - Labelled or free-form plain-text character files
 *
 * Parsing only creates temporary data. It does not access the database.
 */
object CharacterImportParser {

    fun parse(
        context: Context,
        uri: Uri,
        displayFileName: String
    ): CharacterImportData {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedReader(
                InputStreamReader(input, Charsets.UTF_8)
            ).use { it.readText() }
        } ?: throw IllegalArgumentException(
            "The selected file could not be opened."
        )

        if (text.isBlank()) {
            throw IllegalArgumentException("The selected file is empty.")
        }

        val extension = displayFileName
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)

        return when {
            extension == "txt" -> parseText(text)
            extension == "json" || text.trimStart().startsWith("{") ->
                parseJson(text)

            else -> throw IllegalArgumentException(
                "Unsupported file type. Choose a .json or .txt character file."
            )
        }
    }

    fun parseJson(jsonText: String): CharacterImportData {
        val root = try {
            JSONObject(jsonText)
        } catch (exception: Exception) {
            throw IllegalArgumentException(
                "This JSON file could not be read: ${
                    exception.message ?: "invalid JSON"
                }"
            )
        }

        val cardData = root.optJSONObject("data") ?: root
        val warnings = mutableListOf<String>()

        val name = firstNonBlank(
            cardData.optString("displayName"),
            cardData.optString("name"),
            root.optString("name"),
            cardData.optString("char_name")
        )

        val description = firstNonBlank(
            cardData.optString("description"),
            cardData.optString("char_persona"),
            cardData.optString("desc")
        )

        val personality = firstNonBlank(
            cardData.optString("personality"),
            cardData.optString("personality_summary")
        )

        val scenario = firstNonBlank(
            cardData.optString("scenario"),
            cardData.optString("world_scenario")
        )

        val firstMessage = firstNonBlank(
            cardData.optString("first_mes"),
            cardData.optString("first_message")
        )

        val exampleMessages = firstNonBlank(
            cardData.optString("mes_example"),
            cardData.optString("example_dialogue")
        )

        val creatorNotes = firstNonBlank(
            cardData.optString("creator_notes"),
            cardData.optString("creatorcomment")
        )

        val tags = jsonArrayToText(
            cardData.optJSONArray("tags")
        )

        val likes = firstNonBlank(
            cardData.optString("likes"),
            cardData.optString("favorite_things"),
            cardData.optString("interests")
        )

        val dislikes = firstNonBlank(
            cardData.optString("dislikes"),
            cardData.optString("disliked_things")
        )

        val age = readAge(
            firstNonBlank(
                cardData.optString("age"),
                cardData.optString("character_age"),
                description,
                personality
            )
        )

        val usernameCandidate = firstNonBlank(
            cardData.optString("username"),
            cardData.optString("user_name"),
            root.optString("username")
        )

        val extraParts = mutableListOf<String>()

        if (scenario.isNotBlank()) {
            extraParts.add("Scenario:\n$scenario")
        }

        if (firstMessage.isNotBlank()) {
            extraParts.add("First message:\n$firstMessage")
        }

        if (exampleMessages.isNotBlank()) {
            extraParts.add("Example dialogue:\n$exampleMessages")
        }

        if (creatorNotes.isNotBlank()) {
            extraParts.add("Creator notes:\n$creatorNotes")
        }

        if (tags.isNotBlank()) {
            extraParts.add("Tags: $tags")
        }

        // Preserve additional V2 metadata rather than silently discarding it.
        val systemPrompt = cardData.optString("system_prompt")
        val postHistory = cardData.optString("post_history_instructions")

        if (systemPrompt.isNotBlank()) {
            extraParts.add("System prompt:\n$systemPrompt")
        }

        if (postHistory.isNotBlank()) {
            extraParts.add("Post-history instructions:\n$postHistory")
        }

        if (name.isBlank()) {
            warnings.add("No character name was found in the JSON.")
        }

        if (description.isBlank()) {
            warnings.add("No description/bio was found in the JSON.")
        }

        val isSocialSim = root.has("socialSimVersion") ||
            root.has("displayName") ||
            cardData.has("displayName")

        return CharacterImportData(
            username = makeUsername(
                usernameCandidate.ifBlank { name }
            ),
            displayName = name,
            age = age,
            bio = firstNonBlank(
                cardData.optString("bio"),
                description
            ),
            gender = firstNonBlank(
                cardData.optString("gender"),
                cardData.optString("sex")
            ),
            sexuality = firstNonBlank(
                cardData.optString("sexuality"),
                cardData.optString("orientation")
            ),
            maritalStatus = firstNonBlank(
                cardData.optString("maritalStatus"),
                cardData.optString("marital_status")
            ),
            personality = personality,
            background = description,
            likes = likes,
            dislikes = dislikes,
            additionalTraits = extraParts.joinToString("\n\n"),
            sourceFormat = when {
                isSocialSim -> "SocialSim JSON"
                root.has("data") -> "SillyTavern V2 JSON"
                else -> "TavernAI / SillyTavern V1 JSON"
            },
            warnings = warnings
        )
    }

    fun parseText(text: String): CharacterImportData {
        val values = linkedMapOf<String, String>()
        val freeform = mutableListOf<String>()
        var currentKey: String? = null

        val aliases = mapOf(
            "name" to "name",
            "character name" to "name",
            "display name" to "name",
            "username" to "username",
            "user name" to "username",
            "age" to "age",
            "bio" to "bio",
            "description" to "description",
            "gender" to "gender",
            "sex" to "gender",
            "sexuality" to "sexuality",
            "orientation" to "sexuality",
            "marital status" to "maritalStatus",
            "relationship status" to "maritalStatus",
            "personality" to "personality",
            "background" to "background",
            "backstory" to "background",
            "scenario" to "scenario",
            "likes" to "likes",
            "interests" to "likes",
            "dislikes" to "dislikes",
            "additional traits" to "additionalTraits",
            "traits" to "additionalTraits",
            "notes" to "additionalTraits"
        )

        text.lines().forEach { rawLine ->
            val line = rawLine.trim()

            if (line.isBlank()) {
                currentKey = null
            } else {
                val separator = line.indexOfFirst {
                    it == ':' || it == '='
                }

                val possibleLabel = if (separator > 0) {
                    line.substring(0, separator)
                        .trim()
                        .lowercase(Locale.ROOT)
                } else {
                    ""
                }

                val mapped = aliases[possibleLabel]

                if (mapped != null) {
                    val value = line.substring(separator + 1).trim()

                    values[mapped] = listOfNotNull(
                        values[mapped],
                        value
                    ).filter {
                        it.isNotBlank()
                    }.joinToString("\n")

                    currentKey = mapped
                } else if (currentKey != null) {
                    val key = currentKey!!

                    values[key] = listOfNotNull(
                        values[key],
                        line
                    ).filter {
                        it.isNotBlank()
                    }.joinToString("\n")
                } else {
                    freeform.add(line)
                }
            }
        }

        val name = values["name"].orEmpty()
        val age = readAge(values["age"].orEmpty())

        val extras = mutableListOf<String>()

        values["scenario"]?.takeIf {
            it.isNotBlank()
        }?.let {
            extras.add("Scenario:\n$it")
        }

        values["additionalTraits"]?.takeIf {
            it.isNotBlank()
        }?.let {
            extras.add(it)
        }

        if (freeform.isNotEmpty()) {
            extras.add(
                "Imported notes:\n${freeform.joinToString("\n")}"
            )
        }

        val warnings = mutableListOf<String>()

        if (name.isBlank()) {
            warnings.add(
                "No labelled character name was found. Add one in the preview."
            )
        }

        if (age == null) {
            warnings.add(
                "No valid age was found. The creator will use age 18 as a starting value."
            )
        }

        return CharacterImportData(
            username = makeUsername(
                values["username"].orEmpty().ifBlank { name }
            ),
            displayName = name,
            age = age,
            bio = firstNonBlank(
                values["bio"],
                values["description"]
            ),
            gender = values["gender"].orEmpty(),
            sexuality = values["sexuality"].orEmpty(),
            maritalStatus = values["maritalStatus"].orEmpty(),
            personality = values["personality"].orEmpty(),
            background = values["background"].orEmpty(),
            likes = values["likes"].orEmpty(),
            dislikes = values["dislikes"].orEmpty(),
            additionalTraits = extras.joinToString("\n\n"),
            sourceFormat = "Plain text",
            warnings = warnings
        )
    }

    private fun jsonArrayToText(array: JSONArray?): String {
        if (array == null) return ""

        return (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf {
                it.isNotBlank()
            }
        }.joinToString(", ")
    }

    private fun readAge(value: String): Int? {
        val direct = value.trim().toIntOrNull()

        if (direct != null && direct in 1..120) {
            return direct
        }

        val match = Regex(
            """\b(\d{1,3})\s*(?:years?\s*old|yo)?\b""",
            RegexOption.IGNORE_CASE
        ).find(value) ?: return null

        return match.groupValues[1]
            .toIntOrNull()
            ?.takeIf { it in 1..120 }
    }

    private fun makeUsername(value: String): String {
        val clean = value.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9._]+"), "_")
            .trim('_', '.', ' ')
            .take(24)

        val candidate = clean.ifBlank {
            "imported_character"
        }

        return if (candidate.length >= 3) {
            candidate
        } else {
            "char_$candidate"
        }
    }

    private fun firstNonBlank(vararg values: String?): String {
        return values.firstOrNull {
            !it.isNullOrBlank() && it != "null"
        }.orEmpty().trim()
    }
}
