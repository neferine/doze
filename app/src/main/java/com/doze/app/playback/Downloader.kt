package com.doze.app.playback

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSpec
import com.doze.app.data.DownloadEntity
import com.doze.app.data.DozeDatabase
import com.doze.app.data.SongEntity
import com.doze.core.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * The audio file lives in `filesDir/streams/<songId>.<webm|m4a>`; `downloads` in Room indexes it for
 * the Downloads list. Playback goes through the same fake-URI resolver, which serves the local file
 * when it exists (see ResolvingDataSource), so a download also keeps working offline.
 */
class Downloader(
    private val context: Context,
    private val resolver: StreamResolver,
    private val database: DozeDatabase,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Song ids currently downloading (UI can show a spinner).
     */
    private val _inFlight = MutableStateFlow<Set<String>>(emptySet())
    val inFlight: StateFlow<Set<String>> = _inFlight

    /**
     * Short user-facing result messages ("Downloaded X", "Download failed: X").
     */
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events

    /**
     * Start downloading [song] (no-op when already downloading).
     */
    fun download(song: SongItem) {
        if (song.id.isBlank() || _inFlight.value.contains(song.id)) return
        val existing = localFile(context, song.id)
        if (existing != null) {
            // File already on disk (e.g. the index row was lost): re-index, don't re-fetch.
            scope.launch {
                runCatching {
                    indexDownload(
                        song, existing, existing.length(),
                        if (existing.extension == "m4a") "audio/mp4" else "audio/webm",
                    )
                }
            }
            return
        }
        _inFlight.value = _inFlight.value + song.id
        scope.launch {
            val dir = streamsDir(context).apply { mkdirs() }
            val tmp = File(dir, "${song.id}.part")
            try {
                val format = resolver.resolve(song.id).format
                val ext = if (format.mimeType.startsWith("audio/mp4")) "m4a" else "webm"
                val dest = File(dir, "${song.id}.$ext")
                val source = ResolvingDataSourceFactory(resolver) { id ->
                    if (id == song.id) null else localFile(context, id)
                }.createDataSource()
                source.open(DataSpec(Uri.parse(song.id)))
                var total = 0L
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = source.read(buffer, 0, buffer.size)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        total += read
                    }
                }
                source.close()
                if (dest.exists()) dest.delete()
                check(tmp.renameTo(dest)) { "Could not store the download" }
                indexDownload(song, dest, total, format.mimeType)
                _events.emit("Downloaded ${song.title}")
            } catch (e: Exception) {
                tmp.delete()
                _events.emit("Download failed: ${song.title}")
            } finally {
                _inFlight.value = _inFlight.value - song.id
            }
        }
    }

    /**
     * Catalogue the song and write the downloads index row for [file].
     */
    private suspend fun indexDownload(song: SongItem, file: File, bytes: Long, mimeType: String) {
        database.songDao().upsert(
            SongEntity(
                songId = song.id,
                title = song.title,
                artistName = song.displaySubtitle,
                thumbnailUrl = song.thumbnailUrl,
                durationMs = song.durationMs,
                updatedAtMs = System.currentTimeMillis(),
            )
        )
        database.downloadDao().insert(
            DownloadEntity(
                songId = song.id,
                filePath = file.absolutePath,
                mimeType = mimeType,
                bytes = bytes,
                downloadedAtMs = System.currentTimeMillis(),
            )
        )
    }

    /**
     * Delete one download's file and index row.
     */
    fun remove(songId: String) {
        scope.launch {
            runCatching {
                database.downloadDao().byId(songId)?.let { File(it.filePath).delete() }
                database.downloadDao().remove(songId)
            }
        }
    }

    companion object {
        /**
         * Directory holding downloaded audio files.
         */
        fun streamsDir(context: Context): File = File(context.filesDir, "streams")

        /**
         * Local audio file for [songId], if downloaded (either container extension).
         */
        fun localFile(context: Context, songId: String): File? =
            listOf("webm", "m4a")
                .map { File(streamsDir(context), "$songId.$it") }
                .firstOrNull { it.exists() }
    }
}
