package com.doze.app.data

/** How a listening session ended (stored in `listening_sessions.endReason`). */
object EndReason {
    const val COMPLETED = "COMPLETED"
    const val SKIPPED = "SKIPPED"
    const val QUEUE_CHANGED = "QUEUE_CHANGED"
    const val ERROR = "ERROR"
    const val STOPPED = "STOPPED"
}

/** Direction of a media item change in PLAYBACK order (not timeline index order). */
enum class SkipDirection { FORWARD, BACKWARD, UNKNOWN }

/**
 * Direction of a media item change, from the player's timeline next/previous
 * indices (which already account for shuffle and repeat):
 *
 * - shuffle on: the "next" item can have a LOWER timeline index - still forward;
 * - repeat-all at the end: next wraps to the first item;
 * - repeat-all at the start going back: previous wraps to the last item.
 *
 * Falls back to index order only when both are unknown (e.g. the queue was
 * replaced, so the old index no longer maps).
 */
fun skipDirection(
    oldIndex: Int,
    newIndex: Int,
    nextInPlaybackOrder: Int?,
    previousInPlaybackOrder: Int?,
): SkipDirection = when {
    oldIndex < 0 || newIndex < 0 || oldIndex == newIndex -> SkipDirection.UNKNOWN
    newIndex == nextInPlaybackOrder -> SkipDirection.FORWARD
    newIndex == previousInPlaybackOrder -> SkipDirection.BACKWARD
    newIndex > oldIndex -> SkipDirection.FORWARD
    else -> SkipDirection.BACKWARD
}

/** Media item transition in plain terms (mapped from Media3's reason constants). */
enum class SessionTransition { AUTO, REPEAT, SEEK, PLAYLIST_CHANGED, OTHER, NONE }

/** A different song replacing the queue within this window counts as a skip. */
const val DIFFERENT_SONG_SKIP_MS = 30_000L

/**
 * Classify how a listening session ended. Pure, so every rule is unit-tested:
 *
 * - a playback error that never recovered is ERROR (a recovered one is not);
 * - natural end, repeat and auto-advance are COMPLETED;
 * - a forward change is a SKIP; a backward change (Previous) is STOPPED;
 * - a different song replacing the queue within [DIFFERENT_SONG_SKIP_MS] is a skip,
 *   later queue changes are QUEUE_CHANGED;
 * - anything else (service stopped, app closed) is STOPPED.
 */
fun sessionEndReason(
    hadError: Boolean,
    stateEnded: Boolean,
    transition: SessionTransition,
    direction: SkipDirection,
    sameSong: Boolean,
    listenedMs: Long,
    /** The player still has a current item. False when the queue was cleared. */
    hasCurrentSong: Boolean = true,
): String = when {
    hadError -> EndReason.ERROR
    stateEnded -> EndReason.COMPLETED
    transition == SessionTransition.REPEAT -> EndReason.COMPLETED
    transition == SessionTransition.AUTO -> EndReason.COMPLETED
    transition == SessionTransition.SEEK -> when (direction) {
        SkipDirection.FORWARD -> EndReason.SKIPPED
        SkipDirection.BACKWARD, SkipDirection.UNKNOWN -> EndReason.STOPPED
    }
    transition == SessionTransition.PLAYLIST_CHANGED -> when {
        // Queue cleared: the song did not get skipped TO anything.
        !hasCurrentSong -> EndReason.QUEUE_CHANGED
        !sameSong && listenedMs < DIFFERENT_SONG_SKIP_MS -> EndReason.SKIPPED
        else -> EndReason.QUEUE_CHANGED
    }
    else -> EndReason.STOPPED
}

/**
 * Index to keep tracking after a timeline change: while the tracked song is
 * still the current one, follow its NEW index (queue moves and edits shift it);
 * otherwise keep the old value - the transition itself classifies the end.
 */
fun trackedIndexAfterTimelineChange(
    previousIndex: Int,
    currentIndex: Int,
    currentSongId: String?,
    trackedSongId: String?,
): Int = if (currentSongId != null && currentSongId == trackedSongId) currentIndex else previousIndex

/**
 * Shortest listen worth saving for [endReason]: instant skips are taste evidence
 * from 1 s, everything else keeps the 5 s minimum. Below this nothing is saved.
 */
fun minimumSessionMs(endReason: String): Long =
    if (endReason == EndReason.SKIPPED) 1_000L else 5_000L
