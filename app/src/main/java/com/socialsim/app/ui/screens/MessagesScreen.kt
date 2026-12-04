package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.model.EventInvitationCodec
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.GroupChatRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun MessagesScreen(
    repository: DirectMessageRepository,
    groupChatRepository: GroupChatRepository,
    activeIdentityStore: ActiveIdentityStore
) {
    var selectedSection by remember {
        mutableStateOf("DIRECT")
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (selectedSection == "DIRECT") {
                Button(
                    onClick = { selectedSection = "DIRECT" },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Direct")
                }
            } else {
                OutlinedButton(
                    onClick = { selectedSection = "DIRECT" },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Direct")
                }
            }

            if (selectedSection == "GROUPS") {
                Button(
                    onClick = { selectedSection = "GROUPS" },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Groups")
                }
            } else {
                OutlinedButton(
                    onClick = { selectedSection = "GROUPS" },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Groups")
                }
            }
        }

        when (selectedSection) {
            "GROUPS" -> GroupChatScreen(
                repository = groupChatRepository,
                activeIdentityStore = activeIdentityStore
            )

            else -> DirectMessagesContent(
                repository = repository,
                activeIdentityStore = activeIdentityStore
            )
        }
    }
}

@Composable
private fun DirectMessagesContent(
    repository: DirectMessageRepository,
    activeIdentityStore: ActiveIdentityStore
) {
    val scope = rememberCoroutineScope()

    val activeAccountId by activeIdentityStore.activeAccountId
        .collectAsState(initial = null)

    val activeAccounts by repository.observeActiveAccounts()
        .collectAsState(initial = emptyList())

    val activeAccount = activeAccounts.firstOrNull {
        it.id == activeAccountId
    }

    val recipients = activeAccounts.filter {
        it.id != activeAccountId
    }

    val conversationsFlow = remember(activeAccountId) {
        if (activeAccountId != null) {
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

    val isAIConversation =
        selectedConversation?.otherAccount
            ?.accountType
            ?.trim()
            ?.equals("AI", ignoreCase = true) == true

    val messagesFlow = remember(selectedConversationId) {
        if (selectedConversationId != null) {
            repository.observeMessages(selectedConversationId!!)
        } else {
            flowOf(emptyList())
        }
    }

    val messages by messagesFlow.collectAsState(
        initial = emptyList()
    )

    LaunchedEffect(activeAccountId) {
        selectedConversationId = null
        selectedRecipientId = ""
        messageText = ""
        invitationActivity = ""
        invitationLocation = ""
        showInvitationForm = false
        statusMessage = ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectedConversationId == null) {

            Text(
                text = "Direct Messages",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = activeAccount?.let {
                    "Sending as ${it.displayName} (@${it.username})"
                } ?: "Select a Main or Alt account to send messages.",
                style = MaterialTheme.typography.bodyMedium
            )

            if (activeAccount == null) {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            "No active identity is selected. Choose a Main or Alt account from your Profile tab first."
                        )
                    }
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "New message",
                            style = MaterialTheme.typography.titleMedium
                        )

                        OutlinedButton(
                            onClick = {
                                recipientMenuExpanded = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val selectedRecipient = recipients.firstOrNull {
                                it.id == selectedRecipientId
                            }

                            Text(
                                selectedRecipient?.let {
                                    "${it.displayName} (@${it.username})"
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
                                                style = MaterialTheme.typography.bodySmall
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
                                        val conversationId =
                                            repository.openOrCreateDirectConversation(
                                                senderAccountId = activeAccount.id,
                                                recipientAccountId = selectedRecipientId
                                            )

                                        selectedConversationId = conversationId
                                        statusMessage = ""
                                    } catch (exception: Exception) {
                                        statusMessage = exception.message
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
                text = "Your conversations",
                style = MaterialTheme.typography.titleLarge
            )

            if (conversations.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            "No direct conversations yet. Choose an account above to start one."
                        )
                    }
                }
            } else {
                conversations.forEach { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.otherAccount?.displayName
                                        ?: item.conversation.title.ifBlank {
                                            "Direct conversation"
                                        },
                                    style = MaterialTheme.typography.titleMedium
                                )

                                Text(
                                    text = item.otherAccount?.let {
                                        "@${it.username}"
                                    } ?: "Account unavailable",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    selectedConversationId =
                                        item.conversation.id
                                    statusMessage = ""
                                }
                            ) {
                                Text("Open")
                            }
                        }
                    }
                }
            }

        } else {

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = selectedConversation?.otherAccount?.displayName
                            ?: "Direct conversation",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Text(
                        text = selectedConversation?.otherAccount?.let {
                            "@${it.username}"
                        } ?: "",
                        style = MaterialTheme.typography.bodySmall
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

            Text(
                text = "Messages",
                style = MaterialTheme.typography.titleMedium
            )

            if (messages.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            "This conversation is empty. Send the first message below."
                        )
                    }
                }
            } else {
                messages.forEach { item ->

                    val isOwnMessage =
                        item.message.senderAccountId == activeAccountId

                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (isOwnMessage) {
                                    "You"
                                } else {
                                    item.sender?.displayName
                                        ?: "Unknown account"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )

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
                                        text = "Event invitation",
                                        style = MaterialTheme.typography.titleMedium
                                    )

                                    Text(
                                        text = "Activity / scenario",
                                        style = MaterialTheme.typography.labelMedium
                                    )

                                    Text(
                                        text = invitation.activityScenario,
                                        style = MaterialTheme.typography.bodyLarge
                                    )

                                    Text(
                                        text = "Location",
                                        style = MaterialTheme.typography.labelMedium
                                    )

                                    Text(
                                        text = invitation.location,
                                        style = MaterialTheme.typography.bodyLarge
                                    )

                                    Text(
                                        text = "Status: ${invitation.status}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                } else {
                                    Text(
                                        text = "This event invitation could not be displayed.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            } else {
                                Text(
                                    text = item.message.content,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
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
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Event invitation",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(
                                text = "Invite this AI account to an activity or scenario.",
                                style = MaterialTheme.typography.bodySmall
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
                                    val conversationId =
                                        selectedConversationId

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
                                                statusMessage =
                                                    "Event invitation sent."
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
                                statusMessage = exception.message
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
                text = statusMessage,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
