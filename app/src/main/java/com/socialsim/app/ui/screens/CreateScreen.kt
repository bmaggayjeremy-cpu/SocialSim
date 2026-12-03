package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun CreateScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Create",
            subtitle = "Share something with your social world"
        )

        EmptySectionCard(
            title = "Text post",
            description = "Compose thoughts, opinions, announcements, and updates."
        )

        EmptySectionCard(
            title = "Poll",
            description = "Create questions and voting options for your followers."
        )

        EmptySectionCard(
            title = "Media",
            description = "Attach pictures and other supported media to your posts."
        )

        EmptySectionCard(
            title = "Quote post",
            description = "Share another post with your own commentary."
        )
    }
}
