package com.doze.app.updater

/** One shipped version's highlights, shown after updating and in Settings. */
data class ReleaseNote(
    val version: String,
    val title: String,
    val items: List<String>,
)

/**
 * Bundled, offline release notes - one entry per shipped version, newest first.
 * Keep it in sync with the versionName in app/build.gradle.kts: after an update
 * the app shows the entry matching its own version once (see DozeApp).
 */
object ReleaseNotes {

    val entries: List<ReleaseNote> = listOf(
        ReleaseNote(
            version = "1.7.2",
            title = "Exact song search fix",
            items = listOf(
                "The original song is back in search: YouTube's top-result song was " +
                    "being dropped, so title searches showed only covers. Exact " +
                    "titles now lead Top and Songs.",
                "Interrupted streams recover better: if playback is cut off " +
                    "part-way through a song, it retries on a fresh connection.",
                "Top results are tidier: the lead song first, its artist right " +
                    "below, more songs by that artist, then genuine matches. " +
                    "Karaoke/cover knock-offs and fake user profiles are out of " +
                    "Top (they remain in the Songs tab).",
                "Small fixes: accurate messages for items that can't open, an " +
                    "honest update check when offline, blocked songs included in " +
                    "backups, the sleep timer following the track you're on, and " +
                    "playlist downloads running a few at a time.",
                "Cleaner playlist page: a downloaded check on every row (ring " +
                    "while queued), a header download arc that becomes a check, " +
                    "and a 3-dot song menu - no drag handle (the queue still " +
                    "reorders).",
                "Smarter recommendations: instant skips count from 1 second, " +
                    "and a song shown again and again without ever being played " +
                    "drops down.",
            ),
        ),
        ReleaseNote(
            version = "1.7.1",
            title = "Queue origin fix",
            items = listOf(
                "Restored queues keep their origin again: the player top bar and queue " +
                    "sheet now reliably show \"Playing from ...\" or the recommendation reason " +
                    "after restarting the app.",
            ),
        ),
        ReleaseNote(
            version = "1.7.0",
            title = "Better search and queue, block what you don't like",
            items = listOf(
                "Search has its own page in the bottom bar: results update as you type, " +
                    "with a mixed Top view, per-type filters and completion chips.",
                "The queue opens full screen: swipe a song away to remove it, edit several " +
                    "at once, and it lists only what's next.",
                "New bottom bar in the queue with Shuffle, Repeat and a Sleep timer " +
                    "(5-60 minutes, or end of track).",
                "Block songs or artists you never want recommended again - the block icon " +
                    "lives in the player and on artist pages, and Settings can unblock them.",
                "Optional filter for likely AI music (best effort, name-based).",
                "Home refresh by pulling down (the whole feed updates before the spinner ends), " +
                    "with a skeleton loader instead of blank space.",
                "The artist name in the player always opens the artist page.",
                "Followed artists in Library show their real artwork.",
                "Adding to a playlist is a bottom sheet now: add to several, then Done.",
                "Room database upgraded to v6 for the new exclusions.",
            ),
        ),
        ReleaseNote(
            version = "1.6.0",
            title = "Keep your library",
            items = listOf(
                "Backup and restore: choose a folder once and your likes, playlists, " +
                    "history and settings come back after reinstalling.",
                "Downloaded music is kept in the same folder and plays offline.",
                "Backup and restore now live together in one place in Settings.",
                "Small polish across the downloads list and restore flow.",
            ),
        ),
        ReleaseNote(
            version = "1.5.0",
            title = "Denser Home, mix pages, saved albums",
            items = listOf(
                "Home redesigned: shortcut pager, For you grid, compact shelves, mood chips.",
                "Your mix and Discover open as full pages.",
                "Saved albums in Library and a grouped Settings screen.",
                "Recommendations now learn from listening sessions, not just play counts.",
            ),
        ),
    )

    fun forVersion(version: String): ReleaseNote? =
        entries.firstOrNull { it.version == version }
}
