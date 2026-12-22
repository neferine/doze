package com.doze.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.doze.core.SongItem

/**
 * Shared song actions sheet (playlist rows and any other host): artwork, title
 * and artist on top, then one row per action. A row is hidden when the host
 * does not provide its callback, so the same sheet serves every screen.
 * Every action closes the sheet after running.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongActionsSheet(
    song: SongItem,
    onDismiss: () -> Unit,
    isLiked: Boolean = false,
    isDownloaded: Boolean = false,
    isDownloading: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onRemoveDownload: (() -> Unit)? = null,
    onOpenAlbum: (() -> Unit)? = null,
    onOpenArtist: (() -> Unit)? = null,
    onBlockSong: (() -> Unit)? = null,
    onBlockArtist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtworkImage(song.thumbnailUrl, 56.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (song.displaySubtitle.isNotBlank()) {
                        Text(
                            text = song.displaySubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

            if (onToggleLike != null) {
                SheetAction(
                    icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    label = if (isLiked) "Liked Songs" else "Like",
                    tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                ) { onToggleLike(); onDismiss() }
            }
            if (onAddToPlaylist != null) {
                SheetAction(icon = Icons.Filled.Add, label = "Add to playlist") {
                    onAddToPlaylist(); onDismiss()
                }
            }
            if (onPlayNext != null) {
                SheetAction(icon = SkipNextIcon, label = "Play next") { onPlayNext(); onDismiss() }
            }
            if (onAddToQueue != null) {
                SheetAction(icon = QueueIcon, label = "Add to Queue") { onAddToQueue(); onDismiss() }
            }
            when {
                isDownloading -> SheetAction(
                    icon = DownloadIcon,
                    label = "Downloading...",
                    enabled = false,
                ) {}
                isDownloaded && onRemoveDownload != null -> SheetAction(
                    icon = DownloadIcon,
                    label = "Remove download",
                ) { onRemoveDownload(); onDismiss() }
                !isDownloaded && onDownload != null -> SheetAction(
                    icon = DownloadIcon,
                    label = "Download",
                ) { onDownload(); onDismiss() }
            }
            if (onOpenAlbum != null) {
                SheetAction(icon = MusicNoteIcon, label = "Go to album") { onOpenAlbum(); onDismiss() }
            }
            if (onOpenArtist != null) {
                SheetAction(icon = Icons.Filled.Person, label = "Go to artist") { onOpenArtist(); onDismiss() }
            }
            if (onBlockSong != null) {
                SheetAction(icon = BlockIcon, label = "Block this song") { onBlockSong(); onDismiss() }
            }
            if (onBlockArtist != null) {
                SheetAction(icon = BlockIcon, label = "Don't play this artist") {
                    onBlockArtist(); onDismiss()
                }
            }
            if (onRemoveFromPlaylist != null) {
                SheetAction(
                    icon = Icons.Filled.Delete,
                    label = "Remove from this playlist",
                    tint = MaterialTheme.colorScheme.error,
                ) { onRemoveFromPlaylist(); onDismiss() }
            }
        }
    }
}

/** One tappable row in the actions sheet. */
@Composable
private fun SheetAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    val color = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val rowModifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = (if (enabled) rowModifier.clickable(onClick = onClick) else rowModifier)
            .padding(vertical = 14.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color)
        Spacer(Modifier.width(16.dp))
        Text(text = label, style = MaterialTheme.typography.titleMedium, color = color)
    }
}
