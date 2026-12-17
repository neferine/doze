package com.doze.app.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.doze.app.data.AppContainer
import com.doze.app.data.PlayEventEntity
import com.doze.app.data.PlaylistPreviewThumb
import com.doze.app.data.PlaylistWithCount
import com.doze.core.ItemKind
import com.doze.core.SongItem
import com.doze.core.Surface
import com.doze.core.classifiedKind
import com.doze.core.isPlayableSong
import com.doze.core.recommendableOn
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val browseItems: List<SongItem> = emptyList(),
    val browseError: String? = null,
    val recentEvents: List<PlayEventEntity> = emptyList(),
    val mostPlayedSongIds: List<String> = emptyList(),
    /** Moods & genres category groups (A2); empty while loading or on failure. */
    val categories: List<com.doze.core.CategoryGroup> = emptyList(),
    /** Local playlists + collage thumbs (A2, live from Room for the home playlists shelf). */
    val playlists: List<PlaylistWithCount> = emptyList(),
    val previewThumbs: List<PlaylistPreviewThumb> = emptyList(),
    /** Locally followed artist browseIds (QA-09: boosts Home favorite artists). */
    val followedIds: Set<String> = emptySet(),
    /** "Since you like <artist>": related ARTIST rows from that artist's browse page. */
    val sinceYouLikeArtist: String? = null,
    val sinceYouLikeThumb: String? = null,
    val sinceYouLikeItems: List<SongItem> = emptyList(),
    /** Taste-based radio picks (For you shelf), regenerated on load/refresh. */
    val forYouItems: List<SongItem> = emptyList(),
    val forYouLoading: Boolean = false,
) {
    /** Distinct recent songs, newest first (Jump back in shelf). */
    val jumpBackItems: List<SongItem>
        get() = recentEvents
            .distinctBy { it.songId }
            .take(10)
            .map { it.toSongItem() }

    /** Most played songIds, most total listening time first (filled by load()). */
    val mostPlayedItems: List<SongItem>
        get() = recentEvents
            .groupBy { it.songId }
            .values
            .map { events -> events.maxByOrNull { it.playedAtMs }!! }
            .sortedByDescending { song ->
                recentEvents.filter { it.songId == song.songId }.sumOf { it.durationMs }
            }
            .take(10)
            .map { it.toSongItem() }

    /** Quick picks: most played first, falling back to the browse feed until stats exist.
     *  browse fallback is Songs-only (music-only surfaces allowlist). */
    val quickPicks: List<SongItem>
        get() = if (mostPlayedItems.isNotEmpty()) mostPlayedItems.take(6)
        else browseItems.filter { it.isPlayableSong }.take(6)

    /** Top artist by listening (most played, then recency); "" until history exists. */
    val topArtistName: String
        get() = (mostPlayedItems + jumpBackItems)
            .firstOrNull { it.artist.isNotBlank() }?.artist?.trim().orEmpty()

    /** Browse feed linked-artist ref matching [topArtistName] (history rows carry none). */
    val topArtistBrowseId: String?
        get() {
            val name = topArtistName
            if (name.isEmpty()) return null
            return (mostPlayedItems + jumpBackItems + browseItems)
                .firstNotNullOfOrNull { item ->
                    item.artistRefs.firstOrNull {
                        it.name.equals(name, ignoreCase = true) && !it.browseId.isNullOrBlank()
                    }?.browseId
                }
        }

    val topArtistThumb: String?
        get() {
            val name = topArtistName
            if (name.isEmpty()) return null
            return (mostPlayedItems + jumpBackItems + browseItems)
                .firstOrNull { it.artist.equals(name, ignoreCase = true) }?.thumbnailUrl
        }
}

fun PlayEventEntity.toSongItem(): SongItem = SongItem(
    id = songId,
    title = title,
    subtitle = subtitle,
    thumbnailUrl = thumbnailUrl,
)

/** Home state: local stats (instant, offline-safe) plus the live browse feed (Recommended/trending). */
class HomeViewModel(private val container: AppContainer) : ViewModel() {
    var state by mutableStateOf(HomeUiState())
        private set

    init {
        load()
        // Local playlists stream in live (created/edited in Library update Home too).
        viewModelScope.launch {
            container.libraryRepository.playlists
                .catch { }
                .collect { state = state.copy(playlists = it) }
        }
        viewModelScope.launch {
            container.libraryRepository.playlistPreviews
                .catch { }
                .collect { state = state.copy(previewThumbs = it) }
        }
        viewModelScope.launch {
            container.libraryRepository.followedIds
                .catch { }
                .collect { state = state.copy(followedIds = it.toSet()) }
        }
    }

    fun load() {
        state = state.copy(loading = true, browseError = null)
        refreshForYou()
        viewModelScope.launch {
            val events = runCatching { container.playEventDao.recentEvents(200).first() }
                .getOrDefault(emptyList())
            state = state.copy(recentEvents = events)
            try {
                //Home surfaces show classified Songs only (videos/podcasts/live hidden).
                val browse = container.youTube.browse().recommendableOn(Surface.HOME)
                state = state.copy(browseItems = browse, browseError = null, loading = false)
            } catch (e: Exception) {
                state = state.copy(
                    loading = false,
                    browseError = "Could not load recommendations. Check your connection."
                )
            }
            // failure just hides the section (Home stays usable offline).
            state = state.copy(
                categories = runCatching { container.youTube.categories() }.getOrDefault(emptyList())
            )
            // Related-artists shelf from that artist's
            // browse page (same source as the artist page). Cached per seed artist;
            // any failure simply hides the section.
            val seedId = state.topArtistBrowseId
            val seedName = state.topArtistName
            if (!seedId.isNullOrBlank() && seedName.isNotBlank() &&
                state.sinceYouLikeArtist != seedName
            ) {
                val related = runCatching {
                    val page = container.youTube.browsePage(seedId)
                    val fromRelatedShelf = page.sections
                        .filter { it.title?.contains("related", ignoreCase = true) == true }
                        .flatMap { it.items }
                    val candidates = fromRelatedShelf.ifEmpty {
                        page.sections.flatMap { it.items }
                    }
                    candidates
                        .filter {
                            it.classifiedKind == ItemKind.ARTIST &&
                                    !it.browseId.isNullOrBlank() &&
                                    !it.title.equals(seedName, ignoreCase = true)
                        }
                        .distinctBy { it.browseId }
                        .take(6)
                }.getOrDefault(emptyList())
                if (related.isNotEmpty()) {
                    state = state.copy(
                        sinceYouLikeArtist = seedName,
                        sinceYouLikeThumb = state.topArtistThumb,
                        sinceYouLikeItems = related,
                    )
                }
            }
        }
    }

    /** Re-roll the "For you" shelf from the current taste profile (radio + weighted shuffle). */
    fun refreshForYou() {
        if (state.forYouLoading) return
        state = state.copy(forYouLoading = true)
        viewModelScope.launch {
            val picks = runCatching { container.recommendations.forYou() }.getOrDefault(emptyList())
            state = state.copy(forYouItems = picks, forYouLoading = false)
        }
    }
}
