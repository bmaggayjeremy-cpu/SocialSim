package com.socialsim.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.ProfileAppearanceRepository
import com.socialsim.app.ui.components.ProfilePicturePreview

@Composable
fun ScreenHeading(
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun EmptySectionCard(
    title: String,
    description: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Shared circular avatar for feed authors and other social UI.
 *
 * Character pictures are preferred when a character is the author.
 * Otherwise, the owning account's profile picture is used.
 */
@Composable
fun SocialAvatar(
    displayName: String,
    accountId: String?,
    characterId: String? = null,
    size: Dp = 48.dp
) {
    val context = LocalContext.current

    val database = remember(context) {
        AppDatabase.getDatabase(context.applicationContext)
    }

    val appearanceRepository = remember(database, context) {
        ProfileAppearanceRepository(
            context = context.applicationContext,
            database = database
        )
    }

    var imagePath by remember(accountId, characterId) {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(
        accountId,
        characterId,
        appearanceRepository
    ) {
        imagePath = try {
            if (!characterId.isNullOrBlank()) {
                appearanceRepository.getCharacterProfileImagePath(
                    characterId
                )
            } else if (!accountId.isNullOrBlank()) {
                appearanceRepository.getAccountProfileImagePath(
                    accountId
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    ProfilePicturePreview(
        displayName = displayName,
        imagePath = imagePath,
        size = size
    )
}
