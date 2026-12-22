package com.doze.app.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.doze.app.data.AppContainer
import com.doze.core.ItemKind
import com.doze.core.SearchFilter
import com.doze.core.SongItem
import com.doze.core.classifiedKind
import com.doze.core.filterCatalogItems
import com.doze.core.leadArtistId
import com.doze.core.rankTopResults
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
    /** The lead artist's "Top songs", used to fill the Top view. */
    val artistSongs: List<SongItem> = emptyList(),
) {
    val visibleResults: List<SongItem>
        get() = resultsFor(filter)

    /** One filter's rows, shared by the list and the chip counts. */
    fun resultsFor(filter: SearchFilter): List<SongItem> =
        if (filter == SearchFilter.ALL) {
            topResults()
        } else if (filter == SearchFilter.SONGS) {
            // Server order (popularity-aware); client re-sorting by exact title
            // could push obscure covers above the original.
            songCandidates()
        } else {
            filterCatalogItems(allResults, filter)
        }

    /**
     * Playable song rows for the Songs tab, in server order: classified Songs
     * plus unlabeled OFFICIAL_SOURCE_MUSIC rows (label-provided audio the
     * classifier leaves as MUSIC_VIDEO; Song-labelled ones already classify
     * as SONG). Top (`rankTopResults`) uses classified Songs only.
     */
    fun songCandidates(): List<SongItem> = allResults.filter {
        it.classifiedKind == ItemKind.SONG ||
            it.musicVideoType.orEmpty().contains("OFFICIAL_SOURCE_MUSIC")
    }

    /**
     * "Top" (see core `rankTopResults`): lead song, its artist right under it,
     * more of that artist's songs, then a few genuine matches, albums and one
     * playlist. Karaoke/cover knock-offs and user profiles are hidden here
     * (the Songs tab still lists everything).
     */
    private fun topResults(): List<SongItem> = rankTopResults(allResults, submittedQuery, artistSongs)
}

/**
 * Artists the query most likely intends, most reliable first. Signals, in order:
 * a completion suffix ("dark red steve lacy" for "dark red") that matches a real
 * artist row or a song's artist field; an artist name typed inside the query;
 * an artist row that owns song candidates. The raw first completion is NOT
 * trusted alone — for "dark red" it is "dark red funk", and "funk" is no artist.
 * A channel merely titled like the song ("Dark Red") is excluded as query-equal.
 */
private fun intendedArtistNames(
    query: String,
    suggestions: List<String>,
    results: List<SongItem>,
): List<String> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val artistRows = results.filter { it.classifiedKind == ItemKind.ARTIST }
    val resultArtists = results.map { it.artist.trim() }
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
    val suffixes = suggestions.mapNotNull { suggestion ->
        val t = suggestion.trim()
        if (t.lowercase().startsWith("$q ")) t.drop(q.length + 1).trim().takeIf { it.isNotBlank() }
        else null
    }
    val out = mutableListOf<String>()
    fun add(name: String) {
        val n = name.trim()
        if (n.isBlank() || n.equals(query.trim(), ignoreCase = true)) return
        if (out.none { it.equals(n, ignoreCase = true) }) out += n
    }
    suffixes.filter { s -> artistRows.any { it.title.equals(s, ignoreCase = true) } }
        .forEach { add(it) }
    artistRows.filter { it.title.isNotBlank() && q.contains(it.title.lowercase()) }
        .forEach { add(it.title) }
    suffixes.filter { s -> resultArtists.any { it.equals(s, ignoreCase = true) } }
        .forEach { add(it) }
    resultArtists.filter { q.contains(it.lowercase()) }
        .forEach { add(it) }
    val candidateArtists = results.filter {
        it.classifiedKind == ItemKind.SONG ||
            it.musicVideoType.orEmpty().contains("OFFICIAL_SOURCE_MUSIC")
    }.map { it.artist.lowercase() }.toSet()
    artistRows.filter {
        it.title.lowercase() in candidateArtists &&
            !it.title.equals(query.trim(), ignoreCase = true)
    }.forEach { add(it.title) }
    artistRows.firstOrNull { !it.title.equals(query.trim(), ignoreCase = true) }
        ?.let { add(it.title) }
    return out
}

/** Song-candidate rows of [results]: classified Songs plus OFFICIAL_SOURCE_MUSIC rows. */
private fun songCandidatesOf(results: List<SongItem>): List<SongItem> = results.filter {
    it.classifiedKind == ItemKind.SONG ||
        it.musicVideoType.orEmpty().contains("OFFICIAL_SOURCE_MUSIC")
}

/** Does [artist] own a candidate whose title matches the query minus the artist name? */
private fun hasTitleSongFor(candidates: List<SongItem>, query: String, artist: String): Boolean {
    val core = query.replace(artist, "", ignoreCase = true)
        .replace(Regex("\\s+"), " ").trim().ifBlank { query.trim() }.lowercase()
    if (core.isEmpty()) return false
    return candidates.any { item ->
        item.artist.equals(artist, ignoreCase = true) &&
            item.title.trim().lowercase().let { t -> t == core || t.startsWith(core) || t.contains(core) }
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
                suggestions = emptyList(), allResults = emptyList(), artistSongs = emptyList(),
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
                allResults = all, artistSongs = emptyList(),
                liveLoading = false, liveFailed = false,
                searched = true, submittedQuery = query,
            )
            hydrateResults(query, all)

            // Fill Top with more songs by the lead artist (their "Top songs"
            // shelf); arrives a moment after the first results. Best-effort:
            // failure just leaves the search songs as the fill.
            val artistId = leadArtistId(all)
            if (artistId != null) {
                val top = runCatching { container.youTube.browseSections(artistId) }
                    .getOrDefault(emptyList())
                    .firstOrNull { it.title.equals("Top songs", ignoreCase = true) }?.items.orEmpty()
                if (state.submittedQuery == query && top.isNotEmpty()) {
                    state = state.copy(artistSongs = top)
                }
            }

            // Artist-assisted exact search (safety net): the top-card parser fix
            // normally surfaces the original directly, but the mixed API response
            // still varies by session. When the intended artist (scored signals in
            // intendedArtistNames — never the raw first completion) has no
            // title-matching song, re-search "<query> <artist>" once and merge.
            // Skipped for artist-name queries, which Top already pins correctly.
            val queryIsArtist = all.any {
                it.classifiedKind == ItemKind.ARTIST &&
                    it.title.equals(query.trim(), ignoreCase = true)
            }
            if (!queryIsArtist && all.isNotEmpty()) {
                var completions = state.suggestions
                if (completions.none { it.trim().lowercase().startsWith("${query.trim().lowercase()} ") }) {
                    val fetched = runCatching { container.youTube.searchSuggestions(query) }
                        .getOrDefault(emptyList())
                        .map { it.trim() }
                        .filter { it.isNotBlank() && !it.equals(query.trim(), ignoreCase = true) }
                        .distinctBy { it.lowercase() }
                        .take(6)
                    if (state.query != query) return@launch
                    if (fetched.isNotEmpty()) {
                        completions = fetched
                        state = state.copy(suggestions = fetched)
                    }
                }
                var merged = all
                for (artist in intendedArtistNames(query, completions, all).take(2)) {
                    if (state.query != query) return@launch
                    if (hasTitleSongFor(songCandidatesOf(merged), query, artist)) break
                    if (query.lowercase().contains(artist.lowercase())) continue
                    val extra = runCatching {
                        container.youTube.search("$query $artist")
                    }.getOrDefault(emptyList())
                    if (state.query != query) return@launch
                    if (extra.isEmpty()) continue
                    merged = (merged + extra).distinctBy {
                        "${it.id}|${it.browseId}|${it.title}|${it.artist}"
                    }
                    state = state.copy(allResults = merged)
                    hydrateResults(query, merged)
                    if (hasTitleSongFor(songCandidatesOf(merged), query, artist)) break
                }
            }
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

    /** Remove one song from the "Recently played" list (swipe on the search page). */
    fun removePreviousSong(song: SongItem) {
        val updated = state.previousSongs.filterNot { it.id == song.id }
        state = state.copy(previousSongs = updated)
        viewModelScope.launch { container.savePreviousSongs(updated) }
    }

    fun clearQuery() {
        liveSearchJob?.cancel()
        suggestionJob?.cancel()
        state = state.copy(
            query = "", suggestions = emptyList(), allResults = emptyList(), artistSongs = emptyList(),
            liveLoading = false, liveFailed = false,
            searched = false, submittedQuery = "", error = null,
            filter = SearchFilter.ALL,
        )
    }
}
