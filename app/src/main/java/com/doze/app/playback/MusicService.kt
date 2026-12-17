package com.doze.app.playback

import android.os.Bundle
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.doze.app.data.AppContainer
import com.doze.app.data.DozeDatabase
import com.doze.app.data.PlayEventEntity
import com.doze.core.SongItem
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns ExoPlayer + the media session (M2 playback core).
 * Background playback and lock-screen/notification controls come from MediaLibraryService:
 * while playing, Android shows the media notification automatically.
 * Extractors: ProgressiveMediaSource's defaults already include Matroska (webm/opus)
 * and FragmentedMp4 (m4a) — see docs/features/player.md.
 * Note Media3 1.5.1 API: the session type is nested — MediaLibraryService.MediaLibrarySession.
 */
class MusicService : MediaLibraryService() {

    private var session: MediaLibraryService.MediaLibrarySession? = null
    private var player: ExoPlayer? = null
    private lateinit var container: AppContainer
    private val statsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Custom session command behind the notification heart button. */
    private val likeCommand = SessionCommand(ACTION_LIKE, Bundle.EMPTY)

    /** Liked song ids mirrored from Room, so the heart state needs no DB read on the main thread. */
    private var likedIds: Set<String> = emptySet()

    // Stats tracking: accumulate actual playing time per song; log an event at >=30s (M3 Library).
    private var statsSongId: String? = null
    private var statsTitle: String = ""
    private var statsSubtitle: String = ""
    private var statsThumbnail: String? = null
    private var statsAccumulatedMs: Long = 0
    private var statsSegmentStartMs: Long? = null

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        val resolver = StreamResolver(
            qualityProvider = { container.audioQuality() },
        )
        // Persistent chunk cache in front of the network resolver: downloaded
        // regions (the seek bar's white buffered segment) survive seeks, track
        // changes and restarts instead of being re-fetched (and re-failing at
        // segment boundaries) every time.
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(PlayerCacheHolder.get(this))
            // A5: downloaded songs are served from disk (offline) ahead of any streaming.
            .setUpstreamDataSourceFactory(
                ResolvingDataSourceFactory(resolver) { songId -> Downloader.localFile(this, songId) }
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // Bigger AudioTrack buffer (750ms of audio): the default (~250ms) pops when the
        // renderer thread is delayed (GC, disk cache writes, network windows), heard as
        // rhythmic crackle. Latency cost is irrelevant for music.
        val bufferSizeProvider = DefaultAudioSink.AudioTrackBufferSizeProvider {
                minBufferSize, pcmFrameSize, sampleRate, _, _, bufferSizeIncrement, _ ->
            val target = maxOf(minBufferSize.toLong(), pcmFrameSize.toLong() * sampleRate * 3L / 4L)
            if (bufferSizeIncrement > 0) {
                (((target + bufferSizeIncrement - 1) / bufferSizeIncrement) * bufferSizeIncrement).toInt()
            } else {
                target.toInt()
            }
        }
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioTrackBufferSizeProvider(bufferSizeProvider)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory(cacheDataSourceFactory))
            .setRenderersFactory(renderersFactory)
            .build()
        exoPlayer.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true, // handle audio focus (pause on calls/other apps)
        )
        exoPlayer.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // UI shows its own message via controller listener; log the cause here for logcat.
                Log.e(TAG, "Playback error: ${error.errorCodeName}: ${error.message}", error.cause)
            }
        })
        exoPlayer.addListener(statsListener())
        player = exoPlayer
        val callback = object : MediaLibraryService.MediaLibrarySession.Callback {
            /** Keep the defaults (transport + library browsing) and expose the like command. */
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult =
                MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                            .buildUpon()
                            .add(likeCommand)
                            .build()
                    )
                    .build()

            /** Notification heart tap: toggle the like for the track being played. */
            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_LIKE) {
                    toggleLikeCurrentSong()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }
        session = MediaLibraryService.MediaLibrarySession.Builder(this, exoPlayer, callback)
            // Notification/lock-screen artwork: sharpened urls from PlayerConnection, with a
            // known-good fallback when the requested variant does not exist.
            .setBitmapLoader(CacheBitmapLoader(ArtworkBitmapLoader(DataSourceBitmapLoader(this))))
            .build()
        // Heart state follows the likes table (changed here or anywhere in the UI).
        statsScope.launch {
            container.likeDao.observeLikedIds()
                .catch { }
                .collect { ids ->
                    likedIds = ids.toSet()
                    withContext(Dispatchers.Main) { updateLikeButton() }
                }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibraryService.MediaLibrarySession? = session

    private fun statsListener() = object : androidx.media3.common.Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            if (playing) {
                statsSegmentStartMs = System.currentTimeMillis()
            } else {
                accumulateSegment()
            }
        }

        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            finishCurrentSong()
            val metadata = mediaItem?.mediaMetadata
            statsSongId = mediaItem?.requestMetadata?.mediaUri?.toString()
                ?: mediaItem?.localConfiguration?.uri?.toString()
            statsTitle = metadata?.title?.toString().orEmpty()
            statsSubtitle = metadata?.artist?.toString().orEmpty()
            statsThumbnail = metadata?.artworkUri?.toString()
            statsAccumulatedMs = 0
            statsSegmentStartMs = if (player?.isPlaying == true) System.currentTimeMillis() else null
            updateLikeButton()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == androidx.media3.common.Player.STATE_ENDED) finishCurrentSong()
        }
    }

    private fun accumulateSegment() {
        val start = statsSegmentStartMs ?: return
        statsAccumulatedMs += System.currentTimeMillis() - start
        statsSegmentStartMs = null
    }

    /** If the finished song played at least 30s, store a play event for Library stats. */
    private fun finishCurrentSong() {
        accumulateSegment()
        val songId = statsSongId
        val total = statsAccumulatedMs
        // Snapshot the metadata NOW: the coroutine below runs later, after the next
        // track's transition may already have overwritten these fields (titles were
        // being written one song ahead).
        val title = statsTitle
        val subtitle = statsSubtitle
        val thumbnail = statsThumbnail
        if (songId != null && total >= 30_000L) {
            val event = PlayEventEntity(
                songId = songId,
                title = title,
                subtitle = subtitle,
                thumbnailUrl = thumbnail,
                playedAtMs = System.currentTimeMillis(),
                durationMs = total,
            )
            val db = DozeDatabase.get(applicationContext)
            val dao = db.playEventDao()
            val trackDurationMs = runCatching { player?.duration }
                .getOrNull()?.takeIf { it > 0 && it != androidx.media3.common.C.TIME_UNSET }
            statsScope.launch {
                runCatching { dao.insert(event) }
                // A2: catalogue the played song so likes/playlists can reference it (FK target).
                runCatching {
                    db.songDao().upsert(
                        com.doze.app.data.SongEntity(
                            songId = songId,
                            title = title,
                            artistName = subtitle,
                            thumbnailUrl = thumbnail,
                            durationMs = trackDurationMs,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
            }
            Log.i(TAG, "Logged play event: $songId (${total}ms)")
        }
        statsSongId = null
        statsAccumulatedMs = 0
    }

    /** Refresh the notification heart: filled when the current track is liked. */
    private fun updateLikeButton() {
        val s = session ?: return
        val songId = s.player.currentMediaItem?.mediaId ?: return
        val liked = songId in likedIds
        s.setMediaButtonPreferences(
            listOf(
                CommandButton.Builder(
                    if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
                )
                    .setSessionCommand(likeCommand)
                    .setDisplayName(if (liked) "Unlike" else "Like")
                    .build()
            )
        )
    }

    /** Toggle the like for the current track (notification action); catalogues it first. */
    private fun toggleLikeCurrentSong() {
        val item = session?.player?.currentMediaItem ?: return
        val metadata = item.mediaMetadata
        val songId = item.mediaId.takeIf { it.isNotBlank() }
            ?: item.localConfiguration?.uri?.toString().orEmpty()
        if (songId.isBlank()) return
        val song = SongItem(
            id = songId,
            title = metadata.title?.toString().orEmpty(),
            subtitle = metadata.artist?.toString().orEmpty(),
            thumbnailUrl = metadata.artworkUri?.toString(),
            durationMs = metadata.extras?.getLong(PlayerConnection.EXTRA_DURATION_MS, -1L)
                ?.takeIf { it > 0 },
        )
        val currentlyLiked = songId in likedIds
        statsScope.launch {
            runCatching { container.libraryRepository.toggleLike(song, currentlyLiked) }
                .onFailure { Log.w(TAG, "Notification like toggle failed: ${it.message}") }
        }
    }

    override fun onDestroy() {
        statsScope.cancel()
        session?.run { release() }
        player?.release()
        PlayerCacheHolder.release()
        session = null
        player = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MusicService"

        /** Action of the custom session command used by the notification heart button. */
        const val ACTION_LIKE = "com.doze.app.action.LIKE"
    }
}
