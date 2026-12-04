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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
    val activeAccountId by activeIdentityStore.activeAccountId.collectAsState(initial = null)
    val activeAccounts by repository.observeActiveAccounts().collectAsState(initial = emptyList())
    val activeAccount = activeAccounts.firstOrNull { it.id == activeAccountId }
    val availableAccounts = activeAccounts.filter { it.id != activeAccountId }

    val groupsFlow = remember(activeAccountId) {
        if (activeAccountId != null) repository.observeGroups(activeAccountId!!)
        else flowOf(emptyList())
    }
    val groups by groupsFlow.collectAsState(initial = emptyList())

    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var selectedAccountIds by remember { mutableStateOf(setOf<String>()) }
    var messageText by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }

    val selectedGroup = groups.firstOrNull { it.id == selectedGroupId }
    val messagesFlow = remember(selectedGroupId) {
        if (selectedGroupId != null) repository.observeGroupMessages(selectedGroupId!!)
        else flowOf(emptyList())
    }
    val messages by messagesFlow.collectAsState(initial = emptyList())
    val participantsFlow = remember(selectedGroupId) {
        if (selectedGroupId != null) repository.observeGroupParticipants(selectedGroupId!!)
        else flowOf(emptyList())
    }
    val participants by participantsFlow.collectAsState(initial = emptyList())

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
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectedGroupId == null && !showCreateGroup) {
            Text("Group Chats", style = MaterialTheme.typography.headlineMedium)
            Text(
                activeAccount?.let { "Creating and sending as ${it.displayName}  @${it.username}" }
                    ?: "Select a Main or Alt account first.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
            ) { Text("Create group chat") }

            Text("Your groups", style = MaterialTheme.typography.titleLarge)
            if (groups.isEmpty()) {
                EmptySectionCard(
                    title = "No group chats yet",
                    description = "Create a group to start a conversation with multiple accounts."
                )
            } else {
                groups.forEach { group ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SocialAvatar(displayName = group.title, accountId = group.createdByAccountId, size = 46.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(group.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Group conversation · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(group.updatedAt))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = {
                            selectedGroupId = group.id
                            statusMessage = ""
                        }) { Text("Open") }
                    }
                    GroupHairline()
                }
            }
        } else if (showCreateGroup) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Create a group", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = {
                    showCreateGroup = false
                    selectedAccountIds = emptySet()
                    statusMessage = ""
                }) { Text("Cancel") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SocialAvatar(displayName = activeAccount?.displayName ?: "You", accountId = activeAccount?.id, size = 40.dp)
                Column {
                    Text(activeAccount?.displayName ?: "No active account", style = MaterialTheme.typography.titleSmall)
                    Text(activeAccount?.let { "@${it.username}" } ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it; statusMessage = "" },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Group name") },
                singleLine = true
            )
            Text("Invite accounts", style = MaterialTheme.typography.titleMedium)
            Text(
                "Select at least two other accounts. AI accounts can join groups, but they cannot send messages as your active identity.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (availableAccounts.isEmpty()) {
                Text("There are no other active accounts to invite.")
            } else {
                availableAccounts.forEach { account ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(
                            checked = account.id in selectedAccountIds,
                            onCheckedChange = { checked ->
                                selectedAccountIds = if (checked) selectedAccountIds + account.id else selectedAccountIds - account.id
                                statusMessage = ""
                            }
                        )
                        SocialAvatar(displayName = account.displayName, accountId = account.id, size = 40.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(account.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "@${account.username} · ${account.accountType}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    GroupHairline()
                }
            }
            Text("${selectedAccountIds.size} invited · ${selectedAccountIds.size + 1} total members", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                onClick = {
                    val creatorId = activeAccountId
                    if (creatorId != null) {
                        scope.launch {
                            try {
                                selectedGroupId = repository.createGroupChat(
                                    creatorAccountId = creatorId,
                                    groupName = groupName,
                                    invitedAccountIds = selectedAccountIds.toList()
                                )
                                showCreateGroup = false
                                groupName = ""
                                selectedAccountIds = emptySet()
                                statusMessage = ""
                            } catch (exception: Exception) {
                                statusMessage = exception.message ?: "Could not create the group."
                            }
                        }
                    }
                },
                enabled = groupName.isNotBlank() && selectedAccountIds.size >= 2 && activeAccountId != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Create group") }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SocialAvatar(displayName = selectedGroup?.title ?: "Group", accountId = selectedGroup?.createdByAccountId, size = 46.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(selectedGroup?.title ?: "Group chat", style = MaterialTheme.typography.titleLarge)
                    Text("${participants.size} members", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = {
                    selectedGroupId = null
                    messageText = ""
                    statusMessage = ""
                }) { Text("Back") }
            }
            GroupHairline()
            Text("Group members", style = MaterialTheme.typography.titleMedium)
            participants.forEach { account ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SocialAvatar(displayName = account.displayName, accountId = account.id, size = 34.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(account.displayName, style = MaterialTheme.typography.labelLarge)
                        Text("@${account.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            GroupHairline()
            Text("Conversation", style = MaterialTheme.typography.titleMedium)
            if (messages.isEmpty()) {
                EmptySectionCard(
                    title = "No messages yet",
                    description = "Start the group conversation below."
                )
            } else {
                messages.forEach { item ->
                    val own = item.message.senderAccountId == activeAccountId
                    val sender = item.sender ?: if (own) activeAccount else null
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        SocialAvatar(
                            displayName = sender?.displayName ?: if (own) "You" else "Unknown",
                            accountId = sender?.id,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(sender?.displayName ?: if (own) "You" else "Unknown account", style = MaterialTheme.typography.labelLarge)
                                Text(sender?.let { "@${it.username}" } ?: if (own) "@you" else "@unknown", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "· ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.message.sentAt))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(item.message.content, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    GroupHairline()
                }
            }
            OutlinedTextField(
                value = messageText,
                onValueChange = { messageText = it; statusMessage = "" },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Write a group message") },
                minLines = 2,
                maxLines = 5
            )
            Button(
                onClick = {
                    val accountId = activeAccountId
                    val conversationId = selectedGroupId
                    if (accountId != null && conversationId != null) {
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
                                statusMessage = exception.message ?: "Could not send this message."
                            }
                        }
                    }
                },
                enabled = messageText.isNotBlank() && activeAccountId != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Send message") }
        }

        if (statusMessage.isNotBlank()) {
            Text(statusMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(modifier = Modifier.height(12.dp))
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
