package com.socialsim.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = SocialPrimary,
    secondary = SocialSecondary,
    background = SocialBackground,
    surface = SocialSurface,
    surfaceVariant = SocialSurfaceVariant,
    onPrimary = SocialBackground,
    onSecondary = SocialBackground,
    onBackground = SocialText,
    onSurface = SocialText,
    onSurfaceVariant = SocialMutedText,
    error = SocialError
)

private val LightColors = lightColorScheme(
    primary = SocialPrimary,
    secondary = SocialSecondary,
    background = SocialLightBackground,
    surface = SocialLightSurface,
    onPrimary = SocialLightSurface,
    onBackground = SocialLightText,
    onSurface = SocialLightText,
    onSurfaceVariant = SocialLightMuted,
    error = SocialError
)

@Composable
fun SocialSimTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = SocialTypography,
        content = content
    )
}
