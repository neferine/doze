package com.doze.app.ui.search

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.doze.app.ui.components.EmptyState
import com.doze.app.ui.components.ErrorState
import com.doze.app.ui.components.FilterPill
import com.doze.app.ui.components.SongRow
import com.doze.core.SearchFilter
import com.doze.core.SongItem

private fun SearchFilter.labelText(): String = when (this) {
    // ALL is the mixed "Top" view (artist, albums, playlist, songs) - Spotify-style.
    SearchFilter.ALL -> "Top"
    SearchFilter.SONGS -> "Songs"
    SearchFilter.ALBUMS -> "Albums"
    SearchFilter.ARTISTS -> "Artists"
    SearchFilter.PLAYLISTS -> "Playlists"
}

/**
 * Live search results (fills the page under the field as soon as the user types):
 * phrase-completion chips, per-type filter chips with counts, and the result rows.
 */
@Composable
fun SearchResultsSection(
    viewModel: SearchViewModel,
    onPlayItems: (List<SongItem>, Int) -> Unit,
    onPlayNext: (SongItem) -> Unit,
    onAddToQueue: (SongItem) -> Unit,
    onNonPlayable: (SongItem) -> Unit,
    onAddToPlaylist: (SongItem) -> Unit = {},
    onCloseSearch: () -> Unit = {},
) {
    val state = viewModel.state
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        when {
            state.liveLoading && state.allResults.isEmpty() -> SearchSkeleton()

            state.error != null -> ErrorState(state.error) {
                viewModel.onQueryChange(state.query)
            }

            // QA-31: offline failures are labelled offline, not zero results.
            state.liveFailed && state.allResults.isEmpty() -> EmptyState(
                message = "You're offline - search unavailable.",
                actionLabel = "Retry",
                onAction = { viewModel.onQueryChange(state.query) },
            )

            state.searched -> {
                // Phrase completions as chips (Spotify-style): tap replaces the query.
                if (state.suggestions.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        items(state.suggestions) { text ->
                            SuggestionChip(text) { viewModel.onQueryChange(text) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                val filterOptions = listOf(
                    SearchFilter.ALL,
                    SearchFilter.SONGS,
                    SearchFilter.ALBUMS,
                    SearchFilter.ARTISTS,
                    SearchFilter.PLAYLISTS,
                )
                // Per-chip counts from the same rows the list renders.
                val counts = remember(state.allResults) {
                    filterOptions.associateWith { state.resultsFor(it).size }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    items(filterOptions) { filter ->
                        val count = counts[filter] ?: 0
                        FilterPill(
                            text = if (count > 0) "${filter.labelText()} $count" else filter.labelText(),
                            selected = state.filter == filter,
                            onClick = { viewModel.selectFilter(filter) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (state.visibleResults.isEmpty()) {
                    EmptyState(
                        message = "No results. Try different words.",
                        actionLabel = "Clear search",
                        onAction = {
                            viewModel.clearQuery()
                            onCloseSearch()
                        },
                    )
                } else {
                    val visible = state.visibleResults
                    Text(
                        text = "${state.filter.labelText()} · ${visible.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 96.dp),
                    ) {
                        itemsIndexed(visible, key = { _, item -> "${item.id}-${item.browseId}-${item.title}" }) { _, item ->
                            SongRow(
                                item = item,
                                onClick = {
                                    if (item.isPlayable) {
                                        // The Top view mixes entity rows: queue only playable songs.
                                        val playable = visible.filter { it.isPlayable }
                                        val at = playable.indexOfFirst { it.id == item.id }
                                            .let { if (it >= 0) it else 0 }
                                        onPlayItems(playable, at)
                                    } else {
                                        onNonPlayable(item)
                                    }
                                },
                                onPlayNext = { onPlayNext(item) },
                                onAddToQueue = { onAddToQueue(item) },
                                onAddToPlaylist = { onAddToPlaylist(item) },
                                showKindTag = true,
                            )
                        }
                    }
                }
            }

            state.previousSongs.isNotEmpty() -> {
                // Songs actually clicked/played from previous searches. Never keywords.
                val previous = state.previousSongs
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    itemsIndexed(previous) { index, item ->
                        SongRow(
                            item = item,
                            onClick = { onPlayItems(previous, index) },
                            onPlayNext = { onPlayNext(item) },
                            onAddToQueue = { onAddToQueue(item) },
                        )
                    }
                }
            }

            else -> EmptyState("Songs you play from search will appear here.")
        }
    }
}

/** Placeholder rows matching the real result row (48dp art, title/artist bars, play circle). */
@Composable
private fun SearchSkeleton() {
    val pulse by rememberInfiniteTransition(label = "searchSkeleton").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "searchSkeletonAlpha",
    )
    Column(modifier = Modifier.fillMaxWidth().alpha(pulse)) {
        repeat(8) { index ->
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (index % 2 == 0) 0.55f else 0.45f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Spacer(Modifier.height(7.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (index % 2 == 0) 0.3f else 0.38f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    )
                }
                // Play button stand-in.
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                )
            }
        }
    }
}

/** Completion chip above the filters: magnifier + phrase. */
@Composable
private fun SuggestionChip(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
