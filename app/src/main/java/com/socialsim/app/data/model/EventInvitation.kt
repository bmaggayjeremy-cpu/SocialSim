package com.socialsim.app.data.model

import org.json.JSONObject
import java.util.UUID

/**
 * Structured invitation sent through a direct message.
 *
 * Invitations remain pending until a later batch implements
 * character decisions and roleplay session creation.
 */
data class EventInvitation(
    val id: String = UUID.randomUUID().toString(),
    val activityScenario: String,
    val location: String,
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = "PENDING"
)

/**
 * Encodes and decodes event invitations inside the existing
 * DirectMessageEntity.content field.
 *
 * No database schema change is required.
 */
object EventInvitationCodec {

    private const val FORMAT_TYPE =
        "SOCIALSIM_EVENT_INVITATION"

    fun encode(invitation: EventInvitation): String {
        return JSONObject()
            .put("formatType", FORMAT_TYPE)
            .put("id", invitation.id)
            .put("activityScenario", invitation.activityScenario)
            .put("location", invitation.location)
            .put("createdAt", invitation.createdAt)
            .put("status", invitation.status)
            .toString()
    }

    fun decodeOrNull(content: String): EventInvitation? {
        return try {
            val json = JSONObject(content)

            if (json.optString("formatType") != FORMAT_TYPE) {
                return null
            }

            val activityScenario =
                json.optString("activityScenario").trim()

            val location =
                json.optString("location").trim()

            if (
                activityScenario.isBlank() ||
                location.isBlank()
            ) {
                return null
            }

            EventInvitation(
                id = json.optString("id").ifBlank {
                    UUID.randomUUID().toString()
                },
                activityScenario = activityScenario,
                location = location,
                createdAt = json.optLong(
                    "createdAt",
                    System.currentTimeMillis()
                ),
                status = json.optString("status", "PENDING")
            )
        } catch (_: Exception) {
            null
        }
    }
}
