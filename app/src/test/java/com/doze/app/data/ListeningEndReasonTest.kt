package com.doze.app.data

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The session-end rules that decide what the taste profile learns from:
 * direction in playback order (shuffle, repeat wrap), forward skip vs Previous,
 * the 30 s different-song rule, and recovered errors.
 */
class ListeningEndReasonTest {

    @Test
    fun `shuffle jumps follow playback order not index order`() {
        // Shuffled queue: from index 5 the next in playback order is index 2 (lower)
        // and the previous is 9.
        assertEquals(
            SkipDirection.FORWARD,
            skipDirection(5, 2, nextInPlaybackOrder = 2, previousInPlaybackOrder = 9),
        )
        assertEquals(
            SkipDirection.BACKWARD,
            skipDirection(5, 9, nextInPlaybackOrder = 2, previousInPlaybackOrder = 9),
        )
    }

    @Test
    fun `repeat-all wraps both ways`() {
        // Last item -> first is forward...
        assertEquals(
            SkipDirection.FORWARD,
            skipDirection(9, 0, nextInPlaybackOrder = 0, previousInPlaybackOrder = 8),
        )
        // ...and first -> last is backward.
        assertEquals(
            SkipDirection.BACKWARD,
            skipDirection(0, 9, nextInPlaybackOrder = 1, previousInPlaybackOrder = 9),
        )
    }

    @Test
    fun `unknown indices are not a direction`() {
        assertEquals(SkipDirection.UNKNOWN, skipDirection(-1, 0, null, null))
        assertEquals(SkipDirection.UNKNOWN, skipDirection(3, 3, 2, 4))
        // Queue replaced: neither neighbour matches, index order is the fallback.
        assertEquals(SkipDirection.FORWARD, skipDirection(2, 6, null, null))
    }

    @Test
    fun `forward change is a skip and previous is not`() {
        fun end(direction: SkipDirection, ms: Long = 60_000L) = sessionEndReason(
            hadError = false,
            stateEnded = false,
            transition = SessionTransition.SEEK,
            direction = direction,
            sameSong = false,
            listenedMs = ms,
        )
        assertEquals(EndReason.SKIPPED, end(SkipDirection.FORWARD))
        assertEquals(EndReason.STOPPED, end(SkipDirection.BACKWARD))
        assertEquals(EndReason.STOPPED, end(SkipDirection.UNKNOWN))
    }

    @Test
    fun `different song replacing the queue is a skip only in the first 30 seconds`() {
        fun end(ms: Long, sameSong: Boolean = false) = sessionEndReason(
            hadError = false,
            stateEnded = false,
            transition = SessionTransition.PLAYLIST_CHANGED,
            direction = SkipDirection.UNKNOWN,
            sameSong = sameSong,
            listenedMs = ms,
        )
        assertEquals(EndReason.SKIPPED, end(10_000L))
        assertEquals(EndReason.QUEUE_CHANGED, end(40_000L))
        assertEquals(EndReason.QUEUE_CHANGED, end(10_000L, sameSong = true))
    }

    @Test
    fun `recovered error is not saved as error`() {
        // MusicService clears hadError when playback resumes after a retry.
        assertEquals(
            EndReason.COMPLETED,
            sessionEndReason(
                hadError = false, stateEnded = true, transition = SessionTransition.NONE,
                direction = SkipDirection.UNKNOWN, sameSong = true, listenedMs = 200_000L,
            ),
        )
        assertEquals(
            EndReason.ERROR,
            sessionEndReason(
                hadError = true, stateEnded = false, transition = SessionTransition.SEEK,
                direction = SkipDirection.FORWARD, sameSong = false, listenedMs = 20_000L,
            ),
        )
    }

    @Test
    fun `natural end and repeat are completed`() {
        fun end(transition: SessionTransition) = sessionEndReason(
            hadError = false, stateEnded = false, transition = transition,
            direction = SkipDirection.UNKNOWN, sameSong = true, listenedMs = 100_000L,
        )
        assertEquals(EndReason.COMPLETED, end(SessionTransition.AUTO))
        assertEquals(EndReason.COMPLETED, end(SessionTransition.REPEAT))
        assertEquals(EndReason.STOPPED, end(SessionTransition.NONE))
    }

    @Test
    fun `clearing the queue is not a skip`() {
        assertEquals(
            EndReason.QUEUE_CHANGED,
            sessionEndReason(
                hadError = false,
                stateEnded = false,
                transition = SessionTransition.PLAYLIST_CHANGED,
                direction = SkipDirection.UNKNOWN,
                sameSong = false,
                listenedMs = 10_000L,
                hasCurrentSong = false,
            ),
        )
    }

    @Test
    fun `tracked index follows the current song through queue edits`() {
        // The same song is still current but moved from index 4 to 2.
        assertEquals(2, trackedIndexAfterTimelineChange(4, 2, "song-a", "song-a"))
        // Another song is current now: keep the old index for the transition.
        assertEquals(4, trackedIndexAfterTimelineChange(4, 7, "song-b", "song-a"))
        // Queue cleared: nothing current.
        assertEquals(4, trackedIndexAfterTimelineChange(4, 0, null, "song-a"))
        // Nothing tracked yet.
        assertEquals(4, trackedIndexAfterTimelineChange(4, 1, "song-b", null))
    }

    @Test
    fun `minimum saved length depends on the end reason`() {
        assertEquals(1_000L, minimumSessionMs(EndReason.SKIPPED))
        assertEquals(5_000L, minimumSessionMs(EndReason.COMPLETED))
        assertEquals(5_000L, minimumSessionMs(EndReason.STOPPED))
    }
}
