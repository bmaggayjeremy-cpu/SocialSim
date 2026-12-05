package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.DirectMessageEntity
import kotlinx.coroutines.flow.first

data class DirectMessageReactionPayload(
    val targetMessageId: String,
    val emoji: String
)

object DirectMessageReactionCodec {

    const val MESSAGE_TYPE = "REACTION"

    private const val PREFIX = "SOCIALSIM_REACTION_V1:"

    val supportedEmojis = listOf(
        "❤️",
        "😂",
        "😮",
        "😢",
        "👍"
    )

    fun encode(
        targetMessageId: String,
        emoji: String
    ): String {
        require(targetMessageId.isNotBlank()) {
            "The message to react to could not be found."
        }

        require(emoji in supportedEmojis) {
            "This reaction is not supported."
        }

        return "$PREFIX$targetMessageId|$emoji"
    }

    fun decodeOrNull(
        content: String
    ): DirectMessageReactionPayload? {
        if (!content.startsWith(PREFIX)) {
            return null
        }

        val payload = content.removePrefix(PREFIX)
        val separatorIndex = payload.indexOf('|')

        if (separatorIndex <= 0) {
            return null
        }

        val targetMessageId = payload.substring(
            0,
            separatorIndex
        )

        val emoji = payload.substring(
            separatorIndex + 1
        )

        if (
            targetMessageId.isBlank() ||
            emoji !in supportedEmojis
        ) {
            return null
        }

        return DirectMessageReactionPayload(
            targetMessageId = targetMessageId,
            emoji = emoji
        )
    }
}

class DirectMessageReactionRepository(
    private val database: AppDatabase
) {

    private val conversationDao =
        database.conversationDao()

    private val participantDao =
        database.conversationParticipantDao()

    private val messageDao =
        database.directMessageDao()

    /**
     * Adds or removes a reaction from a message.
     *
     * Any account that is a participant may react. This allows
     * both Main/Alt accounts and AI participant accounts to use
     * the same persistent reaction format.
     */
    suspend fun toggleReaction(
        conversationId: String,
        targetMessageId: String,
        reactingAccountId: String,
        emoji: String
    ) {
        require(conversationId.isNotBlank()) {
            "The conversation could not be found."
        }

        require(reactingAccountId.isNotBlank()) {
            "The reacting account could not be found."
        }

        require(emoji in DirectMessageReactionCodec.supportedEmojis) {
            "This reaction is not supported."
        }

        val conversation = conversationDao.getById(
            conversationId
        ) ?: throw IllegalArgumentException(
            "This conversation no longer exists."
        )

        require(
            conversation.conversationType.equals(
                "DIRECT",
                ignoreCase = true
            )
        ) {
            "Reactions are only supported in direct messages."
        }

        val participants = participantDao
            .getParticipants(conversationId)
            .first()

        require(
            participants.any {
                it.accountId == reactingAccountId
            }
        ) {
            "This account is not a participant in the conversation."
        }

        val targetMessage = messageDao.getById(
            targetMessageId
        ) ?: throw IllegalArgumentException(
            "The message you selected no longer exists."
        )

        require(targetMessage.conversationId == conversationId) {
            "That message does not belong to this conversation."
        }

        require(!targetMessage.isDeleted) {
            "You cannot react to a deleted message."
        }

        require(
            !targetMessage.messageType.equals(
                DirectMessageReactionCodec.MESSAGE_TYPE,
                ignoreCase = true
            )
        ) {
            "You cannot react to a reaction record."
        }

        val encodedReaction = DirectMessageReactionCodec.encode(
            targetMessageId = targetMessageId,
            emoji = emoji
        )

        val existingReaction = messageDao
            .getMessages(conversationId)
            .first()
            .firstOrNull { message ->
                !message.isDeleted &&
                    message.senderAccountId == reactingAccountId &&
                    message.messageType.equals(
                        DirectMessageReactionCodec.MESSAGE_TYPE,
                        ignoreCase = true
                    ) &&
                    message.content == encodedReaction
            }

        database.withTransaction {
            if (existingReaction != null) {
                messageDao.update(
                    existingReaction.copy(
                        isDeleted = true
                    )
                )
            } else {
                messageDao.insert(
                    DirectMessageEntity(
                        conversationId = conversationId,
                        senderAccountId = reactingAccountId,
                        content = encodedReaction,
                        messageType = DirectMessageReactionCodec.MESSAGE_TYPE
                    )
                )
            }
        }
    }
}
