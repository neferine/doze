package com.doze.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.doze.app.data.AppContainer
import com.doze.app.data.PlaylistWithCount
import com.doze.core.SongItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * "Saved in" sheet (A2; modal restyle 2026-12-22): lists local playlists with
 * their collage thumb (tap adds the song, cataloguing it first) and a check once
 * added, or creates a new playlist inline. A bottom sheet instead of the old
 * floating dialog, matching the reference player. Reports via [onAdded].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    container: AppContainer,
    song: SongItem,
    onDismiss: () -> Unit,
    onAdded: (String) -> Unit,
) {
    val repo = container.libraryRepository
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistWithCount>>(emptyList()) }
    var thumbs by remember { mutableStateOf<Map<Long, String?>>(emptyMap()) }
    var addedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        playlists = runCatching { repo.playlists.first() }.getOrDefault(emptyList())
        thumbs = runCatching {
            repo.playlistPreviews.first()
                .groupBy({ it.playlistId }, { it.thumbnailUrl })
                .mapValues { (_, urls) -> urls.firstOrNull() }
        }.getOrDefault(emptyMap())
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Saved in",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { creating = true; newName = "" }) {
                    Text("New playlist")
                }
            }

            if (creating) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(
                        enabled = newName.isNotBlank(),
                        onClick = {
                            val name = newName.trim()
                            scope.launch {
                                val id = runCatching { repo.createPlaylist(name) }.getOrNull()
                                if (id != null) {
                                    repo.addToPlaylist(id, song)
                                    onAdded("Added to $name")
                                }
                                creating = false
                                onDismiss()
                            }
                        },
                    ) { Text("Create") }
                    TextButton(onClick = { creating = false; newName = "" }) { Text("Cancel") }
                }
            }

            if (playlists.isEmpty()) {
                Text(
                    text = "No playlists yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                    items(playlists, key = { it.id }) { playlist ->
                        PlaylistPickerRow(
                            playlist = playlist,
                            thumbnailUrl = thumbs[playlist.id],
                            added = playlist.id in addedIds,
                            onClick = {
                                if (playlist.id in addedIds) return@PlaylistPickerRow
                                addedIds = addedIds + playlist.id
                                scope.launch {
                                    repo.addToPlaylist(playlist.id, song)
                                    onAdded("Added to ${playlist.name}")
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Button(onClick = onDismiss, shape = RoundedCornerShape(50)) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun PlaylistPickerRow(
    playlist: PlaylistWithCount,
    thumbnailUrl: String?,
    added: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnailUrl != null) {
                ArtworkImage(thumbnailUrl, 52.dp)
            } else {
                Icon(
                    MusicNoteIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (playlist.songCount == 1) "1 song" else "${playlist.songCount} songs",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = if (added) Icons.Filled.Check else Icons.Filled.Add,
            contentDescription = if (added) "Added" else "Add",
            tint = if (added) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
