package com.socialsim.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.ai.AIModelReadiness
import com.socialsim.app.ai.autonomy.LiveAutonomyRuntime
import com.socialsim.app.ai.model.ModelAssignmentStore
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.model.CharacterPresence
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.CharacterPresenceStore
import com.socialsim.app.data.repository.DirectMessageReactionRepository
import com.socialsim.app.data.repository.DirectMessageRepository
import com.socialsim.app.data.repository.DirectMessageTypingStore
import com.socialsim.app.data.repository.GroupChatRepository
import com.socialsim.app.data.repository.UnreadCountRepository
import com.socialsim.app.ui.components.CharacterPresenceIndicator
import com.socialsim.app.ui.components.DirectMessageBubble
import com.socialsim.app.ui.components.DirectMessageDateSeparator
import com.socialsim.app.ui.components.UnreadCountBadge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.Calendar

private val MessagesDividerColor = Color(0xFF2F3336)
private val MessagesInputSurface = Color(0xFF16181C)
private val MessagesAccentBlue = Color(0xFF1D9BF0)
private val MessagesSecondaryText = Color(0xFF8B98A5)

@Composable
fun MessagesScreen(
    repository: DirectMessageRepository,
    groupChatRepository: GroupChatRepository,
    activeIdentityStore: ActiveIdentityStore,
    initialRecipientAccountId: String? = null,
    onRecipientHandled: () -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    showInvitationForm: Boolean = false,
    onInvitationFormChange: (Boolean) -> Unit = {},
    onConversationVisibilityChanged: (Boolean) -> Unit = {}
) {
    var selectedSection by remember { mutableStateOf("DIRECT") }
    var isDirectConversationOpen by remember { mutableStateOf(false) }

    LaunchedEffect(initialRecipientAccountId) {
        if (!initialRecipientAccountId.isNullOrBlank()) {
            selectedSection = "DIRECT"
        }
    }

    LaunchedEffect(isDirectConversationOpen) {
        onConversationVisibilityChanged(isDirectConversationOpen)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Keep the section switcher on the inbox screen only.
        // An open DM gets its own compact conversation header.
        if (!isDirectConversationOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MessagesSectionTab(
                    title = "Messages",
                    selected = selectedSection == "DIRECT",
                    onClick = {
                        selectedSection = "DIRECT"
                        isDirectConversationOpen = false
                    }
                )
                MessagesSectionTab(
                    title = "Groups",
                    selected = selectedSection == "GROUPS",
                    onClick = {
                        selectedSection = "GROUPS"
                        isDirectConversationOpen = false
                    }
                )
            }
            MessagesHairline()
        }

        when (selectedSection) {
            "GROUPS" -> GroupChatScreen(
                repository = groupChatRepository,
                activeIdentityStore = activeIdentityStore,
                onConversationVisibilityChanged = {
                    isDirectConversationOpen = it
                }
            )

            else -> DirectMessagesContent(
                repository = repository,
                activeIdentityStore = activeIdentityStore,
                initialRecipientAccountId = initialRecipientAccountId,
                onRecipientHandled = onRecipientHandled,
                onOpenProfile = onOpenProfile,
                showInvitationForm = showInvitationForm,
                onInvitationFormChange = onInvitationFormChange,
                onConversationVisibilityChanged = {
                    isDirectConversationOpen = it
                }
            )
        }
    }
}

@Composable
private fun MessagesSectionTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            color = if (selected) Color.White else MessagesSecondaryText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )

        Box(
            modifier = Modifier
                .widthForMessagesTab()
                .height(3.dp)
                .background(
                    color = if (selected) MessagesAccentBlue else Color.Transparent,
                    shape = RoundedCornerShape(3.dp)
                )
        )
    }
}

private fun Modifier.widthForMessagesTab(): Modifier =
    this.then(Modifier.fillMaxWidth())

@Composable
private fun DirectMessagesContent(
    repository: DirectMessageRepository,
    activeIdentityStore: ActiveIdentityStore,
    initialRecipientAccountId: String?,
    onRecipientHandled: () -> Unit,
    onOpenProfile: (String) -> Unit,
    showInvitationForm: Boolean,
    onInvitationFormChange: (Boolean) -> Unit,
    onConversationVisibilityChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }
    val presenceStore = remember(context) {
        CharacterPresenceStore(context.applicationContext)
    }
    val modelAssignmentStore = remember(context) {
        ModelAssignmentStore(context.applicationContext)
    }
    val typingStore = remember(context) {
        DirectMessageTypingStore(context.applicationContext)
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

    val accounts by database.accountDao()
        .getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characterLinks by database.characterAccountLinkDao()
        .observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characters by database.characterDao()
        .getAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var aiReadinessByAccount by remember {
        mutableStateOf<Map<String, AIModelReadiness>>(emptyMap())
    }

    LaunchedEffect(accounts, characterLinks, characters) {
        val charactersById = characters.associateBy { it.id }
        val updatedReadiness = mutableMapOf<String, AIModelReadiness>()

        accounts.filter {
            it.isActive && it.accountType.equals("AI", ignoreCase = true)
        }.forEach { aiAccount ->
            val linkedCharacter = characterLinks
                .firstOrNull { it.accountId == aiAccount.id }
                ?.let { charactersById[it.characterId] }
                ?.takeIf { it.isActive }

            updatedReadiness[aiAccount.id] = if (linkedCharacter == null) {
                AIModelReadiness.NotConnected(
                    role = com.socialsim.app.ai.model.ModelRole.NPC_SOCIAL,
                    reason = "This AI account is not linked to an active character."
                )
            } else {
                try {
                    AIModelReadiness.inspectCharacter(
                        context = context.applicationContext,
                        assignmentStore = modelAssignmentStore,
                        character = linkedCharacter
                    )
                } catch (exception: Exception) {
                    AIModelReadiness.NotConnected(
                        role = if (linkedCharacter.isMajorCharacter) {
                            com.socialsim.app.ai.model.ModelRole.MAJOR_SOCIAL
                        } else {
                            com.socialsim.app.ai.model.ModelRole.NPC_SOCIAL
                        },
                        reason = exception.message
                            ?: "Could not verify this account's AI model."
                    )
                }
            }
        }

        aiReadinessByAccount = updatedReadiness
    }

    val majorCharacterAccountIds = remember(characterLinks, characters) {
        val charactersById = characters.associateBy { it.id }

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

    val activeAccount = accounts.firstOrNull { account ->
        account.id == activeAccountId &&
            activeIdentityStore.isSelectableIdentity(
                account = account,
                majorCharacterAccountIds = majorCharacterAccountIds
            )
    }

    val selectedAccountId = activeAccount?.id

    val activeAccounts by repository.observeActiveAccounts()
        .collectAsState(initial = emptyList())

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
            unreadCountRepository.observeUnreadConversations(selectedAccountId)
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

    var selectedConversationId by remember { mutableStateOf<String?>(null) }
    var selectedRecipientId by remember { mutableStateOf("") }
    var recipientMenuExpanded by remember { mutableStateOf(false) }
    var showNewMessage by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var messageText by remember { mutableStateOf("") }
    var invitationActivity by remember { mutableStateOf("") }
    var invitationLocation by remember { mutableStateOf("") }
    var isSendingInvitation by remember { mutableStateOf(false) }
    var showSuggestedSection by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf("") }

    val selectedConversation = conversations.firstOrNull {
        it.conversation.id == selectedConversationId
    }
    val otherAccount = selectedConversation?.otherAccount

    val isAIConversation = otherAccount
        ?.accountType
        ?.trim()
        ?.equals("AI", ignoreCase = true) == true

    val messagesFlow = remember(selectedConversationId, selectedAccountId) {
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

    val messages by messagesFlow.collectAsState(initial = emptyList())

    val displayMessages = remember(messages) {
        messages.filterNot {
            it.message.messageType.equals("REACTION", ignoreCase = true)
        }
    }

    val participantsFlow = remember(selectedConversationId) {
        val conversationId = selectedConversationId
        if (!conversationId.isNullOrBlank()) {
            database.conversationParticipantDao()
                .getParticipants(conversationId)
        } else {
            flowOf(emptyList())
        }
    }

    val participants by participantsFlow.collectAsState(initial = emptyList())

    val recipientLastReadAt = remember(participants, selectedAccountId) {
        participants.firstOrNull {
            it.accountId != selectedAccountId
        }?.lastReadAt
    }

    val typingFlow = remember(selectedConversationId, otherAccount?.id) {
        val conversationId = selectedConversationId
        val recipientId = otherAccount?.id

        if (
            !conversationId.isNullOrBlank() &&
            !recipientId.isNullOrBlank()
        ) {
            typingStore.observeTyping(
                conversationId = conversationId,
                accountId = recipientId
            )
        } else {
            flowOf(false)
        }
    }

    val recipientIsTyping by typingFlow.collectAsState(initial = false)

    val replyStatusFlow = remember(selectedConversationId, otherAccount?.id) {
        val conversationId = selectedConversationId
        val recipientId = otherAccount?.id
        if (!conversationId.isNullOrBlank() && !recipientId.isNullOrBlank()) {
            typingStore.observeStatus(conversationId, recipientId)
        } else {
            flowOf(null)
        }
    }
    val recipientReplyStatus by replyStatusFlow.collectAsState(initial = null)

    LaunchedEffect(recipientIsTyping, selectedConversationId, otherAccount?.id) {
        if (recipientIsTyping) {
            delay(36_000L)
            typingStore.cleanExpiredEntries()
        }
    }

    LaunchedEffect(recipientReplyStatus, selectedConversationId, otherAccount?.id) {
        if (!recipientReplyStatus.isNullOrBlank()) {
            delay(5 * 60_000L + 1_000L)
            typingStore.cleanExpiredEntries()
        }
    }

    LaunchedEffect(selectedConversationId) {
        onConversationVisibilityChanged(selectedConversationId != null)
    }

    LaunchedEffect(selectedAccountId) {
        selectedConversationId = null
        selectedRecipientId = ""
        recipientMenuExpanded = false
        showNewMessage = false
        messageText = ""
        invitationActivity = ""
        invitationLocation = ""
        onInvitationFormChange(false)
        statusMessage = ""
    }
    LaunchedEffect(
        selectedConversationId,
        selectedAccountId,
        messages.lastOrNull()?.message?.id
    ) {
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

    LaunchedEffect(initialRecipientAccountId, selectedAccountId) {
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
            showNewMessage = false
            messageText = ""
            invitationActivity = ""
            invitationLocation = ""
            onInvitationFormChange(false)
            statusMessage = ""
        } catch (exception: Exception) {
            selectedConversationId = null
            statusMessage = exception.message
                ?: "Could not open this direct conversation."
        } finally {
            onRecipientHandled()
        }
    }

    if (selectedConversationId == null) {
        val normalizedSearch = searchText.trim()

        val filteredConversations = conversations.filter { item ->
            val account = item.otherAccount
            normalizedSearch.isBlank() ||
                account?.displayName.orEmpty().contains(
                    normalizedSearch,
                    ignoreCase = true
                ) ||
                account?.username.orEmpty().contains(
                    normalizedSearch,
                    ignoreCase = true
                ) ||
                item.conversation.title.contains(
                    normalizedSearch,
                    ignoreCase = true
                )
        }

        val suggestedAccounts = recipients.filter { account ->
            normalizedSearch.isBlank() ||
                account.displayName.contains(normalizedSearch, ignoreCase = true) ||
                account.username.contains(normalizedSearch, ignoreCase = true)
        }.take(8)

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 0.dp,
                    bottom = 88.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Text(
                        text = activeAccount?.let {
                            "Sending as ${it.displayName}  @${it.username}"
                        } ?: "Select an active identity to send messages.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MessagesSecondaryText
                    )
                }

                item {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        placeholder = {
                            Text("Search people and conversations")
                        },
                        leadingIcon = {
                            Text(
                                "⌕",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MessagesSecondaryText
                            )
                        }
                    )
                }

                if (showNewMessage) {
                    item {
                        NewDirectMessageCard(
                            recipients = recipients,
                            selectedRecipientId = selectedRecipientId,
                            recipientMenuExpanded = recipientMenuExpanded,
                            onRecipientMenuExpandedChange = {
                                recipientMenuExpanded = it
                            },
                            onRecipientSelected = {
                                selectedRecipientId = it
                                recipientMenuExpanded = false
                            },
                            onCancel = {
                                showNewMessage = false
                                selectedRecipientId = ""
                                recipientMenuExpanded = false
                            },
                            onOpenConversation = {
                                val sender = activeAccount
                                if (
                                    sender != null &&
                                    selectedRecipientId.isNotBlank()
                                ) {
                                    scope.launch {
                                        try {
                                            selectedConversationId =
                                                repository.openOrCreateDirectConversation(
                                                    senderAccountId = sender.id,
                                                    recipientAccountId = selectedRecipientId
                                                )
                                            showNewMessage = false
                                            statusMessage = ""
                                        } catch (exception: Exception) {
                                            statusMessage = exception.message
                                                ?: "Could not open this conversation."
                                        }
                                    }
                                }
                            },
                            enabled = activeAccount != null
                        )
                    }
                }

                if (activeAccount == null) {
                    item {
                        EmptySectionCard(
                            title = "No active identity",
                            description = "Choose your Main, Alt, or an eligible Major Character account from the account drawer."
                        )
                    }
                }

                if (suggestedAccounts.isNotEmpty() && showSuggestedSection) {
                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Suggested",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    onClick = { showSuggestedSection = false },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Text(
                                        text = "×",
                                        color = MessagesSecondaryText,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                            }
                            Text(
                                text = "Start a conversation",
                                style = MaterialTheme.typography.bodySmall,
                                color = MessagesSecondaryText
                            )

                            Row(
                                modifier = Modifier.horizontalScroll(
                                    rememberScrollState()
                                ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                suggestedAccounts.forEach { account ->
                                    SuggestedAccountCard(
                                        account = account,
                                        onOpenProfile = {
                                            onOpenProfile(account.id)
                                        },
                                        onChat = {
                                            val sender = activeAccount
                                            if (sender != null) {
                                                scope.launch {
                                                    try {
                                                        selectedConversationId =
                                                            repository.openOrCreateDirectConversation(
                                                                senderAccountId = sender.id,
                                                                recipientAccountId = account.id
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
                                        enabled = activeAccount != null
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Your conversations",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (filteredConversations.isEmpty()) {
                    item {
                        EmptySectionCard(
                            title = if (normalizedSearch.isBlank()) {
                                "No conversations yet"
                            } else {
                                "No matching conversations"
                            },
                            description = if (normalizedSearch.isBlank()) {
                                "Use a Chat button above or the compose button to start a conversation."
                            } else {
                                "Try another name or username."
                            }
                        )
                    }
                } else {
                    items(
                        items = filteredConversations,
                        key = { it.conversation.id }
                    ) { item ->
                        val account = item.otherAccount
                        val unreadCount =
                            unreadByConversation[item.conversation.id] ?: 0

                        DirectConversationRow(
                            account = account,
                            unreadCount = unreadCount,
                            onOpenConversation = {
                                selectedConversationId = item.conversation.id
                                statusMessage = ""
                            },
                            onOpenProfile = {
                                account?.id?.let(onOpenProfile)
                            },
                            database = database,
                            presenceStore = presenceStore,
                            aiReadiness = account?.id?.let(aiReadinessByAccount::get)
                        )
                        MessagesHairline()
                    }
                }

                if (statusMessage.isNotBlank()) {
                    item {
                        Text(
                            text = statusMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // The compose action exists only in the inbox branch.
            // It is therefore absent from an open conversation.
            FloatingActionButton(
                onClick = {
                    showNewMessage = !showNewMessage
                    selectedRecipientId = ""
                    recipientMenuExpanded = false
                    statusMessage = ""
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp),
                containerColor = MessagesAccentBlue,
                contentColor = Color.White
            ) {
                Text(
                    text = if (showNewMessage) "×" else "✎",
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        }
    } else {
        val messageListState = rememberLazyListState()

        LaunchedEffect(displayMessages.size) {
            if (displayMessages.isNotEmpty()) {
                messageListState.animateScrollToItem(displayMessages.lastIndex)
            }
        }

        // Apply IME insets only to the active chat. The inbox/list must not
        // inherit keyboard padding, and the composer remains attached to
        // the bottom edge immediately above the keyboard.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(
                    onClick = {
                        selectedConversationId = null
                        messageText = ""
                        invitationActivity = ""
                        invitationLocation = ""
                        onInvitationFormChange(false)
                        statusMessage = ""
                    }
                ) {
                    Text(
                        text = "‹",
                        color = Color.White,
                        style = MaterialTheme.typography.headlineLarge
                    )
                }

                // SocialAvatar has no Modifier parameter.
                // The clickable Box preserves profile navigation.
                Box(
                    modifier = Modifier.clickable {
                        otherAccount?.id?.let(onOpenProfile)
                    }
                ) {
                    SocialAvatar(
                        displayName = otherAccount?.displayName ?: "Conversation",
                        accountId = otherAccount?.id,
                        size = 42.dp
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            otherAccount?.id?.let(onOpenProfile)
                        },
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = otherAccount?.displayName ?: "Direct conversation",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = otherAccount?.let { "@${it.username}" } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MessagesSecondaryText,
                        maxLines = 1
                    )

                    if (isAIConversation && otherAccount != null) {
                        AIAccountConnectionLabel(
                            readiness = aiReadinessByAccount[otherAccount.id]
                        )
                    }
                }

                if (otherAccount != null) {
                    AccountPresenceControls(
                        account = otherAccount,
                        database = database,
                        presenceStore = presenceStore,
                        showWakeUp = true
                    )
                }
            }

            MessagesHairline()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                state = messageListState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 14.dp,
                    vertical = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (displayMessages.isEmpty()) {
                    item {
                        EmptySectionCard(
                            title = "This conversation is empty",
                            description = "Send the first message below."
                        )
                    }
                } else {
                    var previousDateKey: String? = null

                    items(
                        items = displayMessages,
                        key = { it.message.id }
                    ) { item ->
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
                                    .padding(start = 4.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MessagesSecondaryText
                            )
                        }

                        val deliveryStatus = if (own) {
                            if (
                                recipientLastReadAt != null &&
                                recipientLastReadAt >= message.sentAt
                            ) {
                                "Seen"
                            } else {
                                "Delivered"
                            }
                        } else {
                            null
                        }

                        DirectMessageBubble(
                            item = item,
                            own = own,
                            allMessages = messages,
                            activeAccountId = selectedAccountId,
                            deliveryStatus = deliveryStatus,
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
                    }
                }

            }

            if (isAIConversation && showInvitationForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MessagesInputSurface)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "Close",
                            modifier = Modifier.clickable {
                                onInvitationFormChange(false)
                            },
                            color = MessagesAccentBlue,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                        Column(
                            modifier = Modifier.padding(
                                horizontal = 4.dp,
                                vertical = 8.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = invitationActivity,
                                onValueChange = {
                                    invitationActivity = it
                                    statusMessage = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Activity / scenario") },
                                placeholder = {
                                    Text("Example: Go on a cafe date")
                                },
                                minLines = 2,
                                maxLines = 3
                            )

                            OutlinedTextField(
                                value = invitationLocation,
                                onValueChange = {
                                    invitationLocation = it
                                    statusMessage = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Location") },
                                placeholder = {
                                    Text("Example: A cafe in the city")
                                },
                                singleLine = true
                            )

                            Button(
                                onClick = {
                                    if (isSendingInvitation) return@Button
                                    val accountId = selectedAccountId
                                    val conversationId = selectedConversationId

                                    if (
                                        !accountId.isNullOrBlank() &&
                                        !conversationId.isNullOrBlank()
                                    ) {
                                        isSendingInvitation = true
                                        val activity = invitationActivity
                                        val location = invitationLocation
                                        invitationActivity = ""
                                        invitationLocation = ""
                                        onInvitationFormChange(false)

                                        scope.launch {
                                            try {
                                                repository.sendEventInvitation(
                                                    conversationId = conversationId,
                                                    senderAccountId = accountId,
                                                    activityScenario = activity,
                                                    location = location
                                                )
                                                statusMessage = "Event invitation sent."
                                            } catch (exception: Exception) {
                                                statusMessage = exception.message
                                                    ?: "Could not send this invitation."
                                            } finally {
                                                isSendingInvitation = false
                                            }
                                        }
                                    }
                                },
                                enabled = invitationActivity.isNotBlank() &&
                                    invitationLocation.isNotBlank() &&
                                    selectedAccountId != null &&
                                    !isSendingInvitation,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (isSendingInvitation) "Sending..." else "Send invitation")
                            }
                        }
                }
            }

            if (recipientIsTyping || !recipientReplyStatus.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MessagesInputSurface)
                        .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = otherAccount?.displayName ?: "Character",
                        color = MessagesSecondaryText,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = if (recipientIsTyping) "Typing..." else recipientReplyStatus.orEmpty(),
                        color = when {
                            recipientIsTyping -> MessagesAccentBlue
                            recipientReplyStatus.orEmpty().contains("failed", ignoreCase = true) ||
                                recipientReplyStatus.orEmpty().contains("error", ignoreCase = true) ||
                                recipientReplyStatus.orEmpty().contains("timed out", ignoreCase = true) ||
                                recipientReplyStatus.orEmpty().contains("could not", ignoreCase = true) ||
                                recipientReplyStatus.orEmpty().contains("taking longer", ignoreCase = true) ||
                                recipientReplyStatus.orEmpty().contains("exceeded", ignoreCase = true) ->
                                MaterialTheme.colorScheme.error
                            else -> MessagesSecondaryText
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MessagesInputSurface,
                        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    placeholder = { Text("Start a message") },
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

                                    // Queue an immediate AI reply after the human message
                                    // has been committed. The runtime coalesces rapid triggers
                                    // per character and serializes model generation.
                                    val senderType = activeAccount
                                        ?.accountType
                                        ?.trim()
                                        ?.uppercase()
                                    val aiRecipientId = otherAccount
                                        ?.takeIf {
                                            it.accountType.equals("AI", ignoreCase = true)
                                        }
                                        ?.id

                                    if (
                                        (senderType == "MAIN" || senderType == "ALT") &&
                                        isAIConversation &&
                                        !aiRecipientId.isNullOrBlank()
                                    ) {
                                        LiveAutonomyRuntime.requestDmReply(
                                            conversationId = conversationId,
                                            humanAccountId = accountId,
                                            humanAccountType = senderType.orEmpty(),
                                            aiAccountId = aiRecipientId
                                        )
                                    }

                                    messageText = ""
                                    statusMessage = ""
                                } catch (exception: Exception) {
                                    statusMessage = exception.message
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

            if (statusMessage.isNotBlank()) {
                Text(
                    text = statusMessage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MessagesInputSurface)
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun NewDirectMessageCard(
    recipients: List<AccountEntity>,
    selectedRecipientId: String,
    recipientMenuExpanded: Boolean,
    onRecipientMenuExpandedChange: (Boolean) -> Unit,
    onRecipientSelected: (String) -> Unit,
    onCancel: () -> Unit,
    onOpenConversation: () -> Unit,
    enabled: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MessagesInputSurface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "New message",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Cancel",
                    modifier = Modifier.clickable(onClick = onCancel),
                    color = MessagesAccentBlue,
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Box {
                OutlinedButton(
                    onClick = {
                        onRecipientMenuExpandedChange(true)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled
                ) {
                    val recipient = recipients.firstOrNull {
                        it.id == selectedRecipientId
                    }
                    Text(
                        text = recipient?.let {
                            "${it.displayName}  @${it.username}"
                        } ?: "Choose a recipient"
                    )
                }

                DropdownMenu(
                    expanded = recipientMenuExpanded,
                    onDismissRequest = {
                        onRecipientMenuExpandedChange(false)
                    }
                ) {
                    recipients.forEach { account ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = account.displayName,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "@${account.username}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MessagesSecondaryText
                                    )
                                }
                            },
                            onClick = {
                                onRecipientSelected(account.id)
                            }
                        )
                    }
                }
            }

            Button(
                onClick = onOpenConversation,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled && selectedRecipientId.isNotBlank()
            ) {
                Text("Open conversation")
            }
        }
    }
}
@Composable
private fun SuggestedAccountCard(
    account: AccountEntity,
    onOpenProfile: () -> Unit,
    onChat: () -> Unit,
    enabled: Boolean
) {
    Card(
        modifier = Modifier.size(width = 150.dp, height = 190.dp),
        colors = CardDefaults.cardColors(containerColor = MessagesInputSurface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // SocialAvatar has no Modifier parameter; clickable Box handles taps.
            Box(
                modifier = Modifier.clickable(onClick = onOpenProfile)
            ) {
                SocialAvatar(
                    displayName = account.displayName,
                    accountId = account.id,
                    size = 58.dp
                )
            }

            Text(
                text = account.displayName,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(onClick = onOpenProfile)
            )

            Text(
                text = "@${account.username}",
                color = MessagesSecondaryText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = onChat,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Chat")
            }
        }
    }
}

@Composable
private fun DirectConversationRow(
    account: AccountEntity?,
    unreadCount: Int,
    onOpenConversation: () -> Unit,
    onOpenProfile: () -> Unit,
    database: AppDatabase,
    presenceStore: CharacterPresenceStore,
    aiReadiness: AIModelReadiness?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenConversation)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // SocialAvatar has no Modifier parameter; clickable Box handles taps.
        Box(
            modifier = Modifier.clickable(onClick = onOpenProfile)
        ) {
            SocialAvatar(
                displayName = account?.displayName ?: "Unknown account",
                accountId = account?.id,
                size = 50.dp
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenConversation),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = account?.displayName ?: "Direct conversation",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = account?.let { "@${it.username}" } ?: "Account unavailable",
                style = MaterialTheme.typography.bodySmall,
                color = MessagesSecondaryText,
                maxLines = 1
            )

            if (account?.accountType.equals("AI", ignoreCase = true)) {
                AIAccountConnectionLabel(readiness = aiReadiness)
            }

            if (account != null) {
                AccountPresenceControls(
                    account = account,
                    database = database,
                    presenceStore = presenceStore,
                    showWakeUp = false
                )
            }
        }

        if (unreadCount > 0) {
            UnreadCountBadge(count = unreadCount)
        }
    }
}

@Composable
private fun AIAccountConnectionLabel(
    readiness: AIModelReadiness?
) {
    val connected = readiness is AIModelReadiness.Ready
    val detail = (readiness as? AIModelReadiness.NotConnected)?.reason

    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = when (readiness) {
                is AIModelReadiness.Ready -> "Online"
                is AIModelReadiness.NotConnected -> "🫥 Not connected"
                null -> "Checking AI model..."
            },
            color = when (readiness) {
                is AIModelReadiness.Ready -> Color(0xFF2ECC71)
                is AIModelReadiness.NotConnected -> Color(0xFFFF8A80)
                null -> MessagesSecondaryText
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium
        )
        if (!connected && !detail.isNullOrBlank()) {
            Text(
                text = detail,
                color = MessagesSecondaryText,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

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
            !account.accountType.trim().equals("AI", ignoreCase = true)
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
                indicatorSize = 8.dp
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
