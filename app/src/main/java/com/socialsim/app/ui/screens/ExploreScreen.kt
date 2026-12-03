package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ExploreScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Explore",
            subtitle = "Discover what's happening"
        )

        EmptySectionCard(
            title = "Trending topics",
            description = "Popular discussions and trending subjects will appear here."
        )

        EmptySectionCard(
            title = "Discover characters",
            description = "Find and explore characters in your simulated social world."
        )

        EmptySectionCard(
            title = "Popular posts",
            description = "Interesting conversations and posts will be collected here."
        )
    }
}
