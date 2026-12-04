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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.repository.AccountOnboardingRepository
import com.socialsim.app.data.repository.ActiveIdentityStore
import com.socialsim.app.data.repository.SocialHandleRules
import kotlinx.coroutines.launch

@Composable
fun WelcomeScreen(
    accounts: List<AccountEntity>,
    repository: AccountOnboardingRepository,
    activeIdentityStore: ActiveIdentityStore,
    startupMessage: String? = null,
    onAccountReady: () -> Unit
) {
    val scope = rememberCoroutineScope()

    val userAccounts = accounts
        .filter {
            it.isActive &&
                (
                    it.accountType.equals("MAIN", true) ||
                    it.accountType.equals("ALT", true)
                )
        }
        .sortedWith(
            compareByDescending<AccountEntity> { it.isMain }
                .thenBy { it.createdAt }
        )

    val hasMainAccount = accounts.any {
        it.accountType.equals("MAIN", true) || it.isMain
    }

    var displayName by rememberSaveable {
        mutableStateOf("")
    }
    var handle by rememberSaveable {
        mutableStateOf("")
    }
    var bio by rememberSaveable {
        mutableStateOf("")
    }
    var selectedType by rememberSaveable(hasMainAccount) {
        mutableStateOf(if (hasMainAccount) "ALT" else "MAIN")
    }
    var message by rememberSaveable {
        mutableStateOf(startupMessage.orEmpty())
    }
    var isBusy by rememberSaveable {
        mutableStateOf(false)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "SocialSim",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                text = "Your own little social world.",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "Create a local identity or continue with an account already on this device. No password, PIN, or online account is required.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (userAccounts.isNotEmpty()) {
                Text(
                    text = "Log in on this device",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )

                userAccounts.forEach { account ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = account.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )

                            Text(
                                text = "@${account.username}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Text(
                                text = if (account.isMain) "MAIN ACCOUNT" else "ALT ACCOUNT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )

                            Button(
                                onClick = {
                                    if (!isBusy) {
                                        scope.launch {
                                            isBusy = true
                                            message = ""

                                            try {
                                                repository.ensureStarterWorld()
                                                activeIdentityStore.setActiveAccount(
                                                    account.id
                                                )
                                                onAccountReady()
                                            } catch (exception: Exception) {
                                                message = exception.message
                                                    ?: "This account could not be opened."
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !isBusy
                            ) {
                                Text(
                                    if (isBusy) "Please wait..." else "Continue as ${account.displayName}"
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = if (hasMainAccount) {
                    "Create another account"
                } else {
                    "Create your account"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = if (hasMainAccount) {
                    "Your Main account is already set up. You can create an Alt identity for a separate profile."
                } else {
                    "Start with your Main identity. You can create an Alt account later."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = selectedType == "MAIN",
                    onClick = {
                        selectedType = "MAIN"
                    },
                    enabled = !hasMainAccount,
                    label = {
                        Text("Main")
                    }
                )

                FilterChip(
                    selected = selectedType == "ALT",
                    onClick = {
                        selectedType = "ALT"
                    },
                    enabled = hasMainAccount,
                    label = {
                        Text("Alt")
                    }
                )
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = {
                    displayName = it
                    message = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text("Display name")
                },
                placeholder = {
                    Text("e.g. Alex")
                },
                singleLine = true,
                enabled = !isBusy
            )

            OutlinedTextField(
                value = handle,
                onValueChange = {
                    handle = it
                    message = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text("@handle")
                },
                placeholder = {
                    Text("@yourname")
                },
                supportingText = {
                    Text("Lowercase letters, numbers, dots, and underscores. Up to 15 characters.")
                },
                singleLine = true,
                enabled = !isBusy
            )

            OutlinedTextField(
                value = bio,
                onValueChange = {
                    bio = it
                    message = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text("Bio (optional)")
                },
                placeholder = {
                    Text("A little about you...")
                },
                minLines = 2,
                maxLines = 4,
                enabled = !isBusy
            )

            Button(
                onClick = {
                    if (isBusy) return@Button

                    val cleanHandle = SocialHandleRules.normalize(handle)
                    val handleError =
                        SocialHandleRules.validationMessage(handle)

                    when {
                        displayName.trim().isBlank() -> {
                            message = "Please enter a display name."
                        }

                        displayName.trim().length > 40 -> {
                            message = "Display names can contain at most 40 characters."
                        }

                        handleError != null -> {
                            message = handleError
                        }

                        else -> {
                            scope.launch {
                                isBusy = true
                                message = ""

                                try {
                                    val account =
                                        repository.createUserAccount(
                                            displayName = displayName,
                                            rawHandle = cleanHandle,
                                            bio = bio,
                                            requestedType = selectedType
                                        )

                                    var seedWarning: String? = null

                                    try {
                                        repository.ensureStarterWorld()
                                    } catch (seedException: Exception) {
                                        seedWarning = seedException.message
                                            ?: "The starter world could not be created."
                                    }

                                    activeIdentityStore.setActiveAccount(
                                        account.id
                                    )

                                    onAccountReady()

                                    if (seedWarning != null) {
                                        message =
                                            "Your account was created, but starter NPC setup needs another try: $seedWarning"
                                    }
                                } catch (exception: Exception) {
                                    message = exception.message
                                        ?: "Your account could not be created."
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy
            ) {
                Text(
                    if (isBusy) {
                        "Setting things up..."
                    } else if (selectedType == "MAIN") {
                        "Create Main Account"
                    } else {
                        "Create Alt Account"
                    }
                )
            }

            if (message.isNotBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            TextButton(
                onClick = {
                    displayName = ""
                    handle = ""
                    bio = ""
                    message = ""
                },
                enabled = !isBusy
            ) {
                Text("Clear form")
            }

            Text(
                text = "Your accounts and social world stay stored locally on this device. AI accounts are not login identities.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
