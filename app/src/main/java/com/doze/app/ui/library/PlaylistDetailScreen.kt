package com.doze.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.doze.app.data.AppContainer
import com.doze.app.data.SongEntity
import com.doze.app.data.toSongItem
import com.doze.app.ui.components.ArtworkImage
import com.doze.app.ui.components.CollapsingTopBar
import com.doze.app.ui.components.ConfirmDialog
import com.doze.app.ui.components.DownloadIcon
import com.doze.app.ui.components.EmptyState
import com.doze.app.ui.components.LoadingState
import com.doze.app.ui.components.MusicNoteIcon
import com.doze.app.ui.components.ShuffleIcon
import com.doze.app.ui.components.SongActionsSheet
import com.doze.app.ui.components.SwipeToRemove
import com.doze.core.ItemKind
import com.doze.core.SongItem
import com.doze.core.highResArtworkUrl

/**
 * Local playlist detail (A2): Deezer-style collage header (first four covers), name with rename,
 * Play/Shuffle/Download actions, and the track list. Rows show a downloaded check (or a ring while
 * queued), a 3-dot actions sheet and swipe-to-remove - no drag handle for now (the queue reorders).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    container: AppContainer,
    playlistId: Long,
    onBack: () -> Unit,
    onPlayItems: (List<SongItem>, Int) -> Unit,
    onPlayShuffled: (List<SongItem>) -> Unit,
    onDeleted: () -> Unit,
    onFindSongs: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    onPlayNext: (SongItem) -> Unit = {},
    onAddToQueue: (SongItem) -> Unit = {},
    onAddToPlaylist: (SongItem) -> Unit = {},
    onOpenArtist: (SongItem) -> Unit = {},
    onOpenAlbum: (SongItem) -> Unit = {},
    onExcludeSong: (SongItem) -> Unit = {},
    onExcludeArtist: (String, String?) -> Unit = { _, _ -> },
    likedIds: Set<String> = emptySet(),
    onToggleLike: (SongItem) -> Unit = {},
) {
    val viewModel = remember(playlistId) { PlaylistDetailViewModel(container, playlistId) }
    val state = viewModel.state
    var showRename by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmRemoveDownloads by remember { mutableStateOf(false) }
    var actionsSong by remember { mutableStateOf<SongEntity?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val collapseAt = with(LocalDensity.current) { 220.dp.roundToPx() }
    val collapsed by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > collapseAt
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                // Insets come from the Scaffold content; the bottom padding keeps the
                // last rows clear of the floating mini-player.
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
            ) {
                item {
                    PlaylistHero(
                        title = state.playlist?.name ?: "Playlist",
                        songCount = state.songs.size,
                        thumbs = state.songs.take(4).map { it.thumbnailUrl },
                    )
                }
                item {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Spacer(Modifier.height(16.dp))
                        if (state.songs.isNotEmpty()) {
                            Row(
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(onClick = { onPlayItems(state.items, 0) }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play")
                                }
                                OutlinedButton(
                                    onClick = { onPlayShuffled(state.items.shuffled()) },
                                    enabled = state.songs.size > 1,
                                ) {
                                    Icon(ShuffleIcon, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Shuffle")
                                }
                                Spacer(Modifier.weight(1f))
                                DownloadStateButton(
                                    downloaded = state.downloadedCount,
                                    total = state.songs.size,
                                    downloading = state.anyDownloading,
                                    onClick = { viewModel.downloadMissing() },
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }

                if (!state.loaded) {
                    item {
                        Box(Modifier.padding(horizontal = 20.dp)) { LoadingState("Loading playlist...") }
                    }
                } else if (state.songs.isEmpty()) {
                    item {
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            EmptyState(
                                message = "No songs yet.\nAdd songs from search, Home, or an artist page.",
                                actionLabel = "Find songs",
                                onAction = onFindSongs,
                            )
                        }
                    }
                } else {
                    itemsIndexed(state.songs, key = { _, song -> song.songId }) { index, song ->
                        SwipeToRemove(
                            onRemove = {
                                viewModel.remove(song.songId)
                                onShowMessage("Removed ${song.title} from playlist")
                            },
                        ) {
                            PlaylistSongRow(
                                song = song,
                                downloaded = song.songId in state.downloadedIds,
                                downloading = song.songId in state.downloadingIds,
                                onPlay = { onPlayItems(state.items, index) },
                                onActions = { actionsSong = song },
                            )
                        }
                    }
                }
            }

            CollapsingTopBar(
                title = state.playlist?.name ?: "Playlist",
                collapsed = collapsed,
                onBack = onBack,
                modifier = Modifier.align(Alignment.TopStart),
                trailing = {
                    if (state.playlist != null) {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = "Playlist options",
                                tint = if (collapsed) MaterialTheme.colorScheme.onSurface else Color.White,
                            )
                        }
                    }
                },
            )
        }
    }

    if (showRename) {
        var name by remember { mutableStateOf(state.playlist?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.rename(name)
                        showRename = false
                    },
                    enabled = name.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) { Text("Cancel") }
            },
        )
    }

    if (showMenu) {
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            sheetState = sheetState,
        ) {
            PlaylistActionsSheet(
                name = state.playlist?.name ?: "Playlist",
                songCount = state.songs.size,
                thumbnailUrl = state.songs.firstOrNull()?.thumbnailUrl,
                hasSongs = state.songs.isNotEmpty(),
                downloadedCount = state.downloadedCount,
                allDownloaded = state.allDownloaded,
                anyDownloading = state.anyDownloading,
                onEdit = { showMenu = false; showRename = true },
                onAddSongs = { showMenu = false; onFindSongs() },
                onDownloadMissing = { showMenu = false; viewModel.downloadMissing() },
                onRemoveAllDownloads = { showMenu = false; confirmRemoveDownloads = true },
                onDelete = { showMenu = false; confirmDelete = true },
            )
        }
    }

    if (confirmDelete && state.playlist != null) {
        ConfirmDialog(
            title = "Delete \"${state.playlist?.name}\"?",
            message = "The songs stay in your library.",
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
                onDeleted()
            },
        )
    }

    if (confirmRemoveDownloads) {
        ConfirmDialog(
            title = "Remove all downloads?",
            message = "These songs will no longer be available offline - in this playlist or " +
                "any other: a downloaded file is shared by every playlist. You can download them again.",
            confirmLabel = "Remove",
            onDismiss = { confirmRemoveDownloads = false },
            onConfirm = {
                confirmRemoveDownloads = false
                viewModel.removeAllDownloads()
            },
        )
    }

    actionsSong?.let { song ->
        val item = song.toSongItem()
        val albumSeed = song.albumBrowseId?.let { albumId ->
            SongItem(
                id = "",
                title = song.albumTitle ?: item.title,
                subtitle = song.artistName,
                thumbnailUrl = song.thumbnailUrl,
                browseId = albumId,
                kind = ItemKind.ALBUM,
            )
        }
        SongActionsSheet(
            song = item,
            onDismiss = { actionsSong = null },
            isLiked = song.songId in likedIds,
            isDownloaded = song.songId in state.downloadedIds,
            isDownloading = song.songId in state.downloadingIds,
            onToggleLike = { onToggleLike(item) },
            onAddToPlaylist = { onAddToPlaylist(item) },
            onPlayNext = { onPlayNext(item) },
            onAddToQueue = { onAddToQueue(item) },
            onDownload = { viewModel.download(item) },
            onRemoveDownload = { viewModel.removeDownload(song.songId) },
            onOpenAlbum = albumSeed?.let { seed -> { onOpenAlbum(seed) } },
            onOpenArtist = song.artistName.takeIf { it.isNotBlank() }?.let { name ->
                {
                    onOpenArtist(
                        SongItem(
                            id = "",
                            title = name,
                            thumbnailUrl = song.thumbnailUrl,
                            kind = ItemKind.ARTIST,
                        )
                    )
                }
            },
            onBlockSong = { onExcludeSong(item) },
            onBlockArtist = song.artistName.takeIf { it.isNotBlank() }?.let { name ->
                { onExcludeArtist(name, song.thumbnailUrl) }
            },
            onRemoveFromPlaylist = {
                viewModel.remove(song.songId)
                onShowMessage("Removed ${song.title} from playlist")
            },
        )
    }
}

/**
 * One playlist row: artwork, title, artist, a downloaded check (or a ring while
 * queued/downloading) and the 3-dot actions button. Swipe removal is added by the caller.
 */
@Composable
private fun PlaylistSongRow(
    song: SongEntity,
    downloaded: Boolean,
    downloading: Boolean,
    onPlay: () -> Unit,
    onActions: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(song.thumbnailUrl, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    downloaded -> Icon(
                        Icons.Filled.Check,
                        contentDescription = "Downloaded",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    downloading -> CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (downloaded || downloading) Spacer(Modifier.width(6.dp))
                if (song.artistName.isNotBlank()) {
                    Text(
                        text = song.artistName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        IconButton(onClick = onActions) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Song options")
        }
    }
}

/**
 * Header download control: a ring whose arc is downloaded / total, turning into
 * a filled check when every song is stored. Tapping queues the missing ones.
 */
@Composable
private fun DownloadStateButton(
    downloaded: Int,
    total: Int,
    downloading: Boolean,
    onClick: () -> Unit,
) {
    val complete = total > 0 && downloaded >= total
    Box(
        modifier = Modifier.size(48.dp).clip(CircleShape)
            .clickable(enabled = !complete && total > 0, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (complete) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = "All songs downloaded",
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        } else {
            CircularProgressIndicator(
                progress = { if (total > 0) downloaded.toFloat() / total else 0f },
                modifier = Modifier.fillMaxSize(),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Icon(
                DownloadIcon,
                contentDescription = if (downloading) "Downloading playlist" else "Download playlist",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Full-bleed playlist hero: collage artwork, scrim, title and count (top bar is an overlay). */
@Composable
private fun PlaylistHero(
    title: String,
    songCount: Int,
    thumbs: List<String?>,
) {
    Box(
        modifier = Modifier.fillMaxWidth().height(300.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (thumbs.isEmpty()) {
            Icon(
                MusicNoteIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(56.dp),
            )
        } else if (thumbs.size == 1) {
            CollageArt(thumbs[0], Modifier.fillMaxSize())
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                thumbs.chunked(2).take(2).forEach { rowThumbs ->
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        rowThumbs.forEach { url -> CollageArt(url, Modifier.weight(1f).fillMaxSize()) }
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
        // Fade the artwork into the page and keep the overlaid text legible.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.35f),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.45f),
                        Color.Black.copy(alpha = 0.88f),
                    )
                )
            )
        )
        Column(
            modifier = Modifier.align(Alignment.BottomStart)
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = (if (songCount == 1) "1 song" else "$songCount songs") + " · By you",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.78f),
            )
        }
    }
}

/** Deezer-style actions sheet opened from the header overflow. */
@Composable
private fun PlaylistActionsSheet(
    name: String,
    songCount: Int,
    thumbnailUrl: String?,
    hasSongs: Boolean,
    downloadedCount: Int,
    allDownloaded: Boolean,
    anyDownloading: Boolean,
    onEdit: () -> Unit,
    onAddSongs: () -> Unit,
    onDownloadMissing: () -> Unit,
    onRemoveAllDownloads: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtworkImage(thumbnailUrl, 56.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = (if (songCount == 1) "1 song" else "$songCount songs") + " · By you",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        SheetAction(Icons.Filled.Edit, "Edit playlist", onClick = onEdit)
        SheetAction(Icons.Filled.Add, "Add songs", onClick = onAddSongs)
        SheetAction(
            DownloadIcon,
            "Download missing",
            enabled = hasSongs && !allDownloaded,
            onClick = onDownloadMissing,
        )
        if (downloadedCount > 0) {
            SheetAction(
                DownloadIcon,
                "Remove all downloads",
                // A queued download would finish and re-add its row after the wipe.
                enabled = !anyDownloading,
                tint = MaterialTheme.colorScheme.error,
                onClick = onRemoveAllDownloads,
            )
        }
        SheetAction(
            Icons.Filled.Delete,
            "Delete playlist",
            tint = MaterialTheme.colorScheme.error,
            onClick = onDelete,
        )
        Spacer(Modifier.height(8.dp))
    }
}

/** One tappable row in the playlist actions sheet. */
@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    val color = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 14.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color)
        Spacer(Modifier.width(16.dp))
        Text(text = label, style = MaterialTheme.typography.titleMedium, color = color)
    }
}

/** One collage cell with sharp-variant attempt and plain fallback. */
@Composable
private fun CollageArt(url: String?, modifier: Modifier = Modifier) {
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
