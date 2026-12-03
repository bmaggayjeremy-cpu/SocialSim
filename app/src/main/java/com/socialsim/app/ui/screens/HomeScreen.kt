package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Home",
            subtitle = "Your SocialSim timeline"
        )

        EmptySectionCard(
            title = "Your timeline",
            description = "Posts, thoughts, opinions, replies, and updates from the accounts you follow will appear here."
        )

        EmptySectionCard(
            title = "What's happening?",
            description = "Your characters will eventually share their own activities, conversations, and experiences here."
        )

        EmptySectionCard(
            title = "Activity",
            description = "Your social world is waiting to be created."
        )
    }
}
