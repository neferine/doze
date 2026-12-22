package com.doze.app.playback

import com.doze.core.AudioFormat
import com.doze.core.AudioQuality
import com.doze.core.YouTube
import com.doze.core.YouTubeClient
import com.doze.core.pickAudioFormat
import kotlinx.coroutines.runBlocking
import java.io.IOException

/** A resolved, playable audio stream for a songId (+ the persona that served it, for diagnostics). */
data class ResolvedStream(val format: AudioFormat, val clientName: String? = null)

/**
 * Just-in-time stream resolving (M2/M5):
 * shared in-memory URL cache (absolute expiry) -> [YouTube.player] cascade -> [pickAudioFormat]
 * using the saved audio-quality preference -> cache.
 * The caches live in the companion object so Settings "Clear cache" can evict them
 * from the UI process side (same process as the service in v1).
 * Thread-safe enough for ExoPlayer's single loader thread + occasional reuse.
 */
class StreamResolver(
    private val youTube: YouTube = YouTube(),
    private val qualityProvider: suspend () -> AudioQuality = { AudioQuality.AUTO },
) {
    private data class CachedUrl(
        val url: String,
        val expiresAtMs: Long,
        val itag: Int,
        val contentLength: Long?,
        val clientName: String?,
    )

    /** Resolve [songId] to a playable format or throw [IOException] with a plain-English reason. */
    suspend fun resolve(
        songId: String,
        excludeClientNames: Set<String> = emptySet(),
        requireItag: Int? = null,
    ): ResolvedStream {
        val now = System.currentTimeMillis()
        urlCache[songId]?.let { cached ->
            if (now < cached.expiresAtMs &&
                excludeClientNames.none { it == cached.clientName } &&
                (requireItag == null || cached.itag == requireItag)
            ) {
                return ResolvedStream(
                    AudioFormat(cached.itag, "audio/webm", 0, cached.url, contentLength = cached.contentLength),
                    cached.clientName,
                )
            }
            urlCache.remove(songId) // expired or excluded - refetch (absolute-expiry check, per spec)
        }
        // Persona rotation (403 mid-stream): when the caller excludes the persona
        // that just failed, walk the guest cascade persona by persona instead of
        // letting YouTube.player stop at the first playable (failing) one again.
        if (excludeClientNames.isNotEmpty() || requireItag != null) {
            val personas = listOf(YouTubeClient.VISIONOS, YouTubeClient.ANDROID, YouTubeClient.ANDROID_VR)
            for (persona in personas) {
                if (persona.clientName in excludeClientNames) continue
                val player = runCatching { youTube.player(songId, onlyClient = persona) }.getOrNull()
                if (player == null || !player.isPlayable) continue
                val formats = if (requireItag != null) {
                    player.audioFormats.filter { it.itag == requireItag }
                } else {
                    player.audioFormats
                }
                val format = pickAudioFormat(formats, preferredItag[songId], qualityProvider()) ?: continue
                if (requireItag != null && format.itag != requireItag) continue
                preferredItag[songId] = format.itag
                val expiresAt = player.absoluteExpiryMs(now) ?: (now + 5 * 60 * 1000L)
                urlCache[songId] = CachedUrl(format.url!!, expiresAt, format.itag, format.contentLength, player.clientName)
                return ResolvedStream(format, player.clientName)
            }
            throw IOException("This song isn't available right now. Try again or pick another song.")
        }
        val player = youTube.player(songId)
        if (!player.isPlayable) {
            val why = player.reason ?: player.status ?: "unknown error"
            throw IOException("This song isn't available right now ($why). Try again or pick another song.")
        }
        val format = pickAudioFormat(player.audioFormats, preferredItag[songId], qualityProvider())
            ?: throw IOException("No playable audio stream for this song.")
        preferredItag[songId] = format.itag
        val expiresAt = player.absoluteExpiryMs(now) ?: (now + 5 * 60 * 1000L)
        urlCache[songId] = CachedUrl(format.url!!, expiresAt, format.itag, format.contentLength, player.clientName)
        return ResolvedStream(format, player.clientName)
    }

    /** Blocking bridge for ExoPlayer's loader thread (DataSource.open is synchronous). */
    fun resolveStreamBlocking(
        songId: String,
        excludeClientNames: Set<String> = emptySet(),
        requireItag: Int? = null,
    ): ResolvedStream = try {
        runBlocking { resolve(songId, excludeClientNames, requireItag) }
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e.message ?: "Couldn't load this song. Check your connection and try again.", e)
    }

    companion object {
        private val urlCache = mutableMapOf<String, CachedUrl>()
        private val preferredItag = mutableMapOf<String, Int>()

        /** Drop one song's cached URL (used by the 403 retry path in ResolvingDataSource). */
        fun evict(songId: String) {
            urlCache.remove(songId)
        }

        /** Clear all cached stream URLs and preferred formats (Settings: Clear cache). */
        fun clearCaches() {
            urlCache.clear()
            preferredItag.clear()
        }
    }
}
