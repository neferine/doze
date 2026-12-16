package com.doze.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.doze.app.ui.components.ArtworkImage
import com.doze.app.ui.components.formatDurationMs
import com.doze.core.SongItem

@Composable
fun SearchOverlay(
    viewModel: SearchViewModel,
    expanded: Boolean,
    onPlayItems: (List<SongItem>, Int) -> Unit,
    onPlayNext: (SongItem) -> Unit,
    onAddToQueue: (SongItem) -> Unit,
    onNonPlayable: (SongItem) -> Unit,
    onShowMore: () -> Unit,
    onCloseSearch: () -> Unit,
    onAddToPlaylist: (SongItem) -> Unit = {},
    onCollapse: () -> Unit = {},
) {
    val state = viewModel.state
    if (expanded) {

        LaunchedEffect(state.query, state.submittedQuery, state.searched) {
            if (state.searched && state.query.isNotBlank() &&
                state.query.trim() != state.submittedQuery
            ) {
                onCollapse()
            }
        }
        SearchResultsSection(
            viewModel = viewModel,
            onPlayItems = onPlayItems,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onNonPlayable = onNonPlayable,
            onAddToPlaylist = onAddToPlaylist,
            onCloseSearch = onCloseSearch,
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 2.dp)) {
        when {
            state.query.isBlank() -> {
                if (state.previousSongs.isEmpty()) {
                    Text(
                        text = "Type to search for music",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        val previous = state.previousSongs
                        itemsIndexed(previous.take(5)) { index, item ->
                            CompactSongRow(item = item) {
                                onPlayItems(previous, index)
                                onCloseSearch()
                            }
                        }
                    }
                }
            }

            state.liveResults.isNotEmpty() || state.liveArtist != null -> {
                val live = state.liveResults
                val artist = state.liveArtist
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    if (artist != null) {
                        item {
                            ArtistPinRow(artist = artist) {
                                onNonPlayable(artist)
                            }
                        }
                    }
                    itemsIndexed(live) { index, item ->
                        CompactSongRow(item = item) {
                            onPlayItems(live, index)
                            onCloseSearch()
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        viewModel.submit(state.query)
                        onShowMore()
                    }) { Text("Show more") }
                }
            }

            state.liveLoading -> {
                Text(
                    text = "Searching...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp),
                )
            }

            else -> {
                Text(
                    // Offline failures are labelled offline, not zero results.
                    text = if (state.liveFailed) {
                        "You're offline — search unavailable."
                    } else {
                        "No matching songs."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ArtistPinRow(artist: SongItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "${artist.title}, artist"
            }
            .clickable { onClick() }
            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(artist.thumbnailUrl, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Artist",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}

/**
 * Compact artwork row used in the overlay panel (no overflow menu, no borders).
 */
@Composable
private fun CompactSongRow(item: SongItem, showDuration: Boolean = true, onClick: () -> Unit) {
    val durationLabel = item.durationMs?.let { formatDurationMs(it) }
        ?: item.durationText?.takeIf { it.matches(Regex("""\d+:\d{2}(:\d{2})?""")) }
    Row(

        modifier = Modifier.fillMaxWidth().clickable { onClick() }
            .padding(start = 4.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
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
