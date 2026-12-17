package com.doze.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import com.doze.app.ui.components.DownloadIcon
import com.doze.app.ui.components.DragHandleIcon
import com.doze.app.ui.components.MusicNoteIcon
import com.doze.app.ui.components.ShuffleIcon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.doze.app.data.AppContainer
import com.doze.app.data.toSongItem
import com.doze.app.ui.components.ArtworkImage
import com.doze.app.ui.components.BackButton
import com.doze.app.ui.components.ConfirmDialog
import com.doze.app.ui.components.EmptyState
import com.doze.app.ui.components.LoadingState
import com.doze.core.SongItem
import com.doze.core.highResArtworkUrl
import kotlin.math.roundToInt

/**
 * Local playlist detail (A2): Deezer-style collage header (first four covers), name with rename,
 * Play/Shuffle actions, and long-press drag-reorderable track rows with remove. Delete is two-tap.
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
) {
    val viewModel = remember(playlistId) { PlaylistDetailViewModel(container, playlistId) }
    val state = viewModel.state
    var showRename by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val itemHeightPx = with(LocalDensity.current) { 72.dp.toPx() }

    fun finishDrag() {
        val from = draggingIndex ?: return
        val steps = (dragOffsetY / itemHeightPx).roundToInt()
        val target = (from + steps).coerceIn(0, (state.songs.size - 1).coerceAtLeast(0))
        if (target != from) viewModel.move(from, target)
        draggingIndex = null
        dragOffsetY = 0f
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            // Insets come from the Scaffold content; the bottom padding keeps the
            // last rows clear of the floating mini-player.
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
        ) {
            item {
                // Back arrow on the left, playlist overflow (⋮) aligned to the right.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(onClick = onBack)
                    Spacer(Modifier.weight(1f))
                    if (state.playlist != null) {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Playlist options")
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                // Collage header: first four covers in a 2x2 mosaic.
                val thumbs = state.songs.take(4).map { it.thumbnailUrl }
                Box(
                    modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbs.isEmpty()) {
                        Icon(
                            MusicNoteIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(56.dp),
                        )
                    } else if (thumbs.size == 1) {
                        CollageArt(thumbs[0], Modifier.fillMaxSize())
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            thumbs.chunked(2).take(2).forEach { rowThumbs ->
                                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    rowThumbs.forEach { url ->
                                        CollageArt(url, Modifier.weight(1f).fillMaxSize())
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
                Spacer(Modifier.height(16.dp))
                Text(
                    text = state.playlist?.name ?: "Playlist",
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val count = state.songs.size
                Text(
                    text = if (count == 1) "1 song" else "$count songs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 3.dp),
                )
                Spacer(Modifier.height(16.dp))
                if (state.songs.isNotEmpty()) {
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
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
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Tap a song to play · Long-press and drag to reorder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            if (!state.loaded) {
                item { LoadingState("Loading playlist...") }
            } else if (state.songs.isEmpty()) {
                item {
                    EmptyState(
                        message = "No songs yet.\nAdd songs from search, Home, or an artist page.",
                        actionLabel = "Find songs",
                        onAction = onFindSongs,
                    )
                }
            } else {
                itemsIndexed(state.songs, key = { _, song -> song.songId }) { index, song ->
                    val item = song.toSongItem()
                    val isDragging = draggingIndex == index
                    Row(
                        modifier = Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .height(72.dp)
                            .zIndex(if (isDragging) 1f else 0f)
                            .offset { IntOffset(0, if (isDragging) dragOffsetY.roundToInt() else 0) }
                            .background(
                                color = if (isDragging) MaterialTheme.colorScheme.surfaceVariant
                                else androidx.compose.ui.graphics.Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .pointerInput(state.songs) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { draggingIndex = index; dragOffsetY = 0f },
                                    onDragEnd = { finishDrag() },
                                    onDragCancel = { draggingIndex = null; dragOffsetY = 0f },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetY += dragAmount.y
                                    },
                                )
                            }
                            .clickable { onPlayItems(state.items, index) }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            DragHandleIcon,
                            contentDescription = "Drag to reorder",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(36.dp),
                        )
                        ArtworkImage(song.thumbnailUrl, 48.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                        IconButton(onClick = {
                            viewModel.remove(song.songId)
                            onShowMessage("Removed ${song.title} from playlist")
                        }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Remove from playlist")
                        }
                    }
                }
            }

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

    // Overflow actions (Deezer pattern): edit, add songs, download, delete.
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
                onEdit = { showMenu = false; showRename = true },
                onAddSongs = { showMenu = false; onFindSongs() },
                onDownload = { showMenu = false; viewModel.downloadAll() },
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
}

/** Deezer-style actions sheet opened from the header overflow. */
@Composable
private fun PlaylistActionsSheet(
    name: String,
    songCount: Int,
    thumbnailUrl: String?,
    hasSongs: Boolean,
    onEdit: () -> Unit,
    onAddSongs: () -> Unit,
    onDownload: () -> Unit,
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
        SheetAction(DownloadIcon, "Download playlist", enabled = hasSongs, onClick = onDownload)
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
            .clip(RoundedCornerShape(12.dp))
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
