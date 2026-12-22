package com.doze.app.data

import com.doze.core.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pure pieces of the recommender: familiar selection and the shown-but-unplayed penalty. */
class RecommendationLogicTest {

    private fun song(id: String) = SongItem(id = id, title = "Title $id", subtitle = "Artist $id")

    @Test
    fun `familiar picks remove recent blocked skip-heavy and non-positive before the limit`() {
        val liked = listOf(
            song("recent"), song("blocked"), song("skipped"), song("zero"), song("good"),
        )
        val played = listOf(song("played"), song("good"))
        val scores = mapOf(
            "recent" to 5.0, "blocked" to 5.0, "skipped" to 5.0, "zero" to 0.0,
            "good" to 5.0, "played" to 3.0,
        )
        val picked = pickFamiliar(
            liked = liked,
            played = played,
            recentIds = setOf("recent"),
            songScores = scores,
            skipHeavyIds = setOf("skipped"),
            blocked = { it.id == "blocked" },
            limit = 2,
        )
        assertEquals(listOf("good", "played"), picked.map { it.id })
    }

    @Test
    fun `seeds skip non-positive blocked and skip-heavy songs`() {
        val liked = listOf(song("liked"), song("blocked"), song("skipped"), song("zero"))
        val played = listOf(song("played"), song("liked"))
        val seeds = pickSeeds(
            liked = liked,
            played = played,
            songScores = mapOf(
                "liked" to 4.0, "blocked" to 6.0, "skipped" to 5.0, "zero" to 0.0, "played" to 2.0,
            ),
            skipHeavyIds = setOf("skipped"),
            blocked = { it.id == "blocked" },
            limit = 3,
        )
        assertEquals(listOf("liked", "played"), seeds.map { it.id })
    }

    @Test
    fun `one refresh-heavy day is not three days`() {
        val day = 86_400_000L
        // Three impressions, all on the same day: one distinct day.
        val oneDay = listOf("a" to 100L, "a" to day - 1, "a" to day / 2)
        assertEquals(mapOf("a" to 1), shownDayCounts(oneDay))
        val threeDays = listOf("a" to 100L, "a" to day + 100L, "a" to 2 * day + 100L)
        assertEquals(mapOf("a" to 3), shownDayCounts(threeDays))
    }

    @Test
    fun `shown on three days and never played is penalized`() {
        val counts = mapOf("a" to 3, "b" to 2, "c" to 4)
        val flagged = heavilyShownUnplayed(counts, playedIds = setOf("c"))
        assertEquals(setOf("a"), flagged)
        assertTrue("b" !in flagged)
    }
}
