package com.doze.core

/**
 * Known type labels that can prefix a subtitle ("Song - Artist - ...").
 */
private val KNOWN_TYPE_LABELS = setOf(
    "Song", "Video", "Episode", "Artist", "Playlist", "Single", "Album", "Profile", "Podcast", "EP", "Live"
)

/**
 * An artist/channel linked from a row's subtitle runs (browseId is the channel/artist id when
 * present).
 */
data class ArtistRef(val name: String, val browseId: String? = null)

/**
 * An album linked from a row (browse songs carry their album in the third flex column, MPREb id).
 */
data class AlbumRef(val title: String, val browseId: String? = null)

data class SongItem(
    val id: String,
    val title: String,
    /**
     * Second flex-column text as-is (e.g. "Song - Artist - 3:34" or "Artist - 536K views", with bullet
     * separators).
     */
    val subtitle: String = "",
    val durationText: String? = null,
    val thumbnailUrl: String? = null,
    val browseId: String? = null,

    val kind: ItemKind = ItemKind.UNKNOWN,
    /**
     * Raw `musicVideoType` signal (e.g. MUSIC_VIDEO_TYPE_ATV/OMV/UGC/PODCAST_EPISODE), when the row
     * carried one.
     */
    val musicVideoType: String? = null,
    /**
     * Raw badge icon types from `musicInlineBadgeRenderer` (e.g. MUSIC_EXPLICIT_BADGE).
     */
    val badges: List<String> = emptyList(),
    /**
     * Artist/channel runs linked from the subtitle column, in order.
     */
    val artistRefs: List<ArtistRef> = emptyList(),
    /**
     * Linked album (third column on browse song rows), when present.
     */
    val albumRef: AlbumRef? = null,
    /**
     * Parsed duration in milliseconds from [durationText], when a duration segment exists.
     */
    val durationMs: Long? = null,
    /**
     * Shelf/section header this item was parsed under (browse carousels), when known.
     */
    val sectionTitle: String? = null,
    /**
     * Raw destination page type for catalogue rows (e.g. MUSIC_PAGE_TYPE_ALBUM), when known.
     */
    val destinationPageType: String? = null,

    val browseParams: String? = null,

    val hasFixedColumnDuration: Boolean = false,
) {
    val isPlayable: Boolean get() = id.isNotBlank()

    /**
     * First known type label anywhere in the subtitle ("Song", "Artist", ...), else "".
     */
    val typeLabel: String get() = subtitleSegments().firstOrNull { it in KNOWN_TYPE_LABELS } ?: ""

    /**
     * Artist name for display: first segment that is not a type label, duration, play/view count, or year.
     * (Live responses put these segments in varying order, e.g.
     */
    val artist: String get() = artistRefs.firstOrNull()?.name ?: subtitleSegments().firstOrNull { segment ->
        segment !in KNOWN_TYPE_LABELS &&
            !segment.matches(Regex("""\d+:\d{2}(:\d{2})?""")) &&
            !segment.matches(Regex("""[\d.]+\s*[KMB]?\s*(plays|views|followers|subscribers).*""", RegexOption.IGNORE_CASE)) &&
            !segment.matches(Regex("""(19|20)\d{2}"""))
    }.orEmpty()

    /**
     * Clean subtitle for UI: artist only (drops type label and plays/views counts).
     */
    val displaySubtitle: String get() = artist

    private fun subtitleSegments(): List<String> =
        subtitle.split('\u2022').map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * Rewrite a thumbnail URL to a sharper variant for full-screen display. YouTube thumbnails: hqdefault
 * -> maxresdefault.
 */
fun highResArtworkUrl(url: String?): String? {
    val u = url?.takeIf { it.isNotBlank() } ?: return null
    return when {
        u.contains("i.ytimg.com/vi/") ->
            u.replace(Regex("/(hqdefault|mqdefault|sddefault|maxresdefault)\\.jpg"), "/maxresdefault.jpg")
        u.contains("googleusercontent.com") -> when {
            Regex("=w\\d+-h\\d+").containsMatchIn(u) -> Regex("=w\\d+-h\\d+").replace(u, "=w1000-h1000")
            Regex("=s\\d+").containsMatchIn(u) -> Regex("=s\\d+").replace(u, "=s1000")
            else -> u
        }
        else -> u
    }
}

/**
 * One audio-only adaptive format from a player response.
 */
data class AudioFormat(
    val itag: Int,
    val mimeType: String,
    val bitrate: Int,
    /**
     * Plain URL for ANDROID/ANDROID_VR personas; null means ciphered/absent (not playable as-is).
     */
    val url: String? = null,
    val contentLength: Long? = null,
    val audioSampleRate: Int? = null,
    val loudnessDb: Double? = null,
) {
    /**
     * E.g. `audio/webm; codecs="opus"` -> `opus`
     */
    val codecs: String? get() = mimeType.substringAfter("codecs=", "").trim('"').ifBlank { null }
}

/**
 * Parsed player response. [isPlayable] requires OK + at least one audio format with a plain url.
 */
data class PlayerResult(
    val status: String?,
    val reason: String?,
    val videoId: String?,
    val title: String?,
    val author: String?,
    val lengthSeconds: Long?,
    val expiresInSeconds: Long?,
    val audioFormats: List<AudioFormat> = emptyList(),
) {
    val isPlayable: Boolean get() = status == "OK" && audioFormats.any { it.url != null }
    /**
     * Absolute expiry for the url cache: now + expiresInSeconds (never store a bare duration).
     */
    fun absoluteExpiryMs(nowMs: Long): Long? = expiresInSeconds?.let { nowMs + it * 1000 }
}

enum class AudioQuality { AUTO, HIGH, LOW }

/**
 * Pick the audio format to play from [formats] (all must have a plain url to be candidates). Order:
 * previously-played itag ([preferredItag]) → webm/opus by quality → best available bitrate.
 */
fun pickAudioFormat(
    formats: List<AudioFormat>,
    preferredItag: Int? = null,
    quality: AudioQuality = AudioQuality.AUTO,
): AudioFormat? {
    val candidates = formats.filter { it.url != null }
    if (candidates.isEmpty()) return null
    // Stick to the previously played format only in AUTO: an explicit HIGH/LOW choice must win, otherwise
    // a song once played in LOW stays low for the whole session.
    if (quality == AudioQuality.AUTO) {
        preferredItag?.let { itag -> candidates.firstOrNull { it.itag == itag }?.let { return it } }
    }
    if (quality == AudioQuality.LOW) return candidates.minByOrNull { it.bitrate }
    val opus = candidates.filter { it.mimeType.startsWith("audio/webm") && it.codecs == "opus" }
    return (opus.ifEmpty { candidates }).maxByOrNull { it.bitrate }
}

/**
 * Parsed `next` response: queue items, which one is selected, whether more can be loaded.
 */
data class NextResult(
    val items: List<SongItem>,
    val selectedIndex: Int = -1,
    val hasContinuation: Boolean = false,
)
