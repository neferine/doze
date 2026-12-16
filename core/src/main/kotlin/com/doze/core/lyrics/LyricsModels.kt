package com.doze.core.lyrics

/**
 * One timed word of a line, as the word-level providers write them.
 */
data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * One lyric line. [timeMs] is when it starts; a blank [text] is an instrumental stretch.
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val endMs: Long? = null,
) {
    val isWordSynced: Boolean get() = words.isNotEmpty()
    val isGap: Boolean get() = text.isBlank()

    /**
     * When the last timed piece finishes, or [timeMs] when nothing stated an end.
     */
    val lastSungMs: Long get() = words.lastOrNull()?.endMs ?: endMs ?: timeMs
}

/**
 * Which provider answered, and what it returned.
 */
data class LyricsResult(
    val source: LyricsSource,
    val lines: List<LyricLine>,
) {
    val isWordSynced: Boolean get() = lines.any { it.isWordSynced }

    /**
     * At least one line carries a real timestamp (not a plain-text fallback).
     */
    val isTimed: Boolean get() = lines.any { it.timeMs > 0 }
}

/**
 * The lyrics databases the repository can ask, in its default priority. Labels are what the player
 * credits under the lyrics.
 */
enum class LyricsSource(val label: String, val wordSynced: Boolean) {
    LRC_RED("lrc.red", true),
    BINI_LYRICS("BiniLyrics", true),
    BETTER_LYRICS("BetterLyrics", true),
    LYRICS_PLUS("LyricsPlus", true),
    YOUTUBE_MUSIC("YouTube Music", false),
    UNISON("Unison", true),
    LRCLIB("LRCLIB", false),
    KUGOU("KuGou", false),
    MEGALOBIZ("Megalobiz", false),
    GENIUS("Genius", false),
}

/**
 * Everything the providers are asked with. [videoId] keys the YouTube Music source and the cache; the
 * rest is what the name-matching databases need.
 */
data class LyricsQuery(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val album: String? = null,
) {
    /**
     * Cache key: the video id names the recording, the rest guards against re-use.
     */
    val key: String get() = "$videoId|$title|$artist"
}
