package com.socialsim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun MessagesScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = "Messages",
            subtitle = "Your private conversations"
        )

        EmptySectionCard(
            title = "Direct messages",
            description = "Private conversations with individual accounts will appear here."
        )

        EmptySectionCard(
            title = "Group chats",
            description = "Conversations involving multiple characters and accounts will be organized here."
        )

        EmptySectionCard(
            title = "Message requests",
            description = "Incoming conversation requests will appear here."
        )
    }
}
