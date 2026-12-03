package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ManageScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Manage",
            subtitle = "SocialSim administration"
        )

        EmptySectionCard(
            title = "Character management",
            description = "Create, configure, and manage your major characters and NPCs."
        )

        EmptySectionCard(
            title = "AI model manager",
            description = "Configure the four independent AI roles in a later development phase."
        )

        EmptySectionCard(
            title = "Autonomy controls",
            description = "Manage global and individual character activity permissions."
        )

        EmptySectionCard(
            title = "Activity monitor",
            description = "Review character activity and system events."
        )

        EmptySectionCard(
            title = "System settings",
            description = "Storage, privacy, backups, and application settings."
        )
    }
}
