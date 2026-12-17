package com.doze.app.data

import com.doze.core.SongItem
import kotlinx.coroutines.flow.first
import kotlin.math.exp
import kotlin.random.Random

/**
 * Local taste-based feed generator (A3 "taste events").
 *
 * Builds an affinity profile from what the user actually does on this phone - play
 * events (recency- and listen-time-weighted), likes and followed artists - then seeds
 * YouTube's automix radio from the strongest songs and re-ranks the results by that
 * profile. Weighted random sampling with a per-artist cap keeps each refresh fresh
 * and varied instead of repeating the same order.
 *
 * No BPM: the player API doesn't expose tempo, and estimating it from audio would mean
 * decoding every track - out of scope. Categories/moods are seeded indirectly through
 * the songs the user actually played.
 */
class RecommendationEngine(private val container: AppContainer) {

    /** Artist name -> affinity score (higher = more loved). */
    suspend fun artistAffinity(): Map<String, Double> {
        val scores = mutableMapOf<String, Double>()
        val now = System.currentTimeMillis()
        val events = runCatching { container.playEventDao.recentEvents(300).first() }
            .getOrDefault(emptyList())
        for (event in events) {
            val artist = SongItem(id = event.songId, title = event.title, subtitle = event.subtitle).artist
            if (artist.isBlank()) continue
            val ageDays = (now - event.playedAtMs).coerceAtLeast(0L) / 86_400_000.0
            val recency = exp(-ageDays / 14.0)              // older plays matter less
            val minutes = (event.durationMs / 60_000.0).coerceIn(0.2, 4.0) // full listens beat skips
            scores[artist] = (scores[artist] ?: 0.0) + recency * minutes
        }
        runCatching { container.likeDao.observeLikedSongs().first() }
            .getOrDefault(emptyList())
            .forEach { song ->
                val artist = SongItem(id = song.songId, title = song.title, subtitle = song.artistName).artist
                if (artist.isNotBlank()) scores[artist] = (scores[artist] ?: 0.0) + 2.0
            }
        val followed = runCatching { container.followDao.observeFollowedIds().first() }
            .getOrDefault(emptyList()).toSet()
        if (followed.isNotEmpty()) {
            runCatching { container.artistDao.all() }.getOrDefault(emptyList())
                .filter { it.browseId in followed }
                .forEach { scores[it.name] = (scores[it.name] ?: 0.0) + 3.0 }
        }
        return scores
    }

    /** Strongest seed songs: liked songs first, then most-listened, most-recent. */
    suspend fun seedSongIds(limit: Int = 2): List<String> {
        val liked = runCatching { container.likeDao.observeLikedSongs().first() }
            .getOrDefault(emptyList())
            .map { it.songId }
        val played = runCatching { container.playEventDao.recentEvents(100).first() }
            .getOrDefault(emptyList())
            .groupBy { it.songId }
            .map { (id, events) -> id to events.sumOf { it.durationMs } }
            .sortedByDescending { it.second }
            .map { it.first }
        return (liked + played).distinct().take(limit)
    }

    /**
     * Personalised shelf: radio around the strongest songs, filtered against recent
     * plays, weighted by artist affinity, max 2 tracks per artist, random order.
     */
    suspend fun forYou(limit: Int = 20): List<SongItem> {
        val seeds = seedSongIds()
        if (seeds.isEmpty()) return emptyList()
        val affinity = artistAffinity()
        val candidates = LinkedHashMap<String, SongItem>()
        for (seed in seeds) {
            val radio = runCatching { container.youTube.next(seed) }.getOrNull() ?: continue
            radio.items.filter { it.isPlayable }.forEach { item ->
                if (item.id != seed && item.id.isNotBlank()) candidates.putIfAbsent(item.id, item)
            }
        }
        if (candidates.isEmpty()) return emptyList()
        val recentlyPlayed = runCatching { container.playEventDao.recentEvents(80).first() }
            .getOrDefault(emptyList())
            .map { it.songId }
            .toSet()
        val remaining = candidates.values
            .filter { it.id !in recentlyPlayed }
            .map { it to weight(it, affinity) }
            .toMutableList()
        val picked = mutableListOf<SongItem>()
        val perArtist = mutableMapOf<String, Int>()
        while (picked.size < limit && remaining.isNotEmpty()) {
            val total = remaining.sumOf { it.second }
            var target = Random.nextDouble() * total
            var index = remaining.lastIndex
            for ((i, weighted) in remaining.withIndex()) {
                target -= weighted.second
                if (target <= 0.0) {
                    index = i
                    break
                }
            }
            val item = remaining.removeAt(index).first
            val artist = item.artist.lowercase()
            if ((perArtist[artist] ?: 0) >= 2) continue
            perArtist[artist] = (perArtist[artist] ?: 0) + 1
            picked += item
        }
        return picked
    }

    /** Affinity raises a track's odds; a random jitter keeps every refresh different. */
    private fun weight(item: SongItem, affinity: Map<String, Double>): Double {
        val score = affinity[item.artist] ?: 0.0
        return 1.0 + score.coerceAtMost(5.0) + Random.nextDouble() * 0.8
    }
}
