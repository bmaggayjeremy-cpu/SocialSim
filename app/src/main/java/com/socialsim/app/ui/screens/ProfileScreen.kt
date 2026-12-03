package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ProfileScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Profile",
            subtitle = "Manage your identities"
        )

        EmptySectionCard(
            title = "Main account",
            description = "Your primary personal identity."
        )

        EmptySectionCard(
            title = "Alt account",
            description = "A separate identity with its own profile and social activity."
        )

        EmptySectionCard(
            title = "AI accounts",
            description = "Your AI-controlled social identities will appear here."
        )

        EmptySectionCard(
            title = "Account privacy",
            description = "Identity separation and privacy settings will be configured here."
        )
    }
}
