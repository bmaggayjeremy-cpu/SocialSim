package com.socialsim.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.model.EventInvitationCodec
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.GroupChatRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun MessagesScreen(
    repository: DirectMessageRepository,
    groupChatRepository: GroupChatRepository,
    activeIdentityStore: ActiveIdentityStore,
    initialRecipientAccountId: String? = null,
    onRecipientHandled: () -> Unit = {},
    onOpenProfile: (String) -> Unit = {}
) {
    var selectedSection by remember {
        mutableStateOf("DIRECT")
    }

    /*
     * A profile's Message button must always open the Direct section,
     * even if the user previously had the Groups section selected.
     */
    LaunchedEffect(initialRecipientAccountId) {
        if (!initialRecipientAccountId.isNullOrBlank()) {
            selectedSection = "DIRECT"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selectedSection == "DIRECT") {
                Button(
                    onClick = {
                        selectedSection = "DIRECT"
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Direct")
                }
            } else {
                OutlinedButton(
                    onClick = {
                        selectedSection = "DIRECT"
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Direct")
                }
            }

            if (selectedSection == "GROUPS") {
                Button(
                    onClick = {
                        selectedSection = "GROUPS"
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Groups")
                }
            } else {
                OutlinedButton(
                    onClick = {
                        selectedSection = "GROUPS"
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Groups")
                }
            }
        }

        MessagesHairline()

        when (selectedSection) {
            "GROUPS" -> GroupChatScreen(
                repository = groupChatRepository,
                activeIdentityStore = activeIdentityStore
            )

            else -> DirectMessagesContent(
                repository = repository,
                activeIdentityStore = activeIdentityStore,
                initialRecipientAccountId = initialRecipientAccountId,
                onRecipientHandled = onRecipientHandled,
                onOpenProfile = onOpenProfile
            )
        }
    }
}

@Composable
private fun DirectMessagesContent(
    repository: DirectMessageRepository,
    activeIdentityStore: ActiveIdentityStore,
    initialRecipientAccountId: String?,
    onRecipientHandled: () -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    val activeAccountId by activeIdentityStore.activeAccountId.collectAsState(
        initial = null
    )

    val activeAccounts by repository.observeActiveAccounts().collectAsState(
        initial = emptyList()
    )

    val activeAccount = activeAccounts.firstOrNull {
        it.id == activeAccountId
    }

    val recipients = activeAccounts.filter {
        it.id != activeAccountId
    }

    val conversationsFlow = remember(activeAccountId) {
        if (!activeAccountId.isNullOrBlank()) {
            repository.observeConversations(activeAccountId!!)
        } else {
            flowOf(emptyList())
        }
    }

    val conversations by conversationsFlow.collectAsState(
        initial = emptyList()
    )

    var selectedConversationId by remember {
        mutableStateOf<String?>(null)
    }

    var selectedRecipientId by remember {
        mutableStateOf("")
    }

    var recipientMenuExpanded by remember {
        mutableStateOf(false)
    }

    var messageText by remember {
        mutableStateOf("")
    }

    var invitationActivity by remember {
        mutableStateOf("")
    }

    var invitationLocation by remember {
        mutableStateOf("")
    }

    var showInvitationForm by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf("")
    }

    val selectedConversation = conversations.firstOrNull {
        it.conversation.id == selectedConversationId
    }

    val isAIConversation = selectedConversation
        ?.otherAccount
        ?.accountType
        ?.trim()
        ?.equals("AI", ignoreCase = true) == true

    val messagesFlow = remember(
        selectedConversationId,
        activeAccountId
    ) {
        val conversationId = selectedConversationId
        val accountId = activeAccountId

        if (
            !conversationId.isNullOrBlank() &&
            !accountId.isNullOrBlank()
        ) {
            repository.observeMessages(
                conversationId = conversationId,
                accountId = accountId
            )
        } else {
            flowOf(emptyList())
        }
    }

    val messages by messagesFlow.collectAsState(
        initial = emptyList()
    )

    /*
     * Clear the previous identity's selected conversation when
     * the active account changes.
     *
     * This effect is deliberately declared before the recipient
     * effect below, so a requested new conversation is not cleared
     * immediately after it is opened.
     */
    LaunchedEffect(activeAccountId) {
        selectedConversationId = null
        selectedRecipientId = ""
        recipientMenuExpanded = false
        messageText = ""
        invitationActivity = ""
        invitationLocation = ""
        showInvitationForm = false
        statusMessage = ""
    }

    /*
     * A profile's Message button supplies the recipient account ID.
     * Open the conversation as the currently active Main/Alt account.
     * The repository validates the sender and participant membership.
     */
    LaunchedEffect(
        initialRecipientAccountId,
        activeAccountId
    ) {
        val recipientId = initialRecipientAccountId
        val senderId = activeAccountId

        if (
            recipientId.isNullOrBlank() ||
            senderId.isNullOrBlank()
        ) {
            return@LaunchedEffect
        }

        try {
            selectedConversationId =
                repository.openOrCreateDirectConversation(
                    senderAccountId = senderId,
                    recipientAccountId = recipientId
                )

            selectedRecipientId = recipientId
            messageText = ""
            invitationActivity = ""
            invitationLocation = ""
            showInvitationForm = false
            statusMessage = ""
        } catch (exception: Exception) {
            selectedConversationId = null
            statusMessage = exception.message
                ?: "Could not open this direct conversation."
        } finally {
            onRecipientHandled()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = 16.dp,
                vertical = 14.dp
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectedConversationId == null) {
            Text(
                "Direct Messages",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                activeAccount?.let {
                    "Sending as ${it.displayName}  @${it.username}"
                } ?: "Select a Main or Alt account to send messages.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (activeAccount == null) {
                EmptySectionCard(
                    title = "No active identity",
                    description = "Choose a Main or Alt account from your Profile tab first."
                )
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "New message",
                            style = MaterialTheme.typography.titleMedium
                        )

                        OutlinedButton(
                            onClick = {
                                recipientMenuExpanded = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val recipient = recipients.firstOrNull {
                                it.id == selectedRecipientId
                            }

                            Text(
                                recipient?.let {
                                    "${it.displayName}  @${it.username}"
                                } ?: "Choose an account"
                            )
                        }

                        DropdownMenu(
                            expanded = recipientMenuExpanded,
                            onDismissRequest = {
                                recipientMenuExpanded = false
                            }
                        ) {
                            recipients.forEach { account ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(account.displayName)

                                            Text(
                                                "@${account.username} · ${account.accountType}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    onClick = {
                                        selectedRecipientId = account.id
                                        recipientMenuExpanded = false
                                    }
                                )
                            }
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    try {
                                        selectedConversationId =
                                            repository.openOrCreateDirectConversation(
                                                senderAccountId = activeAccount.id,
                                                recipientAccountId = selectedRecipientId
                                            )

                                        statusMessage = ""
                                    } catch (exception: Exception) {
                                        statusMessage =
                                            exception.message
                                                ?: "Could not open this conversation."
                                    }
                                }
                            },
                            enabled = selectedRecipientId.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open conversation")
                        }
                    }
                }
            }

            Text(
                "Your conversations",
                style = MaterialTheme.typography.titleLarge
            )

            if (conversations.isEmpty()) {
                EmptySectionCard(
                    title = "No direct conversations yet",
                    description = "Choose an account above to start a conversation."
                )
            } else {
                conversations.forEach { item ->
                    val account = item.otherAccount

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                account?.id?.let(onOpenProfile)
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SocialAvatar(
                            displayName = account?.displayName
                                ?: "Unknown account",
                            accountId = account?.id,
                            size = 48.dp
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    account?.id?.let(onOpenProfile)
                                },
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                account?.displayName
                                    ?: item.conversation.title.ifBlank {
                                        "Direct conversation"
                                    },
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(
                                account?.let {
                                    "@${it.username}"
                                } ?: "Account unavailable",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                selectedConversationId = item.conversation.id
                                statusMessage = ""
                            }
                        ) {
                            Text("Open")
                        }
                    }

                    MessagesHairline()
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SocialAvatar(
                    displayName = selectedConversation
                        ?.otherAccount
                        ?.displayName ?: "Conversation",
                    accountId = selectedConversation?.otherAccount?.id,
                    size = 44.dp
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            selectedConversation?.otherAccount?.id
                                ?.let(onOpenProfile)
                        },
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        selectedConversation
                            ?.otherAccount
                            ?.displayName ?: "Direct conversation",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Text(
                        selectedConversation
                            ?.otherAccount
                            ?.let { "@${it.username}" } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedButton(
                    onClick = {
                        selectedConversationId = null
                        messageText = ""
                        invitationActivity = ""
                        invitationLocation = ""
                        showInvitationForm = false
                        statusMessage = ""
                    }
                ) {
                    Text("Back")
                }
            }

            MessagesHairline()

            Text(
                "Messages",
                style = MaterialTheme.typography.titleMedium
            )

            if (messages.isEmpty()) {
                EmptySectionCard(
                    title = "This conversation is empty",
                    description = "Send the first message below."
                )
            } else {
                messages.forEach { item ->
                    val own =
                        item.message.senderAccountId == activeAccountId

                    val sender = item.sender ?: if (own) {
                        activeAccount
                    } else {
                        null
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        SocialAvatar(
                            displayName = sender?.displayName
                                ?: if (own) "You" else "Unknown",
                            accountId = sender?.id,
                            size = 38.dp
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        sender?.id?.let(onOpenProfile)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    sender?.displayName
                                        ?: if (own) "You" else "Unknown account",
                                    style = MaterialTheme.typography.labelLarge
                                )

                                Text(
                                    sender?.let {
                                        "@${it.username}"
                                    } ?: if (own) "@you" else "@unknown",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Text(
                                    "· ${
                                        DateFormat.getTimeInstance(
                                            DateFormat.SHORT
                                        ).format(Date(item.message.sentAt))
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (
                                item.message.messageType.equals(
                                    "EVENT_INVITATION",
                                    ignoreCase = true
                                )
                            ) {
                                val invitation =
                                    EventInvitationCodec.decodeOrNull(
                                        item.message.content
                                    )

                                if (invitation != null) {
                                    Text(
                                        "Event invitation",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )

                                    Text(
                                        "Activity / scenario",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Text(
                                        invitation.activityScenario,
                                        style = MaterialTheme.typography.bodyLarge
                                    )

                                    Text(
                                        "Location",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Text(
                                        invitation.location,
                                        style = MaterialTheme.typography.bodyLarge
                                    )

                                    Text(
                                        "Status: ${invitation.status}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                } else {
                                    Text(
                                        "This event invitation could not be displayed.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            } else {
                                Text(
                                    item.message.content,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }

                    MessagesHairline()
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (isAIConversation) {
                OutlinedButton(
                    onClick = {
                        showInvitationForm = !showInvitationForm
                        statusMessage = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (showInvitationForm) {
                            "Close event invitation"
                        } else {
                            "Send event invitation"
                        }
                    )
                }

                if (showInvitationForm) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Event invitation",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(
                                "Invite this AI account to an activity or scenario.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedTextField(
                                value = invitationActivity,
                                onValueChange = {
                                    invitationActivity = it
                                    statusMessage = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text("Activity / scenario")
                                },
                                placeholder = {
                                    Text("Example: Go on a cafe date")
                                },
                                minLines = 2,
                                maxLines = 4
                            )

                            OutlinedTextField(
                                value = invitationLocation,
                                onValueChange = {
                                    invitationLocation = it
                                    statusMessage = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text("Location")
                                },
                                placeholder = {
                                    Text("Example: A cafe in the city")
                                },
                                minLines = 1,
                                maxLines = 2
                            )

                            Button(
                                onClick = {
                                    val accountId = activeAccountId
                                    val conversationId = selectedConversationId

                                    if (
                                        accountId != null &&
                                        conversationId != null
                                    ) {
                                        scope.launch {
                                            try {
                                                repository.sendEventInvitation(
                                                    conversationId = conversationId,
                                                    senderAccountId = accountId,
                                                    activityScenario = invitationActivity,
                                                    location = invitationLocation
                                                )

                                                invitationActivity = ""
                                                invitationLocation = ""
                                                showInvitationForm = false
                                                statusMessage = "Event invitation sent."
                                            } catch (exception: Exception) {
                                                statusMessage =
                                                    exception.message
                                                        ?: "Could not send this invitation."
                                            }
                                        }
                                    }
                                },
                                enabled = invitationActivity.isNotBlank() &&
                                    invitationLocation.isNotBlank() &&
                                    activeAccountId != null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Send invitation")
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = messageText,
                onValueChange = {
                    messageText = it
                    statusMessage = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text("Write a message")
                },
                minLines = 2,
                maxLines = 5
            )

            Button(
                onClick = {
                    val accountId = activeAccountId
                    val conversationId = selectedConversationId

                    if (
                        accountId != null &&
                        conversationId != null
                    ) {
                        scope.launch {
                            try {
                                repository.sendTextMessage(
                                    conversationId = conversationId,
                                    senderAccountId = accountId,
                                    content = messageText
                                )

                                messageText = ""
                                statusMessage = "Message sent."
                            } catch (exception: Exception) {
                                statusMessage =
                                    exception.message
                                        ?: "Could not send this message."
                            }
                        }
                    }
                },
                enabled = messageText.isNotBlank() &&
                    activeAccountId != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Send message")
            }
        }

        if (statusMessage.isNotBlank()) {
            Text(
                statusMessage,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun MessagesHairline() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}
