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
import androidx.compose.material3.Checkbox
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
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.GroupChatRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun GroupChatScreen(
    repository: GroupChatRepository,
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

    val availableAccounts = activeAccounts.filter {
        it.id != activeAccountId
    }

    val groupsFlow = remember(activeAccountId) {
        if (activeAccountId != null) {
            repository.observeGroups(activeAccountId!!)
        } else {
            flowOf(emptyList())
        }
    }

    val groups by groupsFlow.collectAsState(
        initial = emptyList()
    )

    var selectedGroupId by remember {
        mutableStateOf<String?>(null)
    }

    var showCreateGroup by remember {
        mutableStateOf(false)
    }

    var groupName by remember {
        mutableStateOf("")
    }

    var selectedAccountIds by remember {
        mutableStateOf(setOf<String>())
    }

    var messageText by remember {
        mutableStateOf("")
    }

    var statusMessage by remember {
        mutableStateOf("")
    }

    val selectedGroup = groups.firstOrNull {
        it.id == selectedGroupId
    }

    val messagesFlow = remember(selectedGroupId) {
        if (selectedGroupId != null) {
            repository.observeGroupMessages(selectedGroupId!!)
        } else {
            flowOf(emptyList())
        }
    }

    val messages by messagesFlow.collectAsState(
        initial = emptyList()
    )

    val participantsFlow = remember(selectedGroupId) {
        if (selectedGroupId != null) {
            repository.observeGroupParticipants(selectedGroupId!!)
        } else {
            flowOf(emptyList())
        }
    }

    val participants by participantsFlow.collectAsState(
        initial = emptyList()
    )

    LaunchedEffect(activeAccountId) {
        selectedGroupId = null
        showCreateGroup = false
        selectedAccountIds = emptySet()
        messageText = ""
        statusMessage = ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        if (selectedGroupId == null && !showCreateGroup) {

            Text(
                text = "Group Chats",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = activeAccount?.let {
                    "Creating and sending as ${it.displayName} (@${it.username})"
                } ?: "Select a Main or Alt account first."
            )

            Button(
                onClick = {
                    showCreateGroup = true
                    groupName = ""
                    selectedAccountIds = emptySet()
                    statusMessage = ""
                },
                enabled = activeAccount != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create group chat")
            }

            Text(
                text = "Your groups",
                style = MaterialTheme.typography.titleLarge
            )

            if (groups.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            "You are not in any group chats yet. Create one to start a conversation with multiple accounts."
                        )
                    }
                }
            } else {
                groups.forEach { group ->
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
                                    text = group.title,
                                    style = MaterialTheme.typography.titleMedium
                                )

                                Text(
                                    text = "Group conversation",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    selectedGroupId = group.id
                                    statusMessage = ""
                                }
                            ) {
                                Text("Open")
                            }
                        }
                    }
                }
            }

        } else if (showCreateGroup) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Create a group",
                    style = MaterialTheme.typography.titleLarge
                )

                OutlinedButton(
                    onClick = {
                        showCreateGroup = false
                        selectedAccountIds = emptySet()
                        statusMessage = ""
                    }
                ) {
                    Text("Cancel")
                }
            }

            Text(
                text = "You: ${activeAccount?.displayName ?: "No active account"}"
            )

            OutlinedTextField(
                value = groupName,
                onValueChange = {
                    groupName = it
                    statusMessage = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text("Group name")
                },
                singleLine = true
            )

            Text(
                text = "Invite accounts",
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "Select at least two other accounts. AI accounts can join groups, but they cannot send messages as your active identity."
            )

            if (availableAccounts.isEmpty()) {
                Text("There are no other active accounts to invite.")
            } else {
                availableAccounts.forEach { account ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Checkbox(
                                checked = account.id in selectedAccountIds,
                                onCheckedChange = { checked ->
                                    selectedAccountIds =
                                        if (checked) {
                                            selectedAccountIds + account.id
                                        } else {
                                            selectedAccountIds - account.id
                                        }

                                    statusMessage = ""
                                }
                            )

                            Column(
                                modifier = Modifier.padding(
                                    start = 8.dp,
                                    top = 10.dp
                                )
                            ) {
                                Text(account.displayName)

                                Text(
                                    text = "@${account.username} · ${account.accountType}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = "${selectedAccountIds.size} invited · ${selectedAccountIds.size + 1} total members"
            )

            Button(
                onClick = {
                    val creatorId = activeAccountId

                    if (creatorId != null) {
                        scope.launch {
                            try {
                                val newGroupId = repository.createGroupChat(
                                    creatorAccountId = creatorId,
                                    groupName = groupName,
                                    invitedAccountIds = selectedAccountIds.toList()
                                )

                                selectedGroupId = newGroupId
                                showCreateGroup = false
                                groupName = ""
                                selectedAccountIds = emptySet()
                                statusMessage = ""
                            } catch (exception: Exception) {
                                statusMessage = exception.message
                                    ?: "Could not create the group."
                            }
                        }
                    }
                },
                enabled = groupName.isNotBlank() &&
                    selectedAccountIds.size >= 2 &&
                    activeAccountId != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create group")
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
                        text = selectedGroup?.title ?: "Group chat",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Text(
                        text = "${participants.size} members",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                OutlinedButton(
                    onClick = {
                        selectedGroupId = null
                        messageText = ""
                        statusMessage = ""
                    }
                ) {
                    Text("Back")
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Group members",
                        style = MaterialTheme.typography.titleMedium
                    )

                    participants.forEach { account ->
                        Text(
                            text = "${account.displayName} (@${account.username})"
                        )
                    }
                }
            }

            Text(
                text = "Conversation",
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
                            "No messages yet. Start the group conversation below."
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

                            Text(
                                text = item.message.content,
                                style = MaterialTheme.typography.bodyLarge
                            )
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
                    Text("Write a group message")
                },
                minLines = 2,
                maxLines = 5
            )

            Button(
                onClick = {
                    val accountId = activeAccountId
                    val conversationId = selectedGroupId

                    if (
                        accountId != null &&
                        conversationId != null
                    ) {
                        scope.launch {
                            try {
                                repository.sendGroupMessage(
                                    conversationId = conversationId,
                                    senderAccountId = accountId,
                                    content = messageText
                                )

                                messageText = ""
                                statusMessage = "Group message sent."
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
