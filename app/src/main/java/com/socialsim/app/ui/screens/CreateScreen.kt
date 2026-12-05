package com.socialsim.app.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.PostMediaRepository
import com.socialsim.app.data.repository.PostRepository
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun CreateScreen(
    postRepository: PostRepository,
    activeIdentityStore: ActiveIdentityStore
) {
    val context = LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val postMediaRepository = remember(context, database) {
        PostMediaRepository(
            context = context.applicationContext,
            database = database
        )
    }

    val activeAccounts by postRepository.activeAccounts
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activeAccountIdValue by activeIdentityStore.activeAccountId
        .collectAsStateWithLifecycle(initialValue = null)

    val requestedAccountId = activeAccountIdValue.orEmpty()

    val characterLinks by database.characterAccountLinkDao()
        .observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val characters by postRepository.characters
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val majorCharacterAccountIds = remember(
        characterLinks,
        characters
    ) {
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

    val selectedAccount = remember(
        activeAccounts,
        requestedAccountId,
        majorCharacterAccountIds
    ) {
        activeAccounts.firstOrNull { account ->
            account.id == requestedAccountId &&
                activeIdentityStore.isSelectableIdentity(
                    account = account,
                    majorCharacterAccountIds = majorCharacterAccountIds
                )
        }
    }

    val selectedCharacter = remember(
        selectedAccount,
        characterLinks,
        characters
    ) {
        val account = selectedAccount ?: return@remember null

        if (!account.accountType.equals("AI", ignoreCase = true)) {
            return@remember null
        }

        val linkedCharacterId = characterLinks.firstOrNull {
            it.accountId == account.id
        }?.characterId ?: return@remember null

        characters.firstOrNull { character ->
            character.id == linkedCharacterId &&
                character.isActive &&
                character.isMajorCharacter
        }
    }

    /*
     * A selected AI identity is valid only when its linked
     * active Major Character is available as well.
     *
     * MAIN and ALT accounts do not need a character link.
     */
    val identityIsValid = when {
        selectedAccount == null -> false

        selectedAccount.accountType.equals(
            "AI",
            ignoreCase = true
        ) -> selectedCharacter != null

        else -> selectedAccount.accountType.equals(
            "MAIN",
            ignoreCase = true
        ) || selectedAccount.accountType.equals(
            "ALT",
            ignoreCase = true
        )
    }

    val selectedAccountId = if (identityIsValid) {
        selectedAccount?.id.orEmpty()
    } else {
        ""
    }

    val selectedCharacterId = if (
        identityIsValid &&
        selectedAccount?.accountType.equals("AI", ignoreCase = true)
    ) {
        selectedCharacter?.id
    } else {
        null
    }

    val identityDisplayName = selectedCharacter?.displayName
        ?: selectedAccount?.displayName
        ?: "No active identity"

    val identityUsername = selectedCharacter?.username
        ?: selectedAccount?.username
        ?: ""

    var content by remember {
        mutableStateOf("")
    }

    var selectedMediaUri by remember {
        mutableStateOf<Uri?>(null)
    }

    var selectedMediaType by remember {
        mutableStateOf<String?>(null)
    }

    var selectedMediaName by remember {
        mutableStateOf<String?>(null)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    var isSaving by remember {
        mutableStateOf(false)
    }

    val coroutineScope = rememberCoroutineScope()

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val mimeType = context.contentResolver
                .getType(uri)
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                .orEmpty()

            when {
                mimeType.startsWith("image/") -> {
                    selectedMediaUri = uri
                    selectedMediaType = "IMAGE"
                    selectedMediaName = getSelectedFileName(
                        context,
                        uri
                    )
                    statusMessage = null
                }

                mimeType.startsWith("video/") -> {
                    selectedMediaUri = uri
                    selectedMediaType = "VIDEO"
                    selectedMediaName = getSelectedFileName(
                        context,
                        uri
                    )
                    statusMessage = null
                }

                else -> {
                    statusMessage = "Please select an image or video."
                }
            }
        }
    }

    LaunchedEffect(selectedAccountId) {
        content = ""
        selectedMediaUri = null
        selectedMediaType = null
        selectedMediaName = null
        statusMessage = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Create",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = "Share something with your SocialSim world.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (identityIsValid && selectedAccount != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SocialAvatar(
                            displayName = identityDisplayName,
                            accountId = selectedAccount.id,
                            characterId = selectedCharacterId,
                            size = 46.dp
                        )

                        Spacer(modifier = Modifier.width(11.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Posting as $identityDisplayName",
                                style = MaterialTheme.typography.titleSmall
                            )

                            Text(
                                text = "@$identityUsername",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Text(
                                text = when {
                                    selectedCharacter != null ->
                                        "Major Character identity"

                                    selectedAccount.accountType.equals(
                                        "ALT",
                                        ignoreCase = true
                                    ) -> "Alt account"

                                    else -> "Main account"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                } else {
                    Text(
                        text = "No valid active identity",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        text = "Choose MAIN, ALT, or an active Major Character account from the account drawer before publishing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = content,
                    onValueChange = {
                        content = it
                        statusMessage = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp),
                    enabled = identityIsValid && !isSaving,
                    placeholder = {
                        Text("What's happening?")
                    },
                    minLines = 5,
                    maxLines = 8
                )

                OutlinedButton(
                    onClick = {
                        galleryPicker.launch(
                            arrayOf("image/*", "video/*")
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = identityIsValid && !isSaving
                ) {
                    Text(
                        if (selectedMediaUri == null) {
                            "Add photo or video"
                        } else {
                            "Change photo or video"
                        }
                    )
                }

                if (selectedMediaUri != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (selectedMediaType == "VIDEO") {
                                    "Video attached"
                                } else {
                                    "Photo attached"
                                },
                                style = MaterialTheme.typography.titleSmall
                            )

                            Text(
                                text = selectedMediaName
                                    ?: "Selected gallery file",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            TextButton(
                                onClick = {
                                    selectedMediaUri = null
                                    selectedMediaType = null
                                    selectedMediaName = null
                                    statusMessage = null
                                },
                                enabled = !isSaving
                            ) {
                                Text("Remove attachment")
                            }
                        }
                    }
                }

                Text(
                    text = "Posts are public. Images up to 30 MB and videos up to 150 MB are supported.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = {
                        val accountId = selectedAccountId
                        val characterId = selectedCharacterId
                        val postContent = content.trim()
                        val mediaUri = selectedMediaUri

                        coroutineScope.launch {
                            isSaving = true
                            statusMessage = null

                            try {
                                if (mediaUri != null) {
                                    postMediaRepository.createMediaPost(
                                        accountId = accountId,
                                        characterId = characterId,
                                        caption = postContent,
                                        selectedMediaUri = mediaUri
                                    )

                                    statusMessage =
                                        "Photo or video published successfully."
                                } else {
                                    postRepository.createTextPost(
                                        accountId = accountId,
                                        characterId = characterId,
                                        content = postContent
                                    )

                                    statusMessage =
                                        "Post published successfully."
                                }

                                content = ""
                                selectedMediaUri = null
                                selectedMediaType = null
                                selectedMediaName = null
                            } catch (exception: Exception) {
                                statusMessage = exception.message
                                    ?: "The post could not be published."
                            } finally {
                                isSaving = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = identityIsValid &&
                        selectedAccountId.isNotBlank() &&
                        !isSaving &&
                        (
                            content.isNotBlank() ||
                                selectedMediaUri != null
                            )
                ) {
                    Text(
                        when {
                            isSaving -> "Publishing…"
                            selectedMediaUri != null -> "Publish post"
                            else -> "Post"
                        }
                    )
                }

                statusMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (
                            message.contains(
                                "successfully",
                                ignoreCase = true
                            )
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
            }
        }
    }
}

private fun getSelectedFileName(
    context: Context,
    uri: Uri
): String? {
    return try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val columnIndex = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )

                if (columnIndex >= 0) {
                    cursor.getString(columnIndex)
                } else {
                    null
                }
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }
}
