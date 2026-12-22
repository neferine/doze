package com.doze.app.data

import com.doze.core.SongItem

/** One calendar day in ms, for distinct-day counting. */
private const val DAY_MS = 86_400_000L

/**
 * The familiar candidates for For you: liked and most-played songs, with
 * everything the ranker would drop anyway removed BEFORE the limit - recently
 * played, blocked, skip-heavy and non-positive-score songs. Otherwise those
 * take up the eight slots and the shelf comes back short.
 */
fun pickFamiliar(
    liked: List<SongItem>,
    played: List<SongItem>,
    recentIds: Set<String>,
    songScores: Map<String, Double>,
    skipHeavyIds: Set<String>,
    blocked: (SongItem) -> Boolean,
    limit: Int,
): List<SongItem> = (liked + played)
    .distinctBy { it.id }
    .filter { (songScores[it.id] ?: 0.0) > 0.0 }
    .filterNot { it.id in recentIds }
    .filterNot { it.id in skipHeavyIds }
    .filterNot(blocked)
    .take(limit)

/**
 * Radio/profile seeds: liked and most-played songs that actually carry a
 * positive score and are not blocked or skip-heavy. A zero-or-negative score
 * (an artist/song the user keeps skipping) must never seed more of the same.
 */
fun pickSeeds(
    liked: List<SongItem>,
    played: List<SongItem>,
    songScores: Map<String, Double>,
    skipHeavyIds: Set<String>,
    blocked: (SongItem) -> Boolean,
    limit: Int,
): List<SongItem> = (liked + played)
    .distinctBy { it.id }
    .filter { (songScores[it.id] ?: 0.0) > 0.0 }
    .filterNot { it.id in skipHeavyIds }
    .filterNot(blocked)
    .take(limit)

/**
 * Distinct days each song was shown, from raw impression timestamps.
 * Counting rows would let one refresh-heavy day look like three days.
 */
fun shownDayCounts(
    rows: List<Pair<String, Long>>,
    dayMs: Long = DAY_MS,
): Map<String, Int> = rows
    .groupBy { it.first }
    .mapValues { (_, shown) -> shown.map { it.second / dayMs }.distinct().size }

/**
 * Songs shown on [threshold] or more distinct days and never played in the
 * same window: the ranker lowers their score so repeated exposure without a
 * listen stops crowding the shelf.
 */
fun heavilyShownUnplayed(
    dayCounts: Map<String, Int>,
    playedIds: Set<String>,
    threshold: Int = 3,
): Set<String> = dayCounts
    .filter { (songId, days) -> days >= threshold && songId !in playedIds }
    .keys
