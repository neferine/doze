package com.doze.app.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.doze.app.data.AppContainer
import com.doze.core.SearchFilter
import com.doze.core.SongItem
import com.doze.core.filterCatalogItems
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    /** Phrase completions for the typed text (chips above the filters). */
    val suggestions: List<String> = emptyList(),
    /** Raw results of the live search for [submittedQuery]. */
    val allResults: List<SongItem> = emptyList(),
    val filter: SearchFilter = SearchFilter.ALL,
    val recentSearches: List<String> = emptyList(),
    /** Live search round trip in flight (debounced after typing). */
    val liveLoading: Boolean = false,
    /** Live search failed (e.g. offline) - distinct from a genuine empty result (QA-31). */
    val liveFailed: Boolean = false,
    val searched: Boolean = false,
    /** The query [allResults] belong to. */
    val submittedQuery: String = "",
    val error: String? = null,
    /** Songs actually clicked/played from previous searches, most recent first. */
    val previousSongs: List<SongItem> = emptyList(),
) {
    val visibleResults: List<SongItem>
        get() = resultsFor(filter)

    /** One filter's rows, shared by the list and the chip counts. */
    fun resultsFor(filter: SearchFilter): List<SongItem> =
        if (filter == SearchFilter.ALL) topResults() else filterCatalogItems(allResults, filter)

    /**
     * "Top" is a mixed view (Spotify-style) of the kinds the app actually opens:
     * the artist first, then albums, a playlist, and the songs - never videos or
     * podcast rows (ADR-014 gates still apply per kind).
     */
    private fun topResults(): List<SongItem> {
        val artists = filterCatalogItems(allResults, SearchFilter.ARTISTS)
        val albums = filterCatalogItems(allResults, SearchFilter.ALBUMS)
        val playlists = filterCatalogItems(allResults, SearchFilter.PLAYLISTS)
        val songs = filterCatalogItems(allResults, SearchFilter.SONGS)
        return buildList {
            artists.firstOrNull()?.let { add(it) }
            addAll(albums.take(2))
            playlists.firstOrNull()?.let { add(it) }
            addAll(songs.take(8))
        }.distinctBy { "${it.id}|${it.browseId}|${it.title}" }
    }
}

/**
 * Search state. Typing drives the page live (Spotify-style): one debounced WEB_REMIX
 * search feeds the Top/filter results while phrase completions ride along as chips -
 * no submit step is needed to see songs, albums or artists. The keyboard search action
 * only records the query and hides the IME.
 */
class SearchViewModel(private val container: AppContainer) : ViewModel() {
    var state by mutableStateOf(SearchUiState())
        private set

    private var liveSearchJob: Job? = null
    private var suggestionJob: Job? = null

    init {
        viewModelScope.launch {
            val recents = runCatching { container.recentSearches() }.getOrDefault(emptyList())
            val previous = runCatching { container.previousSongs() }.getOrDefault(emptyList())
            state = state.copy(recentSearches = recents, previousSongs = previous)
        }
    }

    fun onQueryChange(query: String) {
        state = state.copy(query = query, error = null)
        liveSearchJob?.cancel()
        suggestionJob?.cancel()
        if (query.isBlank()) {
            // QA-13.2: a cleared query resets the filter to the default.
            state = state.copy(
                suggestions = emptyList(), allResults = emptyList(),
                liveLoading = false, liveFailed = false,
                searched = false, submittedQuery = "", filter = SearchFilter.ALL,
            )
            return
        }
        state = state.copy(liveLoading = true)

        suggestionJob = viewModelScope.launch {
            delay(180)
            val completions = runCatching { container.youTube.searchSuggestions(query) }
                .getOrDefault(emptyList())
            if (state.query != query) return@launch
            state = state.copy(
                suggestions = completions
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.equals(query.trim(), ignoreCase = true) }
                    .distinctBy { it.lowercase() }
                    .take(6)
            )
        }

        liveSearchJob = viewModelScope.launch {
            delay(300)
            val result = runCatching { container.youTube.search(query) }
            // Ignore stale results if the query changed while waiting.
            if (state.query != query) return@launch
            if (result.isFailure) {
                // QA-31: a failed live search is NOT "no matching songs".
                state = state.copy(liveLoading = false, liveFailed = true)
                return@launch
            }
            val all = result.getOrDefault(emptyList())
            state = state.copy(
                allResults = all,
                liveLoading = false, liveFailed = false,
                searched = true, submittedQuery = query,
            )
            hydrateResults(query, all)
        }
    }

    /** Record a song the user actually clicked/played from search (most recent first, unique). */
    fun recordPlayed(song: SongItem) {
        if (!song.isPlayable) return
        val updated = (listOf(song) + state.previousSongs)
            .distinctBy { it.id }
            .take(10)
        state = state.copy(previousSongs = updated)
        viewModelScope.launch { container.savePreviousSongs(updated) }
    }

    /** Keyboard search action: remember the query; results are already live. */
    fun submit(query: String = state.query) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            container.addRecentSearch(trimmed)
            state = state.copy(
                recentSearches = runCatching { container.recentSearches() }.getOrDefault(emptyList())
            )
        }
        // A failed live search retries on an explicit submit.
        if (state.liveFailed) onQueryChange(trimmed)
    }

    /** QA-31: auto-retry a failed search when connectivity returns. */
    fun retrySubmittedIfError() {
        if ((state.liveFailed || state.error != null) && state.query.isNotBlank()) {
            onQueryChange(state.query)
        }
    }

    /**
     * QA-14: fill blank artist bylines on playable rows from the player author
     * (same mechanism the player uses), capped at 5 sequential fetches per list.
     */
    private fun hydrateResults(submitted: String, results: List<SongItem>) {
        val blanks = results.filter { it.isPlayable && it.artist.isBlank() }.take(5)
        if (blanks.isEmpty()) return
        viewModelScope.launch {
            var updated = results
            for (blank in blanks) {
                val author = runCatching { container.youTube.player(blank.id).author }
                    .getOrNull()?.replace(Regex("""\s*-\s*Topic$"""), "")?.trim()
                if (!author.isNullOrBlank() && state.submittedQuery == submitted) {
                    updated = updated.map {
                        if (it.id == blank.id) it.copy(subtitle = author) else it
                    }
                    state = state.copy(allResults = updated)
                }
            }
        }
    }

    fun selectFilter(filter: SearchFilter) {
        state = state.copy(filter = filter)
    }

    fun clearRecents() {
        viewModelScope.launch {
            container.clearRecentSearches()
            state = state.copy(recentSearches = emptyList())
        }
    }

    /** Clear the "Recently played" list shown on the idle search page. */
    fun clearPreviousSongs() {
        state = state.copy(previousSongs = emptyList())
        viewModelScope.launch { container.clearPreviousSongs() }
    }

    fun clearQuery() {
        liveSearchJob?.cancel()
        suggestionJob?.cancel()
        state = state.copy(
            query = "", suggestions = emptyList(), allResults = emptyList(),
            liveLoading = false, liveFailed = false,
            searched = false, submittedQuery = "", error = null,
            filter = SearchFilter.ALL,
        )
    }
}
