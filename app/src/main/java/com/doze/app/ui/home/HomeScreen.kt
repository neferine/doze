package com.doze.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.doze.app.ui.components.ArtworkImage
import com.doze.app.ui.components.ErrorState
import com.doze.app.ui.components.LoadingState
import com.doze.app.ui.components.LocalNowPlayingInfo
import com.doze.app.ui.components.MusicNoteIcon
import com.doze.app.ui.components.rememberDominantColor
import com.doze.app.ui.theme.DozeTheme
import com.doze.core.ItemKind
import com.doze.core.SongItem
import com.doze.core.highResArtworkUrl

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onPlayItems: (List<SongItem>, Int) -> Unit,
    onPlayNext: (SongItem) -> Unit,
    onAddToQueue: (SongItem) -> Unit,
    onNonPlayable: (SongItem) -> Unit,
    onAddToPlaylist: (SongItem) -> Unit = {},
    onOpenCategory: (com.doze.core.CategoryItem) -> Unit = {},
    onOpenArtist: (SongItem) -> Unit = {},
    onOpenPlaylist: (Long) -> Unit = {},
    onOpenLibrary: () -> Unit = {},
) {
    val state = viewModel.state
    // Swipe down at the top = refresh the whole feed (browse, categories, For you).
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = state.loading,
        onRefresh = { viewModel.load() },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)
        ) {
            // The persistent app header (Doze + Search, in DozeApp) sits above this content.
            Spacer(Modifier.height(8.dp))

            if (state.loading && state.browseItems.isEmpty() && state.recentEvents.isEmpty()) {
                LoadingState("Loading home...")
                return@Column
            }

            fun playOrNotify(items: List<SongItem>, index: Int) {
                val item = items.getOrNull(index) ?: return
                if (item.isPlayable) onPlayItems(items, index) else onNonPlayable(item)
            }

            fun indexIn(items: List<SongItem>, item: SongItem): Int {
                val byId = items.indexOfFirst { it.id.isNotBlank() && it.id == item.id }
                return if (byId >= 0) byId else items.indexOf(item)
            }

            // Favorite artists: distinct artists ranked by listening (most played first,
            // then recency), enriched with an artist browseId from the browse feed's
            // linked artist refs when the local history item carries none. Tapping opens
            // the artist page when a browseId is known, else plays the representative song.
            val favoriteArtists = run {
                val candidates = mutableListOf<SongItem>()
                candidates += state.mostPlayedItems
                candidates += state.jumpBackItems.filter { c -> candidates.none { it.id == c.id } }
                if (candidates.isEmpty()) candidates += state.browseItems
                val seen = mutableSetOf<String>()
                val favorites = mutableListOf<FavoriteArtist>()
                for (candidate in candidates) {
                    val artistName = candidate.artist.trim()
                    if (artistName.isEmpty()) continue
                    if (!seen.add(artistName.lowercase())) continue
                    val browseId = candidate.artistRefs.firstOrNull()?.browseId
                        ?: state.browseItems.firstNotNullOfOrNull { browseItem ->
                            browseItem.artistRefs.firstOrNull {
                                it.name.equals(artistName, ignoreCase = true)
                            }?.browseId
                        }
                    favorites += FavoriteArtist(
                        name = artistName,
                        thumbnailUrl = candidate.thumbnailUrl,
                        browseId = browseId,
                    ) {
                        if (!browseId.isNullOrBlank()) {
                            onOpenArtist(
                                SongItem(
                                    id = "",
                                    title = artistName,
                                    thumbnailUrl = candidate.thumbnailUrl,
                                    browseId = browseId,
                                    kind = ItemKind.ARTIST,
                                )
                            )
                        } else if (candidate.isPlayable) {
                            val source = listOf(state.mostPlayedItems, state.jumpBackItems, state.browseItems)
                                .firstOrNull { list -> list.any { it.id == candidate.id } }
                                ?: listOf(candidate)
                            playOrNotify(source, indexIn(source, candidate))
                        }
                    }
                    if (favorites.size >= 10) break
                }
                // QA-09: followed artists lead the favorites row (stable sort).
                favorites.sortByDescending {
                    it.browseId != null && it.browseId in state.followedIds
                }
                favorites
            }

            // QA-11: personalised labels only when local history actually exists.
            val hasHistory = state.mostPlayedItems.isNotEmpty() || state.jumpBackItems.isNotEmpty()

            // For you: locally generated radio picks from the taste profile (plays, likes,
            // follows) - weighted shuffle, so each refresh differs. Hidden while empty.
            if (state.forYouItems.isNotEmpty()) {
                SectionHeader(
                    title = "For you",
                    subtitle = "Built from what you play, like and follow",
                    onTrailingClick = { viewModel.refreshForYou() },
                    trailingIcon = Icons.Rounded.Refresh,
                    trailingDescription = "Refresh",
                )
                Spacer(Modifier.height(16.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val items = state.forYouItems
                    itemsIndexed(items) { index, item ->
                        ShelfCard(item) { onPlayItems(items, index) }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            if (favoriteArtists.isNotEmpty()) {
                SectionHeader(if (hasHistory) "Your favorite artists" else "Artists to explore")
                Spacer(Modifier.height(16.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(favoriteArtists) { artist ->
                        FavoriteArtistCircle(artist) { artist.onClick() }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // Your year in music: stats banner into Library (adapted Deezer Year promo;
            // Doze has local stats there, no quiz/recap backend to fake). QA-11: only
            // after a meaningful listening threshold (>=10 distinct songs or >=30 min).
            val distinctPlayed = state.recentEvents.map { it.songId }.toSet().size
            val totalListenedMs = state.recentEvents.sumOf { it.durationMs }
            if (distinctPlayed >= 10 || totalListenedMs >= 30 * 60 * 1000L) {
                YearMusicBanner { onOpenLibrary() }
                Spacer(Modifier.height(32.dp))
            }

            // Play how you feel: gradient "Your mix" circle (most-played queue) plus
            // mood circles matched from the real category list by keyword.
            val mixItems = state.mostPlayedItems
                .ifEmpty { state.jumpBackItems }
                .ifEmpty { state.browseItems.filter { it.isPlayable } }
            // QA-25 root cause: category rows share a browseId and differ by params,
            // so distinctBy(browseId) collapsed every mood after the first match
            // (Party). Distinct by browseId+params, and match title stems
            // ("energ" catches "Energize", which "energy" does not).
            val moodKeywords = listOf(
                "happy", "party", "workout", "chill", "relax", "focus", "energ", "romance", "sleep", "commute",
            )
            val moodCategories = moodKeywords.mapNotNull { keyword ->
                state.categories.flatMap { it.items }
                    .firstOrNull { it.title.contains(keyword, ignoreCase = true) }
            }.distinctBy { "${it.browseId}/${it.params}" }
            if (mixItems.isNotEmpty() || moodCategories.isNotEmpty()) {
                SectionHeader("Play how you feel")
                Spacer(Modifier.height(16.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (mixItems.isNotEmpty()) {
                        item {
                            MoodCircle(
                                label = if (hasHistory) "Your mix" else "Fresh mix",
                                gradient = true,
                                onClick = {
                                    onPlayItems(mixItems, 0)
                                },
                            )
                        }
                    }
                    items(moodCategories.take(4)) { category ->
                        MoodCircle(
                            label = category.title,
                            gradient = false,
                            tint = category.colorArgb?.let { Color(it.toInt()) }
                                ?: MaterialTheme.colorScheme.primary,
                            onClick = { onOpenCategory(category) },
                        )
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // Jump back in: wide cards with two compact rows each (Deezer "Mixes" pattern).
            if (state.jumpBackItems.isNotEmpty()) {
                SectionHeader("Jump back in", "Pick up where you left off")
                Spacer(Modifier.height(16.dp))
                val jumpBack = state.jumpBackItems
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(jumpBack.take(8).chunked(2)) { pair ->
                        WideSongCard(pair) { item -> playOrNotify(jumpBack, indexIn(jumpBack, item)) }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // Recommended from the live browse feed: large square cards.
            SectionHeader("Recommended for you", "Fresh picks from the home feed")
            Spacer(Modifier.height(16.dp))
            if (state.browseError != null && state.browseItems.isEmpty()) {
                ErrorState(state.browseError) { viewModel.load() }
            } else if (state.browseItems.isNotEmpty()) {
                val recommended = state.browseItems
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(recommended) { item ->
                        ShelfCard(item, cardWidth = 188.dp) {
                            playOrNotify(recommended, indexIn(recommended, item))
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))

            // Most played (local stats): shelf of square cards.
            if (state.mostPlayedItems.isNotEmpty()) {
                val mostPlayed = state.mostPlayedItems
                SectionHeader("Most played", "Your top songs by listening time")
                Spacer(Modifier.height(16.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(mostPlayed) { item ->
                        ShelfCard(item, cardWidth = 168.dp) {
                            playOrNotify(mostPlayed, indexIn(mostPlayed, item))
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // 100% for you: black-header artist cards (Deezer pattern), from favorite
            // artists. QA-11: only artists actually played locally (plays > 0) — a
            // "100%" badge over generic feed content would be a false claim.
            val playedByArtist = (state.mostPlayedItems + state.jumpBackItems)
                .groupingBy { it.artist.lowercase() }.eachCount()
            val hundredArtists = favoriteArtists
                .filter { (playedByArtist[it.name.lowercase()] ?: 0) > 0 }
                .take(6)
            if (hundredArtists.isNotEmpty()) {
                SectionHeader("100% for you", "More from the artists you love")
                Spacer(Modifier.height(16.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(hundredArtists) { artist ->
                        val plays = playedByArtist[artist.name.lowercase()] ?: 0
                        val subtitle = if (plays == 1) "1 song you played" else "$plays songs you played"
                        HundredPercentCard(artist, subtitle) { artist.onClick() }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // Made for you: pastel artist cards with overlapping photo circles and a
            // "Featuring <song titles>" caption (Deezer pattern). Songs per artist come
            // from history + browse; tapping plays that artist's queue.
            run {
                val songsByArtist = (state.mostPlayedItems + state.jumpBackItems + state.browseItems)
                    .distinctBy { it.id.ifBlank { it.title + it.artist } }
                    .groupBy { it.artist.trim().lowercase() }
                // QA-11: require >=2 distinct artworks so cards are not empty slabs.
                val madeForYou = favoriteArtists
                    .filter { artist ->
                        val songs = songsByArtist[artist.name.lowercase()].orEmpty()
                        songs.any { s -> s.isPlayable } &&
                                songs.mapNotNull { it.thumbnailUrl }.distinct().size >= 2
                    }
                    .take(4)
                if (madeForYou.isNotEmpty()) {
                    SectionHeader("Made for you")
                    Spacer(Modifier.height(16.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(madeForYou) { index, artist ->
                            val songs = songsByArtist[artist.name.lowercase()].orEmpty()
                            MadeForYouCard(artist, songs, pastelIndex = index) {
                                val playable = songs.filter { it.isPlayable }
                                if (playable.isNotEmpty()) onPlayItems(playable, 0) else artist.onClick()
                            }
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }
            }

            // Playlists you love: local playlists as 2x2 collage cards (Deezer pattern).
            if (state.playlists.isNotEmpty()) {
                SectionHeader(
                    "Playlists you love",
                    "Playlists you created",
                    onTrailingClick = { onOpenLibrary() },
                )
                Spacer(Modifier.height(16.dp))
                val thumbsByPlaylist = state.previewThumbs.groupBy(
                    keySelector = { it.playlistId },
                    valueTransform = { it.thumbnailUrl },
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(state.playlists) { playlist ->
                        PlaylistHomeCard(
                            name = playlist.name,
                            songCount = playlist.songCount,
                            thumbs = thumbsByPlaylist[playlist.id].orEmpty().take(4),
                        ) { onOpenPlaylist(playlist.id) }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // Since you like <top artist>: huge circles of related artists (loaded by
            // HomeViewModel from that artist's Related shelf). Hidden without history.
            if (state.sinceYouLikeItems.isNotEmpty() && !state.sinceYouLikeArtist.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircleArtwork(state.sinceYouLikeThumb, 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Since you like",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = state.sinceYouLikeArtist.orEmpty(),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(state.sinceYouLikeItems) { item ->
                        FavoriteArtistCircle(
                            FavoriteArtist(item.title, item.thumbnailUrl) { onOpenArtist(item) },
                            width = 132.dp,
                        ) { onOpenArtist(item) }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }

            // Categories (A2): large solid-color cards in a horizontal row (Deezer
            // "Best of per genre" pattern); caption below is the API group title.
            if (state.categories.isNotEmpty()) {
                SectionHeader("Moods and genres", "Browse by mood or genre")
                Spacer(Modifier.height(16.dp))
                val categoryCards = state.categories.flatMap { group ->
                    group.items.map { category -> category to group.title }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(categoryCards) { (category, groupTitle) ->
                        GenreCard(category, groupTitle) { onOpenCategory(category) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Bold section header with an optional grey subtitle underneath (Deezer pattern).
 * [onTrailingClick] adds the ">" see-all chevron — only where a real destination
 * exists, never as decoration.
 */
@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector =
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
    trailingDescription: String = "See all",
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        if (onTrailingClick != null) {
            IconButton(onClick = onTrailingClick) {
                Icon(
                    trailingIcon,
                    contentDescription = trailingDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
    if (subtitle != null) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A favorite artist entry: display name, representative artwork, and tap behavior. */
private class FavoriteArtist(
    val name: String,
    val thumbnailUrl: String?,
    val browseId: String? = null,
    val onClick: () -> Unit,
)

/** Circular artwork (artist photo/song art) with sharp-variant attempt and fallback. */
@Composable
private fun CircleArtwork(url: String?, size: Dp, modifier: Modifier = Modifier) {
    var displayUrl by remember(url) { mutableStateOf(highResArtworkUrl(url)) }
    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(displayUrl).crossfade(true).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onError = { if (displayUrl != url) displayUrl = url },
            modifier = modifier.size(size).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    } else {
        Box(
            modifier = modifier.size(size).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    }
}

/** Circular artist photo with the name centered underneath (two lines reserved). */
@Composable
private fun FavoriteArtistCircle(artist: FavoriteArtist, width: Dp = 88.dp, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(width)
            .semantics(mergeDescendants = true) { contentDescription = artist.name }
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircleArtwork(artist.thumbnailUrl, width)
        Spacer(Modifier.height(10.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(44.dp),
        )
    }
}

/**
 * Wide rounded card holding up to two compact song rows (small artwork, title,
 * artist), Deezer "Mixes inspired by..." style. Tapping a row plays it.
 */
@Composable
private fun WideSongCard(items: List<SongItem>, onPlay: (SongItem) -> Unit) {
    Column(
        modifier = Modifier.width(300.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { item ->
            // QA-33: now-playing highlight matches SongRow behaviour.
            val isCurrent = LocalNowPlayingInfo.current.songId != null &&
                    item.id.isNotBlank() && item.id == LocalNowPlayingInfo.current.songId
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = buildString {
                            append(item.title)
                            if (item.displaySubtitle.isNotBlank()) {
                                append(" by ${item.displaySubtitle}")
                            }
                            if (isCurrent) append(", now playing")
                        }
                    }
                    .clickable { onPlay(item) }
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkImage(item.thumbnailUrl, 56.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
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
            }
        }
    }
}

/** Square artwork card with bold title/artist below (Recommended and Most played shelves). */
@Composable
private fun ShelfCard(item: SongItem, cardWidth: Dp = 168.dp, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(cardWidth).clip(RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    append(item.title)
                    if (item.displaySubtitle.isNotBlank()) append(" by ${item.displaySubtitle}")
                }
            }
            .clickable { onClick() }
    ) {
        ArtworkImage(item.thumbnailUrl, cardWidth)
        Spacer(Modifier.height(8.dp))
        // QA-12: 3dp start gutter so the first glyph is never clipped by the card clip.
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp),
        )
        if (item.displaySubtitle.isNotBlank()) {
            Text(
                text = item.displaySubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 3.dp),
            )
        }
    }
}

/** Teal-gradient stats banner into Library (adapted Deezer Year promo card). */
@Composable
private fun YearMusicBanner(onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(20.dp))
            .background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                )
            )
            .clickable { onClick() }
            .padding(20.dp),
    ) {
        Icon(
            MusicNoteIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.35f),
            modifier = Modifier.size(72.dp).align(Alignment.CenterEnd),
        )
        Column(modifier = Modifier.align(Alignment.CenterStart)) {
            Text(
                text = "Your year in music",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "See your most played songs and artists",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f),
            )
        }
    }
}

/** Big mood circle: gradient "Your mix" (play icon) or a solid category circle (note icon). */
@Composable
private fun MoodCircle(
    label: String,
    gradient: Boolean,
    tint: Color = Color.Unspecified,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.width(84.dp)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(84.dp).clip(CircleShape)
                .then(
                    if (gradient) {
                        Modifier.background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary,
                                )
                            )
                        )
                    } else {
                        Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (gradient) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(40.dp),
                )
            } else {
                Icon(
                    MusicNoteIcon,
                    contentDescription = null,
                    tint = if (tint == Color.Unspecified) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        tint
                    },
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(44.dp),
        )
    }
}

/** "100% <artist>" card: black header strip over full-bleed artwork (Deezer pattern). */
@Composable
private fun HundredPercentCard(artist: FavoriteArtist, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(188.dp).clip(RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) { contentDescription = "100% ${artist.name}" }
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(40.dp).background(Color.Black)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "100%",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ArtworkImage(artist.thumbnailUrl, 188.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "100% ${artist.name}",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp),
        )
    }
}

/** Luminance-based readable foreground (dark text on light fills, white on dark). */
private fun readableForeground(bg: Color): Color {
    val luminance = 0.299 * ((bg.red * 255f)).toDouble() +
            0.587 * ((bg.green * 255f)).toDouble() +
            0.114 * ((bg.blue * 255f)).toDouble()
    return if (luminance > 150.0) Color(0xFF101A18) else Color.White
}

/**
 * "Made for you" pastel artist card (Deezer pattern): bold artist name top-left on
 * an artwork-tinted pastel, overlapping circular song artworks along the bottom,
 * DOZE wordmark bottom-right, and a "Featuring <song titles>" caption below.
 */
@Composable
private fun MadeForYouCard(
    artist: FavoriteArtist,
    songs: List<SongItem>,
    pastelIndex: Int,
    onClick: () -> Unit,
) {
    val dominant = rememberDominantColor(artist.thumbnailUrl)
    val pastelFallbacks = listOf(
        Color(0xFFD2C2FF), Color(0xFFB3BDF5), Color(0xFFC2E8D8), Color(0xFFF6C9A0),
    )
    val bg = dominant?.let { lerp(it, Color.White, 0.62f) }
        ?: pastelFallbacks[pastelIndex % pastelFallbacks.size]
    val fg = readableForeground(bg)
    val thumbs = songs.mapNotNull { it.thumbnailUrl?.takeIf { url -> url.isNotBlank() } }
        .distinct().take(3)
        .ifEmpty { listOfNotNull(artist.thumbnailUrl) }
    val featuring = songs.take(3).joinToString(", ") { it.title }
    Column(
        modifier = Modifier.width(176.dp).clip(RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    append(artist.name)
                    if (featuring.isNotBlank()) append(". Featuring $featuring")
                }
            }
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(16.dp))
                .background(bg)
                .padding(16.dp),
        ) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.headlineSmall,
                color = fg,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart),
            )
            Box(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(72.dp)
            ) {
                thumbs.forEachIndexed { index, url ->
                    CircleArtwork(
                        url, 68.dp,
                        Modifier.align(Alignment.CenterStart).offset(x = (index * 46).dp),
                    )
                }
            }
            Text(
                text = "DOZE",
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.8f),
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
        if (featuring.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Featuring $featuring",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 3.dp),
            )
        }
    }
}

/** Local playlist card with 2x2 artwork collage, name, and song count (Deezer pattern). */
@Composable
private fun PlaylistHomeCard(
    name: String,
    songCount: Int,
    thumbs: List<String?>,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.width(168.dp).clip(RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    append(name)
                    append(", playlist, ")
                    append(if (songCount == 1) "1 song" else "$songCount songs")
                }
            }
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbs.isEmpty()) {
                Icon(
                    MusicNoteIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(44.dp),
                )
            } else if (thumbs.size == 1) {
                PlaylistCollageCell(thumbs[0], Modifier.fillMaxSize())
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    thumbs.chunked(2).take(2).forEach { rowThumbs ->
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            rowThumbs.forEach { url ->
                                PlaylistCollageCell(url, Modifier.weight(1f).fillMaxSize())
                            }
                            if (rowThumbs.size == 1) {
                                Box(
                                    modifier = Modifier.weight(1f).fillMaxSize()
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp),
        )
        Text(
            text = if (songCount == 1) "1 song" else "$songCount songs",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 3.dp),
        )
    }
}

/** One playlist collage cell: cropped artwork with sharp-variant attempt and fallback. */
@Composable
private fun PlaylistCollageCell(url: String?, modifier: Modifier = Modifier) {
    if (url.isNullOrBlank()) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        return
    }
    var displayUrl by remember(url) { mutableStateOf(highResArtworkUrl(url)) }
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(displayUrl).crossfade(true).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onError = { if (displayUrl != url) displayUrl = url },
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

/**
 * Large solid-color category card (server leftStripeColor), Deezer "Best of per
 * genre" pattern: big bold title inside the card, group title as caption below.
 * Text contrast picked by luminance.
 */
@Composable
private fun GenreCard(
    category: com.doze.core.CategoryItem,
    groupTitle: String?,
    onClick: () -> Unit,
) {
    val bg = category.colorArgb?.let { Color(it.toInt()) }
        ?: MaterialTheme.colorScheme.surfaceVariant
    val fg = readableForeground(bg)
    Column(
        modifier = Modifier.width(160.dp).clip(RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    append(category.title)
                    if (!groupTitle.isNullOrBlank()) append(", $groupTitle")
                }
            }
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(16.dp))
                .background(bg)
                .padding(16.dp),
        ) {
            Text(
                text = category.title,
                style = MaterialTheme.typography.headlineSmall,
                color = fg,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "DOZE",
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
        if (!groupTitle.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = groupTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 3.dp),
            )
        }
    }
}

// --- Android Studio previews (fake data, no artwork URLs) ---

private fun fakeSong(title: String, artist: String) = SongItem(
    id = title,
    title = title,
    subtitle = artist,
    thumbnailUrl = null,
)

@Preview(showBackground = true, backgroundColor = 0xFF070D0C)
@Composable
private fun HomeSectionsPreview() {
    DozeTheme {
        Column(
            modifier = Modifier.background(MaterialTheme.colorScheme.background).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column {
                SectionHeader("Your favorite artists")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    FavoriteArtistCircle(FavoriteArtist("Sia", null) {}, onClick = {})
                    FavoriteArtistCircle(FavoriteArtist("Childish Gambino", null) {}, onClick = {})
                    FavoriteArtistCircle(FavoriteArtist("Shawn Mendes", null) {}, onClick = {})
                }
            }
            Column {
                SectionHeader("Jump back in", "Pick up where you left off")
                Spacer(Modifier.height(16.dp))
                WideSongCard(
                    listOf(
                        fakeSong("Lucid Dreams", "Juice WRLD"),
                        fakeSong("Flower In A Hurricane", "John Summit"),
                    )
                ) {}
            }
            Column {
                SectionHeader("Recommended for you", "Fresh picks from the home feed")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ShelfCard(fakeSong("Blinding Lights", "The Weeknd"), cardWidth = 188.dp) {}
                    ShelfCard(fakeSong("As It Was", "Harry Styles"), cardWidth = 188.dp) {}
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF070D0C)
@Composable
private fun HomeMoreSectionsPreview() {
    DozeTheme {
        Column(
            modifier = Modifier.background(MaterialTheme.colorScheme.background).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            YearMusicBanner {}
            Column {
                SectionHeader("Play how you feel")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MoodCircle("Your mix", gradient = true) {}
                    MoodCircle("Happy", gradient = false) {}
                    MoodCircle("Workout", gradient = false) {}
                }
            }
            Column {
                SectionHeader("100% for you", "More from the artists you love")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    HundredPercentCard(FavoriteArtist("Juice WRLD", null) {}, "5 songs you played") {}
                }
            }
            Column {
                SectionHeader("Made for you")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MadeForYouCard(
                        FavoriteArtist("Ed Sheeran", null) {},
                        listOf(
                            fakeSong("Shape of You", "Ed Sheeran"),
                            fakeSong("Perfect", "Ed Sheeran"),
                            fakeSong("Castle on the Hill", "Ed Sheeran"),
                        ),
                        pastelIndex = 0,
                    ) {}
                }
            }
            Column {
                SectionHeader("Playlists you love", "Playlists you created")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PlaylistHomeCard("Late night", 12, listOf(null, null, null)) {}
                }
            }
            Column {
                SectionHeader("Moods and genres", "Browse by mood or genre")
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    GenreCard(
                        com.doze.core.CategoryItem("Pop", "MPREb_test", colorArgb = 0xFFB7C9FF),
                        "Genres",
                    ) {}
                }
            }
        }
    }
}
