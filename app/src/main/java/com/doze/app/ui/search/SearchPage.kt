package com.doze.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.doze.app.ui.components.ArtworkImage
import com.doze.app.ui.components.MicIcon
import com.doze.app.ui.components.SwipeToRemove
import com.doze.app.ui.components.formatDurationMs
import com.doze.core.SongItem

/**
 * Dedicated Search page (bottom-nav tab). One live surface, Spotify-style:
 * - Query empty: recently played songs.
 * - Typing: the results section updates live (Top mixed view + per-type filters)
 *   with phrase completions as chips above the filters; no submit needed.
 * - The keyboard search action only records the query and drops the IME.
 */
@Composable
fun SearchPage(
    viewModel: SearchViewModel,
    onPlayItems: (List<SongItem>, Int) -> Unit,
    onPlayNext: (SongItem) -> Unit,
    onAddToQueue: (SongItem) -> Unit,
    onNonPlayable: (SongItem) -> Unit,
    onAddToPlaylist: (SongItem) -> Unit,
    onStartIdentify: () -> Unit,
) {
    val state = viewModel.state
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Entering the tab focuses the field - unless there is already text to keep editing.
    LaunchedEffect(Unit) {
        if (state.query.isBlank()) focusRequester.requestFocus()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            placeholder = { Text("What do you want to listen to?") },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = Color(0xFF1F1F1F))
            },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.clearQuery() }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Clear text", tint = Color(0xFF1F1F1F))
                    }
                } else {
                    // Identify music (Shazam-style): only while the field is empty,
                    // replaced by the clear action as soon as the user types.
                    IconButton(onClick = onStartIdentify) {
                        Icon(MicIcon, contentDescription = "Identify song", tint = Color(0xFF1F1F1F))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedTextColor = Color.Black,
                unfocusedTextColor = Color.Black,
                cursorColor = Color.Black,
                focusedPlaceholderColor = Color(0xFF6F6F6F),
                unfocusedPlaceholderColor = Color(0xFF6F6F6F),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                viewModel.submit()
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
            }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .focusRequester(focusRequester),
        )

        if (state.query.isBlank()) {
            SearchIdlePanel(
                state = state,
                onPlayPrevious = onPlayItems,
                onClearPrevious = { viewModel.clearPreviousSongs() },
                onRemovePrevious = { viewModel.removePreviousSong(it) },
            )        } else {
            SearchResultsSection(
                viewModel = viewModel,
                onPlayItems = onPlayItems,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onNonPlayable = onNonPlayable,
                onAddToPlaylist = onAddToPlaylist,
                onCloseSearch = {},
            )
        }
    }
}

@Composable
private fun SearchIdlePanel(
    state: SearchUiState,
    onPlayPrevious: (List<SongItem>, Int) -> Unit,
    onClearPrevious: () -> Unit,
    onRemovePrevious: (SongItem) -> Unit,
) {
    val hasPrevious = state.previousSongs.isNotEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        if (hasPrevious) {
            item(key = "played-header") {
                PanelSectionHeader("Recently played", actionLabel = "Clear", onAction = onClearPrevious)
            }
            val previous = state.previousSongs
            itemsIndexed(previous.take(5), key = { _, item -> item.id }) { index, item ->
                // One pick, not the whole list: the radio continues from it.
                // Swipe left to drop it from the list.
                SwipeToRemove(onRemove = { onRemovePrevious(item) }) {
                    CompactSongRow(item) { onPlayPrevious(listOf(item), 0) }
                }
            }
        }
    }
}

@Composable
private fun PanelSectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            androidx.compose.material3.TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) { Text(actionLabel) }
        }
    }
}

/** Compact artwork row used on the idle search page (no overflow menu, no borders). */
@Composable
private fun CompactSongRow(item: SongItem, showDuration: Boolean = true, onClick: () -> Unit) {
    val durationLabel = item.durationMs?.let { formatDurationMs(it) }
        ?: item.durationText?.takeIf { it.matches(Regex("""\d+:\d{2}(:\d{2})?""")) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(item.thumbnailUrl, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.displaySubtitle.isNotBlank()) {
                Text(
                    text = item.displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showDuration && durationLabel != null) {
            Text(
                text = durationLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
