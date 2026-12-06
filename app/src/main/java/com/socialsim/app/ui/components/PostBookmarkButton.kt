package com.socialsim.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.socialsim.app.data.repository.PostBookmarkStore
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private val PostBookmarkBlue = Color(0xFF1D9BF0)
private val PostBookmarkMuted = Color(0xFF71767B)

/**
 * Shared X-style bookmark action used by post cards throughout SocialSim.
 *
 * The saved state is scoped to the active account and persisted in DataStore.
 */
@Composable
fun PostBookmarkButton(
    postId: String,
    accountId: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val bookmarkStore = remember(context) {
        PostBookmarkStore(context.applicationContext)
    }

    val favoriteFlow = remember(bookmarkStore, postId, accountId) {
        if (postId.isBlank() || accountId.isBlank()) {
            flowOf(false)
        } else {
            bookmarkStore.observeIsFavorited(
                postId = postId,
                accountId = accountId
            )
        }
    }

    val isFavorited by favoriteFlow.collectAsStateWithLifecycle(
        initialValue = false
    )

    val scope = rememberCoroutineScope()

    IconButton(
        enabled = postId.isNotBlank() && accountId.isNotBlank(),
        onClick = {
            scope.launch {
                bookmarkStore.toggleFavorite(
                    accountId = accountId,
                    postId = postId
                )
            }
        },
        modifier = modifier
    ) {
        Icon(
            imageVector = if (isFavorited) {
                Icons.Default.Bookmark
            } else {
                Icons.Default.BookmarkBorder
            },
            contentDescription = if (isFavorited) {
                "Remove from Favorites"
            } else {
                "Add to Favorites"
            },
            tint = if (isFavorited) {
                PostBookmarkBlue
            } else {
                PostBookmarkMuted
            }
        )
    }
}
