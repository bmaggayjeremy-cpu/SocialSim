package com.socialsim.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.DirectMessageReactionRepository
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.GroupChatRepository
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.CharacterPresenceIndicator
import com.socialsim.app.ui.components.DirectMessageBubble
import com.socialsim.app.ui.components.DirectMessageDateSeparator
import com.socialsim.app.ui.components.UnreadCountBadge
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.Calendar

private val MessagesDividerColor = Color(0xFF2F3336)
private val MessagesInputSurface = Color(0xFF16181C)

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

    LaunchedEffect(initialRecipientAccountId) {
        if (!initialRecipientAccountId.isNullOrBlank()) {
            selectedSection = "DIRECT"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val presenceStore = remember(context) {
        CharacterPresenceStore(context.applicationContext)
    }

    val reactionRepository = remember(database) {
        DirectMessageReactionRepository(database)
    }

    val unreadCountRepository = remember(database, context) {
        UnreadCountRepository(
            database = database,
            context = context.applicationContext
        )
    }

    val activeAccountId by activeIdentityStore.activeAccountId.collectAsState(
        initial = null
    )

    /*
     * Read the real Room records so the selected identity is
     * validated against active Major Character links.
     *
     * NPC and unlinked AI accounts are deliberately excluded.
     */
    val accounts by database.accountDao()
        .getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characterLinks by database.characterAccountLinkDao()
        .observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characters by database.characterDao()
        .getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val majorCharacterAccountIds = remember(
        characterLinks,
        characters
    ) {
        val charactersById = characters.associateBy {
            it.id
        }

        characterLinks.mapNotNull { link ->
            val character = charactersById[link.characterId]

            if (
                character != null &&
                character.isActive &&
                character.isMajorCharacter
            ) {
                link.accountId
            } else {
                null
            }
        }.toSet()
    }

    /*
     * MAIN and ALT are selectable through the existing identity
     * store helper. AI accounts are selectable only when their
     * account IDs are in the verified Major Character set above.
     */
    val activeAccount = accounts.firstOrNull { account ->
        account.id == activeAccountId &&
            activeIdentityStore.isSelectableIdentity(
                account = account,
                majorCharacterAccountIds = majorCharacterAccountIds
            )
    }

    val selectedAccountId = activeAccount?.id

    val activeAccounts by repository.observeActiveAccounts().collectAsState(
        initial = emptyList()
    )

    val recipients = activeAccounts.filter {
        it.id != selectedAccountId && it.isActive
    }

    val conversationsFlow = remember(selectedAccountId) {
        if (!selectedAccountId.isNullOrBlank()) {
            repository.observeConversations(selectedAccountId)
        } else {
            flowOf(emptyList())
        }
    }

    val conversations by conversationsFlow.collectAsState(
        initial = emptyList()
    )

    val unreadConversationsFlow = remember(
        selectedAccountId,
        unreadCountRepository
    ) {
        if (!selectedAccountId.isNullOrBlank()) {
            unreadCountRepository.observeUnreadConversations(
                selectedAccountId
            )
        } else {
            flowOf(emptyList())
        }
    }

    val unreadConversations by unreadConversationsFlow.collectAsState(
        initial = emptyList()
    )

    val unreadByConversation = remember(unreadConversations) {
        unreadConversations.associate {
            it.conversationId to it.unreadCount
        }
    }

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

    val otherAccount = selectedConversation?.otherAccount

    val isAIConversation = otherAccount
        ?.accountType
        ?.trim()
        ?.equals("AI", ignoreCase = true) == true

    /*
     * Message observation is always scoped to the selected
     * identity's account ID. Switching identities therefore
     * cannot expose another identity's conversation stream.
     */
    val messagesFlow = remember(
        selectedConversationId,
        selectedAccountId
    ) {
        val conversationId = selectedConversationId
        val accountId = selectedAccountId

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
     * Reaction records are stored in the existing direct_messages
     * table. They are used by message bubbles but are not displayed
     * as ordinary messages.
     */
    val displayMessages = remember(messages) {
        messages.filterNot {
            it.message.messageType.equals(
                "REACTION",
                ignoreCase = true
            )
        }
    }

    /*
     * Clear conversation state whenever the active identity changes.
     */
    LaunchedEffect(selectedAccountId) {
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
     * Mark only the selected identity's conversation as read.
     */
    LaunchedEffect(selectedConversationId, selectedAccountId) {
        val conversationId = selectedConversationId
        val accountId = selectedAccountId

        if (
            !conversationId.isNullOrBlank() &&
            !accountId.isNullOrBlank()
        ) {
            unreadCountRepository.markConversationRead(
                conversationId = conversationId,
                accountId = accountId
            )
        }
    }

    /*
     * Open a conversation requested by a Profile Message action.
     * The currently selected validated identity remains the sender.
     */
    LaunchedEffect(
        initialRecipientAccountId,
        selectedAccountId
    ) {
        val recipientId = initialRecipientAccountId
        val senderId = selectedAccountId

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
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White
            )

            Text(
                activeAccount?.let {
                    "Sending as ${it.displayName}  @${it.username}"
                } ?: "Select a valid active identity to send messages.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (activeAccount == null) {
                EmptySectionCard(
                    title = "No active identity",
                    description = "Choose your Main, Alt, or an eligible Major Character account from the account drawer."
                )
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MessagesInputSurface
                    ),
                    border = BorderStroke(
                        1.dp,
                        MessagesDividerColor
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "New message",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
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
                                val sender = activeAccount

                                if (sender != null) {
                                    scope.launch {
                                        try {
                                            selectedConversationId =
                                                repository.openOrCreateDirectConversation(
                                                    senderAccountId = sender.id,
                                                    recipientAccountId = selectedRecipientId
                                                )

                                            statusMessage = ""
                                        } catch (exception: Exception) {
                                            statusMessage =
                                                exception.message
                                                    ?: "Could not open this conversation."
                                        }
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
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )

            if (conversations.isEmpty()) {
                EmptySectionCard(
                    title = "No direct conversations yet",
                    description = "Choose an account above to start a conversation."
                )
            } else {
                conversations.forEach { item ->
                    val account = item.otherAccount
                    val unreadCount = unreadByConversation[
                        item.conversation.id
                    ] ?: 0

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
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )

                            Text(
                                account?.let {
                                    "@${it.username}"
                                } ?: "Account unavailable",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (account != null) {
                                AccountPresenceControls(
                                    account = account,
                                    database = database,
                                    presenceStore = presenceStore,
                                    showWakeUp = true
                                )
                            }
                        }

                        UnreadCountBadge(count = unreadCount)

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
            /*
             * Conversation header.
             * Presence and Wake Up remain available for eligible AI accounts.
             */
            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            otherAccount?.id?.let(onOpenProfile)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    SocialAvatar(
                        displayName = otherAccount?.displayName
                            ?: "Conversation",
                        accountId = otherAccount?.id,
                        size = 48.dp
                    )

                    Text(
                        otherAccount?.displayName
                            ?: "Direct conversation",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )

                    Text(
                        otherAccount?.let {
                            "@${it.username}"
                        } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (otherAccount != null) {
                        AccountPresenceControls(
                            account = otherAccount,
                            database = database,
                            presenceStore = presenceStore,
                            showWakeUp = true
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        selectedConversationId = null
                        messageText = ""
                        invitationActivity = ""
                        invitationLocation = ""
                        showInvitationForm = false
                        statusMessage = ""
                    },
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Text("Back")
                }
            }

            MessagesHairline()

            if (displayMessages.isEmpty()) {
                EmptySectionCard(
                    title = "This conversation is empty",
                    description = "Send the first message below."
                )
            } else {
                var previousDateKey: String? = null

                displayMessages.forEach { item ->
                    val message = item.message
                    val currentDateKey = messageDateKey(message.sentAt)

                    if (currentDateKey != previousDateKey) {
                        DirectMessageDateSeparator(
                            timestamp = message.sentAt
                        )
                        previousDateKey = currentDateKey
                    }

                    val own =
                        message.senderAccountId == selectedAccountId

                    val sender = item.sender ?: if (own) {
                        activeAccount
                    } else {
                        null
                    }

                    if (!own) {
                        Text(
                            text = sender?.let {
                                "${it.displayName}  @${it.username}"
                            } ?: "Unknown account",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    sender?.id?.let(onOpenProfile)
                                }
                                .padding(
                                    start = 4.dp,
                                    bottom = 2.dp
                                ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DirectMessageBubble(
                        item = item,
                        own = own,
                        allMessages = messages,
                        activeAccountId = selectedAccountId,
                        onToggleReaction = { targetMessageId, emoji ->
                            val conversationId = selectedConversationId
                            val accountId = selectedAccountId

                            if (
                                !conversationId.isNullOrBlank() &&
                                !accountId.isNullOrBlank()
                            ) {
                                scope.launch {
                                    try {
                                        reactionRepository.toggleReaction(
                                            conversationId = conversationId,
                                            targetMessageId = targetMessageId,
                                            reactingAccountId = accountId,
                                            emoji = emoji
                                        )

                                        statusMessage = ""
                                    } catch (exception: Exception) {
                                        statusMessage = exception.message
                                            ?: "Could not update this reaction."
                                    }
                                }
                            }
                        }
                    )

                    Spacer(
                        modifier = Modifier.height(5.dp)
                    )
                }
            }

            Spacer(
                modifier = Modifier.height(4.dp)
            )

            /*
             * Event invitations remain available for AI conversations.
             */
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
                            containerColor = MessagesInputSurface
                        ),
                        border = BorderStroke(
                            1.dp,
                            MessagesDividerColor
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Event invitation",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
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
                                    val accountId = selectedAccountId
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
                                    selectedAccountId != null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Send invitation")
                            }
                        }
                    }
                }
            }

            /*
             * Compact message composer.
             */
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MessagesInputSurface,
                        RoundedCornerShape(28.dp)
                    )
                    .padding(
                        horizontal = 10.dp,
                        vertical = 5.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = {
                        messageText = it
                        statusMessage = ""
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text("Start a message")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp)
                )

                Button(
                    onClick = {
                        val accountId = selectedAccountId
                        val conversationId = selectedConversationId
                        val content = messageText.trim()

                        if (
                            !accountId.isNullOrBlank() &&
                            !conversationId.isNullOrBlank() &&
                            content.isNotBlank()
                        ) {
                            scope.launch {
                                try {
                                    repository.sendTextMessage(
                                        conversationId = conversationId,
                                        senderAccountId = accountId,
                                        content = content
                                    )

                                    messageText = ""
                                    statusMessage = ""
                                } catch (exception: Exception) {
                                    statusMessage =
                                        exception.message
                                            ?: "Could not send this message."
                                }
                            }
                        }
                    },
                    enabled = messageText.isNotBlank() &&
                        selectedAccountId != null
                ) {
                    Text("Send")
                }
            }
        }

        if (statusMessage.isNotBlank()) {
            Text(
                statusMessage,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(
            modifier = Modifier.height(12.dp)
        )
    }
}

/**
 * Presence is deliberately restricted to accounts that:
 * 1. Have accountType AI.
 * 2. Have a character-account link.
 * 3. Link to an active character.
 *
 * MAIN and ALT accounts never enter the presence flow.
 */
@Composable
private fun AccountPresenceControls(
    account: AccountEntity,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore,
    showWakeUp: Boolean
) {
    var linkedCharacterId by remember(account.id) {
        mutableStateOf<String?>(null)
    }

    var presence by remember(account.id) {
        mutableStateOf<CharacterPresence?>(null)
    }

    var wakeUpError by remember(account.id) {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    LaunchedEffect(account.id, account.accountType, account.isActive) {
        linkedCharacterId = null
        presence = null
        wakeUpError = null

        if (
            !account.isActive ||
            !account.accountType.trim().equals(
                "AI",
                ignoreCase = true
            )
        ) {
            return@LaunchedEffect
        }

        val characterId = try {
            val link = database.characterAccountLinkDao()
                .getByAccountId(account.id)

            val character = link?.let {
                database.characterDao().getById(it.characterId)
            }

            character?.takeIf { it.isActive }?.id
        } catch (_: Exception) {
            null
        }

        if (characterId.isNullOrBlank()) {
            return@LaunchedEffect
        }

        linkedCharacterId = characterId

        presenceStore.observePresence(characterId).collect {
            presence = it
        }
    }

    val currentPresence = presence
    val characterId = linkedCharacterId

    if (currentPresence != null && characterId != null) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.Start
        ) {
            CharacterPresenceIndicator(
                presence = currentPresence,
                showLabel = true,
                indicatorSize = 9.dp
            )

            if (
                showWakeUp &&
                currentPresence == CharacterPresence.OFFLINE
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            try {
                                wakeUpError = null
                                presenceStore.wakeUp(characterId)
                            } catch (exception: Exception) {
                                wakeUpError = exception.message
                                    ?: "Could not wake this character."
                            }
                        }
                    }
                ) {
                    Text("Wake Up")
                }

                if (wakeUpError != null) {
                    Text(
                        text = wakeUpError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

private fun messageDateKey(timestamp: Long): String {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = timestamp
    }

    return "${calendar.get(Calendar.YEAR)}-" +
        "${calendar.get(Calendar.MONTH)}-" +
        "${calendar.get(Calendar.DAY_OF_MONTH)}"
}

@Composable
private fun MessagesHairline() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MessagesDividerColor)
    )
}
