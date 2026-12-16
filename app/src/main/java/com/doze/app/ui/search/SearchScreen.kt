package com.doze.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.doze.app.ui.components.EmptyState
import com.doze.app.ui.components.ErrorState
import com.doze.app.ui.components.FilterPill
import com.doze.app.ui.components.LoadingState
import com.doze.app.ui.components.SongRow
import com.doze.core.SearchFilter
import com.doze.core.SongItem

private fun SearchFilter.labelText(): String = when (this) {

    SearchFilter.ALL -> "Songs"
    SearchFilter.SONGS -> "Songs"
    SearchFilter.ALBUMS -> "Albums"
    SearchFilter.ARTISTS -> "Artists"
    SearchFilter.PLAYLISTS -> "Playlists"
}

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
            state.loading -> LoadingState("Searching...")

            state.error != null -> ErrorState(state.error) { viewModel.submit() }

            state.searched -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            SearchFilter.ALL,
                            SearchFilter.ALBUMS,
                            SearchFilter.ARTISTS,
                            SearchFilter.PLAYLISTS,
                        )
                    ) { filter ->
                        FilterPill(
                            text = filter.labelText(),
                            selected = state.filter == filter ||
                                (filter == SearchFilter.ALL && state.filter == SearchFilter.SONGS),
                            onClick = { viewModel.selectFilter(filter) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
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
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(visible) { index, item ->
                            SongRow(
                                item = item,
                                onClick = {
                                    if (item.isPlayable) onPlayItems(visible, index) else onNonPlayable(item)
                                },
                                onPlayNext = { onPlayNext(item) },
                                onAddToQueue = { onAddToQueue(item) },
                                onAddToPlaylist = { onAddToPlaylist(item) },
                            )
                        }
                    }
                }
            }

            state.previousSongs.isNotEmpty() -> {
                // Songs actually clicked/played from previous searches. Never keywords.
                val previous = state.previousSongs
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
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
