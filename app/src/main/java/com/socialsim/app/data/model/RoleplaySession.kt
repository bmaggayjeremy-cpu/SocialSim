package com.socialsim.app.data.model

import org.json.JSONObject
import java.util.UUID

data class RoleplaySession(
    val id: String = UUID.randomUUID().toString(),
    val invitationMessageId: String,
    val conversationId: String,
    val hostAccountId: String,
    val characterId: String,
    val characterAccountId: String,
    val activityScenario: String,
    val location: String,
    val status: String = "ACTIVE",
    val createdAt: Long = System.currentTimeMillis()
)

object RoleplaySessionCodec {

    private const val FORMAT_TYPE =
        "SOCIALSIM_ROLEPLAY_SESSION"

    fun encode(session: RoleplaySession): String {
        return JSONObject()
            .put("formatType", FORMAT_TYPE)
            .put("id", session.id)
            .put("invitationMessageId", session.invitationMessageId)
            .put("conversationId", session.conversationId)
            .put("hostAccountId", session.hostAccountId)
            .put("characterId", session.characterId)
            .put("characterAccountId", session.characterAccountId)
            .put("activityScenario", session.activityScenario)
            .put("location", session.location)
            .put("status", session.status)
            .put("createdAt", session.createdAt)
            .toString()
    }

    fun decodeOrNull(content: String): RoleplaySession? {
        return try {
            val json = JSONObject(content)

            if (json.optString("formatType") != FORMAT_TYPE) {
                return null
            }

            val invitationMessageId =
                json.optString("invitationMessageId")

            val conversationId =
                json.optString("conversationId")

            val hostAccountId =
                json.optString("hostAccountId")

            val characterId =
                json.optString("characterId")

            val characterAccountId =
                json.optString("characterAccountId")

            val activityScenario =
                json.optString("activityScenario")

            val location =
                json.optString("location")

            if (
                invitationMessageId.isBlank() ||
                conversationId.isBlank() ||
                hostAccountId.isBlank() ||
                characterId.isBlank() ||
                characterAccountId.isBlank() ||
                activityScenario.isBlank() ||
                location.isBlank()
            ) {
                return null
            }

            RoleplaySession(
                id = json.optString("id").ifBlank {
                    UUID.randomUUID().toString()
                },
                invitationMessageId = invitationMessageId,
                conversationId = conversationId,
                hostAccountId = hostAccountId,
                characterId = characterId,
                characterAccountId = characterAccountId,
                activityScenario = activityScenario,
                location = location,
                status = json.optString("status", "ACTIVE"),
                createdAt = json.optLong(
                    "createdAt",
                    System.currentTimeMillis()
                )
            )
        } catch (_: Exception) {
            null
        }
    }
}
