package com.socialsim.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = SocialPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF073A5B),
    onPrimaryContainer = SocialText,

    secondary = SocialSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF102B3B),
    onSecondaryContainer = SocialText,

    background = SocialBackground,
    onBackground = SocialText,

    surface = SocialSurface,
    onSurface = SocialText,

    surfaceVariant = SocialSurfaceVariant,
    onSurfaceVariant = SocialMutedText,

    outline = SocialOutline,
    outlineVariant = SocialDivider,

    error = SocialError,
    onError = Color.White,

    surfaceTint = SocialPrimary
)

private val LightColors = lightColorScheme(
    primary = SocialPrimary,
    onPrimary = Color.White,
    secondary = SocialSecondary,
    onSecondary = Color.White,

    background = SocialLightBackground,
    onBackground = SocialLightText,

    surface = SocialLightSurface,
    onSurface = SocialLightText,

    surfaceVariant = Color(0xFFF0F3F4),
    onSurfaceVariant = SocialLightMuted,

    outline = Color(0xFFCFD9DE),
    outlineVariant = Color(0xFFE1E8ED),

    error = SocialError
)

@Composable
fun SocialSimTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = SocialTypography,
        content = content
    )
}
