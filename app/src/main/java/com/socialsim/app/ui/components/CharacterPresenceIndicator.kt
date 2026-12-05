
package com.socialsim.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.socialsim.app.data.model.CharacterPresence

private val PresenceActiveColor = Color(0xFF00BA7C)
private val PresenceAwayColor = Color(0xFFFFC247)
private val PresenceOfflineColor = Color(0xFF71767B)

/**
 * Reusable fictional character presence indicator.
 *
 * Active  = green circle.
 * Away    = yellow crescent moon.
 * Offline = grey circle.
 *
 * This indicator represents social availability, not model
 * readiness or whether a GGUF model is currently loaded.
 */
@Composable
fun CharacterPresenceIndicator(
    presence: CharacterPresence,
    modifier: Modifier = Modifier,
    indicatorSize: Dp = 10.dp,
    showLabel: Boolean = false
) {
    val description = when (presence) {
        CharacterPresence.ACTIVE -> "Active"
        CharacterPresence.AWAY -> "Away"
        CharacterPresence.OFFLINE -> "Offline"
    }

    Row(
        modifier = modifier.semantics {
            contentDescription = description
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (presence) {
            CharacterPresence.ACTIVE -> {
                Box(
                    modifier = Modifier
                        .size(indicatorSize)
                        .background(
                            color = PresenceActiveColor,
                            shape = CircleShape
                        )
                )
            }

            CharacterPresence.AWAY -> {
                Icon(
                    imageVector = Icons.Rounded.NightlightRound,
                    contentDescription = null,
                    tint = PresenceAwayColor,
                    modifier = Modifier.size(indicatorSize + 2.dp)
                )
            }

            CharacterPresence.OFFLINE -> {
                Box(
                    modifier = Modifier
                        .size(indicatorSize)
                        .background(
                            color = PresenceOfflineColor,
                            shape = CircleShape
                        )
                )
            }
        }

        if (showLabel) {
            Text(
                text = description,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}
