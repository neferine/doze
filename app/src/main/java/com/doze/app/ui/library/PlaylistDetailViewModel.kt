package com.doze.app.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.doze.app.data.AppContainer
import com.doze.app.data.PlaylistEntity
import com.doze.app.data.SongEntity
import com.doze.app.data.toSongItem
import com.doze.core.SongItem
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

data class PlaylistDetailUiState(
    val playlist: PlaylistEntity? = null,
    val songs: List<SongEntity> = emptyList(),
    val loaded: Boolean = false,
    /** Songs on disk (any playlist) - the row check and header progress read these. */
    val downloadedIds: Set<String> = emptySet(),
    /** Songs queued for download or downloading right now (rings). */
    val downloadingIds: Set<String> = emptySet(),
) {
    /** Playable rows in playlist order. */
    val items: List<SongItem> get() = songs.map { it.toSongItem() }

    /** Downloads counted for THIS playlist only (a file is shared by every playlist). */
    val downloadedCount: Int get() = songs.count { it.songId in downloadedIds }

    val allDownloaded: Boolean get() = songs.isNotEmpty() && downloadedCount == songs.size

    val anyDownloading: Boolean get() = songs.any { it.songId in downloadingIds }
}

/** Local playlist detail state. entity + ordered songs from Room flows, edits via repository. */
class PlaylistDetailViewModel(
    private val container: AppContainer,
    private val playlistId: Long,
) : ViewModel() {
    var state by mutableStateOf(PlaylistDetailUiState())
        private set

    init {
        viewModelScope.launch {
            container.libraryRepository.playlist(playlistId)
                .catch { state = state.copy(loaded = true) }
                .collect { state = state.copy(playlist = it, loaded = true) }
        }
        viewModelScope.launch {
            container.libraryRepository.playlistSongs(playlistId)
                .catch { state = state.copy(loaded = true) }
                .collect { state = state.copy(songs = it, loaded = true) }
        }
        // Downloaded state lives in Room and updates live: a row's check appears
        // the moment its download is indexed, no refresh needed.
        viewModelScope.launch {
            container.database.downloadDao().observeIds()
                .catch { }
                .collect { state = state.copy(downloadedIds = it.toSet()) }
        }
        viewModelScope.launch {
            container.downloader.inFlight
                .collect { state = state.copy(downloadingIds = it) }
        }
    }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch { runCatching { container.libraryRepository.renamePlaylist(playlistId, trimmed) } }
    }

    fun delete() {
        viewModelScope.launch { runCatching { container.libraryRepository.deletePlaylist(playlistId) } }
    }

    fun move(fromPosition: Int, toPosition: Int) {
        viewModelScope.launch {
            runCatching {
                container.libraryRepository.moveInPlaylist(
                    playlistId,
                    fromPosition,
                    toPosition
                )
            }
        }
    }

    fun remove(songId: String) {
        viewModelScope.launch { runCatching { container.libraryRepository.removeFromPlaylist(playlistId, songId) } }
    }

    // ---- Downloads ----

    fun download(song: SongItem) {
        container.downloader.download(song)
    }

    /** Queue every song of this playlist that is not stored or already queued. */
    fun downloadMissing() {
        val missing = state.items.filter {
            it.id.isNotBlank() && it.id !in state.downloadedIds && it.id !in state.downloadingIds
        }
        if (missing.isEmpty()) return
        container.downloader.downloadAll(missing)
    }

    fun removeDownload(songId: String) {
        container.downloader.remove(songId)
    }

    /**
     * Remove the stored copies of this playlist's songs. A downloaded file is
     * shared by every playlist, so this affects all of them. Disabled while
     * downloads are in flight (a queued one would finish and re-add its row).
     */
    fun removeAllDownloads() {
        if (state.anyDownloading) return
        state.songs
            .filter { it.songId in state.downloadedIds }
            .forEach { container.downloader.remove(it.songId) }
    }
}
