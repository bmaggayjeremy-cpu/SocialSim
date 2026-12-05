
package com.socialsim.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.GroupChatRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun GroupChatScreen(
    repository: GroupChatRepository,
    activeIdentityStore: ActiveIdentityStore
) {
    val scope = rememberCoroutineScope()

    val activeAccountId by activeIdentityStore.activeAccountId.collectAsState(
        initial = null
    )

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

    val groups by groupsFlow.collectAsState(initial = emptyList())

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

    val messages by messagesFlow.collectAsState(initial = emptyList())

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

    /*
     * Applying imePadding at the screen root keeps the group
     * composer above the software keyboard.
     *
     * The conversation view gives its history the available
     * remaining height, so the composer does not scroll away
     * with older messages.
     */
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
    ) {
        when {
            selectedGroupId != null -> {
                GroupConversationContent(
                    groupTitle = selectedGroup?.title ?: "Group chat",
                    groupCreatorAccountId = selectedGroup?.createdByAccountId,
                    activeAccountId = activeAccountId,
                    participants = participants,
                    messages = messages,
                    activeAccount = activeAccount,
                    messageText = messageText,
                    statusMessage = statusMessage,
                    onMessageTextChange = {
                        messageText = it
                        statusMessage = ""
                    },
                    onBack = {
                        selectedGroupId = null
                        messageText = ""
                        statusMessage = ""
                    },
                    onSend = {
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
                    }
                )
            }

            showCreateGroup -> {
                CreateGroupContent(
                    activeAccount = activeAccount,
                    availableAccounts = availableAccounts,
                    groupName = groupName,
                    selectedAccountIds = selectedAccountIds,
                    statusMessage = statusMessage,
                    onGroupNameChange = {
                        groupName = it
                        statusMessage = ""
                    },
                    onAccountSelectionChange = { accountId, checked ->
                        selectedAccountIds = if (checked) {
                            selectedAccountIds + accountId
                        } else {
                            selectedAccountIds - accountId
                        }

                        statusMessage = ""
                    },
                    onCancel = {
                        showCreateGroup = false
                        selectedAccountIds = emptySet()
                        statusMessage = ""
                    },
                    onCreate = {
                        val creatorId = activeAccountId

                        if (creatorId != null) {
                            scope.launch {
                                try {
                                    selectedGroupId =
                                        repository.createGroupChat(
                                            creatorAccountId = creatorId,
                                            groupName = groupName,
                                            invitedAccountIds =
                                                selectedAccountIds.toList()
                                        )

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
                    }
                )
            }

            else -> {
                GroupListContent(
                    activeAccount = activeAccount,
                    groups = groups,
                    onCreateGroup = {
                        showCreateGroup = true
                        groupName = ""
                        selectedAccountIds = emptySet()
                        statusMessage = ""
                    },
                    onOpenGroup = { groupId ->
                        selectedGroupId = groupId
                        statusMessage = ""
                    }
                )
            }
        }
    }
}

@Composable
private fun GroupListContent(
    activeAccount: com.socialsim.app.data.entity.AccountEntity?,
    groups: List<com.socialsim.app.data.entity.ConversationEntity>,
    onCreateGroup: () -> Unit,
    onOpenGroup: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Group Chats",
            style = MaterialTheme.typography.headlineMedium
        )

        Text(
            text = activeAccount?.let {
                "Creating and sending as ${it.displayName}  @${it.username}"
            } ?: "Select a Main or Alt account first.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onCreateGroup,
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
            EmptySectionCard(
                title = "No group chats yet",
                description = "Create a group to start a conversation with multiple accounts."
            )
        } else {
            groups.forEach { group ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SocialAvatar(
                        displayName = group.title,
                        accountId = group.createdByAccountId,
                        size = 46.dp
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            text = "Group conversation · ${
                                DateFormat.getDateTimeInstance(
                                    DateFormat.SHORT,
                                    DateFormat.SHORT
                                ).format(Date(group.updatedAt))
                            }",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onOpenGroup(group.id)
                        }
                    ) {
                        Text("Open")
                    }
                }

                GroupHairline()
            }
        }
    }
}

@Composable
private fun CreateGroupContent(
    activeAccount: com.socialsim.app.data.entity.AccountEntity?,
    availableAccounts: List<com.socialsim.app.data.entity.AccountEntity>,
    groupName: String,
    selectedAccountIds: Set<String>,
    statusMessage: String,
    onGroupNameChange: (String) -> Unit,
    onAccountSelectionChange: (String, Boolean) -> Unit,
    onCancel: () -> Unit,
    onCreate: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Create a group",
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedButton(onClick = onCancel) {
                Text("Cancel")
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SocialAvatar(
                displayName = activeAccount?.displayName ?: "You",
                accountId = activeAccount?.id,
                size = 40.dp
            )

            Column {
                Text(
                    text = activeAccount?.displayName ?: "No active account",
                    style = MaterialTheme.typography.titleSmall
                )

                Text(
                    text = activeAccount?.let { "@${it.username}" } ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedTextField(
            value = groupName,
            onValueChange = onGroupNameChange,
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
            text = "Select at least two other accounts. AI accounts can join groups, but they cannot send messages as your active identity.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (availableAccounts.isEmpty()) {
            Text("There are no other active accounts to invite.")
        } else {
            availableAccounts.forEach { account ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Checkbox(
                        checked = account.id in selectedAccountIds,
                        onCheckedChange = { checked ->
                            onAccountSelectionChange(account.id, checked)
                        }
                    )

                    SocialAvatar(
                        displayName = account.displayName,
                        accountId = account.id,
                        size = 40.dp
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = account.displayName,
                            style = MaterialTheme.typography.titleSmall
                        )

                        Text(
                            text = "@${account.username} · ${account.accountType}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                GroupHairline()
            }
        }

        Text(
            text = "${selectedAccountIds.size} invited · ${selectedAccountIds.size + 1} total members",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onCreate,
            enabled = groupName.isNotBlank() &&
                selectedAccountIds.size >= 2 &&
                activeAccount != null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Create group")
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

@Composable
private fun GroupConversationContent(
    groupTitle: String,
    groupCreatorAccountId: String?,
    activeAccountId: String?,
    participants: List<com.socialsim.app.data.entity.AccountEntity>,
    messages: List<com.socialsim.app.data.repository.GroupMessageWithSender>,
    activeAccount: com.socialsim.app.data.entity.AccountEntity?,
    messageText: String,
    statusMessage: String,
    onMessageTextChange: (String) -> Unit,
    onBack: () -> Unit,
    onSend: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        /*
         * Chat header: back navigation is placed first,
         * matching the direct-message conversation header.
         */
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onBack
            ) {
                Text("‹")
            }

            SocialAvatar(
                displayName = groupTitle,
                accountId = groupCreatorAccountId,
                size = 42.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = groupTitle,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1
                )

                Text(
                    text = "${participants.size} members",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        GroupHairline()

        /*
         * Only the conversation history scrolls.
         * The composer remains anchored beneath it.
         */
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Group members",
                style = MaterialTheme.typography.titleMedium
            )

            participants.forEach { account ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SocialAvatar(
                        displayName = account.displayName,
                        accountId = account.id,
                        size = 34.dp
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = account.displayName,
                            style = MaterialTheme.typography.labelLarge
                        )

                        Text(
                            text = "@${account.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            GroupHairline()

            Text(
                text = "Conversation",
                style = MaterialTheme.typography.titleMedium
            )

            if (messages.isEmpty()) {
                EmptySectionCard(
                    title = "No messages yet",
                    description = "Start the group conversation below."
                )
            } else {
                messages.forEach { item ->
                    val own = item.message.senderAccountId == activeAccountId

                    val sender = item.sender
                        ?: if (own) activeAccount else null

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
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
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = sender?.displayName
                                        ?: if (own) "You" else "Unknown account",
                                    style = MaterialTheme.typography.labelLarge
                                )

                                Text(
                                    text = sender?.let { "@${it.username}" }
                                        ?: if (own) "@you" else "@unknown",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                text = DateFormat.getTimeInstance(
                                    DateFormat.SHORT
                                ).format(Date(item.message.sentAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Text(
                                text = item.message.content,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }

                    GroupHairline()
                }
            }
        }

        /*
         * Keyboard-safe, fixed composer.
         * imePadding on the screen root moves this whole area
         * above the Android keyboard.
         */
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                ),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (statusMessage.isNotBlank()) {
                Text(
                    text = statusMessage,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = onMessageTextChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text("Write a group message")
                    },
                    minLines = 1,
                    maxLines = 4
                )

                Button(
                    onClick = onSend,
                    enabled = messageText.isNotBlank() &&
                        activeAccountId != null
                ) {
                    Text("Send")
                }
            }
        }
    }
}

@Composable
private fun GroupHairline() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}
