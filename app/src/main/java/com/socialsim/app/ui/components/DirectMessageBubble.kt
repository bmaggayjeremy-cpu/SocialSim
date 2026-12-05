package com.socialsim.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.model.EventInvitationCodec
import com.socialsim.app.data.repository.DirectMessageItem
import com.socialsim.app.data.repository.DirectMessageReactionCodec
import java.text.DateFormat
import java.util.Date

private val DirectMessageSentBlue =
    Color(0xFF1D9BF0)

private val DirectMessageReceivedSurface =
    Color(0xFF16181C)

private val DirectMessageReactionSurface =
    Color(0xFF202327)

private val DirectMessageReactionSelected =
    Color(0xFF123B55)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DirectMessageBubble(
    item: DirectMessageItem,
    own: Boolean,
    allMessages: List<DirectMessageItem>,
    activeAccountId: String?,
    onToggleReaction: (String, String) -> Unit,
    deliveryStatus: String? = null
) {
    val message = item.message

    var reactionMenuExpanded by remember(message.id) {
        mutableStateOf(false)
    }

    val reactions = remember(
        allMessages,
        message.id,
        activeAccountId
    ) {
        val matching = allMessages.mapNotNull { candidate ->
            val candidateMessage = candidate.message

            if (
                !candidateMessage.messageType.equals(
                    DirectMessageReactionCodec.MESSAGE_TYPE,
                    ignoreCase = true
                )
            ) {
                return@mapNotNull null
            }

            val payload =
                DirectMessageReactionCodec.decodeOrNull(
                    candidateMessage.content
                ) ?: return@mapNotNull null

            if (payload.targetMessageId != message.id) {
                return@mapNotNull null
            }

            Triple(
                payload.emoji,
                candidateMessage.senderAccountId,
                candidateMessage.id
            )
        }

        DirectMessageReactionCodec.supportedEmojis.mapNotNull { emoji ->
            val matchingEmoji = matching.filter {
                it.first == emoji
            }

            if (matchingEmoji.isEmpty()) {
                null
            } else {
                ReactionChipData(
                    emoji = emoji,
                    count = matchingEmoji.size,
                    selectedByMe = matchingEmoji.any {
                        it.second == activeAccountId
                    }
                )
            }
        }
    }

    val bubbleColor = if (own) {
        DirectMessageSentBlue
    } else {
        DirectMessageReceivedSurface
    }

    val bubbleShape = if (own) {
        RoundedCornerShape(
            topStart = 18.dp,
            topEnd = 18.dp,
            bottomEnd = 5.dp,
            bottomStart = 18.dp
        )
    } else {
        RoundedCornerShape(
            topStart = 18.dp,
            topEnd = 18.dp,
            bottomEnd = 18.dp,
            bottomStart = 5.dp
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (own) {
            Arrangement.End
        } else {
            Arrangement.Start
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.84f),
            horizontalAlignment = if (own) {
                Alignment.End
            } else {
                Alignment.Start
            },
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box {
                Column(
                    modifier = Modifier
                        .clip(bubbleShape)
                        .background(bubbleColor)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                reactionMenuExpanded = true
                            }
                        )
                        .padding(
                            horizontal = 14.dp,
                            vertical = 10.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (
                        message.messageType.equals(
                            "EVENT_INVITATION",
                            ignoreCase = true
                        )
                    ) {
                        val invitation =
                            EventInvitationCodec.decodeOrNull(
                                message.content
                            )

                        if (invitation != null) {
                            Text(
                                text = "Event invitation",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )

                            Text(
                                text = invitation.activityScenario,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )

                            Text(
                                text = "Location: ${invitation.location}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )

                            Text(
                                text = "Status: ${invitation.status}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        } else {
                            Text(
                                text = "This event invitation could not be displayed.",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White
                        )
                    }
                }

                DropdownMenu(
                    expanded = reactionMenuExpanded,
                    onDismissRequest = {
                        reactionMenuExpanded = false
                    }
                ) {
                    DirectMessageReactionCodec.supportedEmojis.forEach { emoji ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = emoji,
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            onClick = {
                                reactionMenuExpanded = false
                                onToggleReaction(
                                    message.id,
                                    emoji
                                )
                            }
                        )
                    }
                }
            }

            if (reactions.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (own) {
                        Arrangement.End
                    } else {
                        Arrangement.Start
                    },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    reactions.forEach { reaction ->
                        Row(
                            modifier = Modifier
                                .padding(end = 5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (reaction.selectedByMe) {
                                        DirectMessageReactionSelected
                                    } else {
                                        DirectMessageReactionSurface
                                    }
                                )
                                .combinedClickable(
                                    onClick = {
                                        onToggleReaction(
                                            message.id,
                                            reaction.emoji
                                        )
                                    },
                                    onLongClick = {
                                        reactionMenuExpanded = true
                                    }
                                )
                                .padding(
                                    horizontal = 9.dp,
                                    vertical = 5.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = reaction.emoji,
                                style = MaterialTheme.typography.labelMedium
                            )

                            Text(
                                text = reaction.count.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = DateFormat.getTimeInstance(
                        DateFormat.SHORT
                    ).format(Date(message.sentAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                /*
                 * The next MessagesScreen replacement supplies
                 * Delivered or Seen based on the recipient's
                 * existing lastReadAt value.
                 *
                 * Existing call sites remain compatible because
                 * deliveryStatus is optional.
                 */
                if (own && !deliveryStatus.isNullOrBlank()) {
                    Text(
                        text = "· $deliveryStatus",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (
                            deliveryStatus.equals(
                                "Seen",
                                ignoreCase = true
                            )
                        ) {
                            DirectMessageSentBlue
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

private data class ReactionChipData(
    val emoji: String,
    val count: Int,
    val selectedByMe: Boolean
)

@Composable
fun DirectMessageDateSeparator(
    timestamp: Long
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                vertical = 12.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Color(0xFF2F3336),
            thickness = 1.dp
        )

        Text(
            text = DateFormat.getDateInstance(
                DateFormat.MEDIUM
            ).format(Date(timestamp)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Color(0xFF2F3336),
            thickness = 1.dp
        )
    }
}
