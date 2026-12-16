package com.doze.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import com.doze.core.lyrics.LyricLine
import com.doze.core.lyrics.fetchYouTubeMusicLyrics

class YouTube(private val innerTube: InnerTube = InnerTube()) {

    @Volatile private var cachedVisitorData: String? = null

    /**
     * Fresh visitorData (fetched once, then cached for the session; forceRefresh to refetch).
     */
    suspend fun visitorData(forceRefresh: Boolean = false): String? {
        if (!forceRefresh && cachedVisitorData != null) return cachedVisitorData
        cachedVisitorData = innerTube.fetchVisitorData()
        return cachedVisitorData
    }

    suspend fun search(query: String): List<SongItem> {
        val client = YouTubeClient.WEB_REMIX
        val body = buildJsonObject {
            put("context", innerTube.context(client, visitorData()))
            put("query", JsonPrimitive(query))
        }
        return parseSearch(innerTube.post(client, "search", body))
    }

    /**
     * Live search suggestions (WEB_REMIX).
     */
    suspend fun searchSuggestions(input: String): List<String> {
        val client = YouTubeClient.WEB_REMIX
        val body = buildJsonObject {
            put("context", innerTube.context(client, visitorData()))
            put("input", JsonPrimitive(input))
        }
        return parseSuggestions(innerTube.post(client, "music/get_search_suggestions", body))
    }

    suspend fun browse(browseId: String? = null): List<SongItem> =
        browseSections(browseId).flatMap { it.items }

    suspend fun browseSections(browseId: String? = null): List<ItemSection> =
        browsePage(browseId).sections

    /**
     * Browse a destination keeping both its immersive header and shelf sections (artist/album pages).
     */
    suspend fun browsePage(browseId: String? = null, params: String? = null): BrowsePage {
        val client = YouTubeClient.WEB_REMIX
        val body = buildJsonObject {
            put("context", innerTube.context(client, visitorData()))
            if (browseId != null) put("browseId", JsonPrimitive(browseId))
            if (params != null) put("params", JsonPrimitive(params))
        }
        return parseBrowsePage(innerTube.post(client, "browse", body))
    }

    suspend fun categories(): List<CategoryGroup> {
        val client = YouTubeClient.WEB_REMIX
        val body = buildJsonObject {
            put("context", innerTube.context(client, visitorData()))
            put("browseId", JsonPrimitive("FEmusic_moods_and_genres"))
        }
        return parseCategories(innerTube.post(client, "browse", body))
    }

    /**
     * Radio / watch-next queue seed for [videoId] (WEB_REMIX). Uses the automix playlist form
     * (`RDAMVM<id>` + persistent panel): the plain `{videoId}` body returns only the current song, the
     * automix body returns the full radio queue (50 items, current song first) with a continuation.
     */
    suspend fun next(videoId: String): NextResult {
        val client = YouTubeClient.WEB_REMIX
        val body = buildJsonObject {
            put("context", innerTube.context(client, visitorData()))
            put("videoId", JsonPrimitive(videoId))
            put("playlistId", JsonPrimitive("RDAMVM$videoId"))
            put("isAudioOnly", JsonPrimitive(true))
            put("tunerSettingValue", JsonPrimitive("AUTOMIX_SETTING_NORMAL"))
            put("enablePersistentPlaylistPanel", JsonPrimitive(true))
        }
        return parseNext(innerTube.post(client, "next", body))
    }

    /**
     * Lyrics for [videoId] from YouTube Music's own Lyrics tab: the timed payload when the track has one,
     * else the plain description shelf. Null when the song has no lyrics tab or no words.
     */
    suspend fun lyrics(videoId: String): List<LyricLine>? =
        fetchYouTubeMusicLyrics(innerTube, videoId, visitorData())

    suspend fun player(
        videoId: String,
        cookie: String? = null,
        onlyClient: YouTubeClient? = null,
    ): PlayerResult {
        val cascade = when {
            onlyClient != null -> listOf(onlyClient)
            cookie != null -> listOf(
                YouTubeClient.ANDROID_MUSIC, YouTubeClient.VISIONOS, YouTubeClient.ANDROID, YouTubeClient.ANDROID_VR,
            )
            else -> listOf(YouTubeClient.VISIONOS, YouTubeClient.ANDROID, YouTubeClient.ANDROID_VR)
        }
        var last: PlayerResult? = null
        for (client in cascade) {
            val body = buildJsonObject {
                put("context", innerTube.context(client, visitorData()))
                put("videoId", JsonPrimitive(videoId))
                put("playbackContext", buildJsonObject {
                    put("contentPlaybackContext", buildJsonObject {
                        put("vis", JsonPrimitive(0))
                        put("splay", JsonPrimitive(false))
                    })
                })
                put("racyCheckOk", JsonPrimitive(true))
                put("contentCheckOk", JsonPrimitive(true))
            }
            val result = parsePlayer(innerTube.post(client, "player", body, cookie = cookie))
            if (result.isPlayable) return result
            last = result
        }
        return last ?: PlayerResult(null, "No player persona available", videoId, null, null, null, null)
    }
}
