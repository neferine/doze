package com.doze.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExclusionRulesTest {

    private fun song(id: String, title: String, artist: String) =
        SongItem(id = id, title = title, subtitle = artist)

    @Test
    fun excludesBySongId() {
        val rules = ExclusionRules(songIds = setOf("abc"))
        assertTrue(rules.excludes(song("abc", "Anything", "Anyone")))
        assertFalse(rules.excludes(song("xyz", "Anything", "Anyone")))
    }

    @Test
    fun excludesByArtistIgnoringCaseAndTopicSuffix() {
        val rules = ExclusionRules(artistKeys = setOf("tory lanez"))
        assertTrue(rules.excludes(song("1", "Song", "Tory Lanez")))
        assertTrue(rules.excludes(song("2", "Song", "tory lanez - Topic")))
        assertFalse(rules.excludes(song("3", "Song", "Drake")))
    }

    @Test
    fun aiFilterOnlyAppliesWhenEnabled() {
        val aiSong = song("4", "My Track (AI Version)", "Some Artist")
        assertFalse(ExclusionRules().excludes(aiSong))
        assertTrue(ExclusionRules(aiFilterEnabled = true).excludes(aiSong))
    }

    @Test
    fun aiFilterMatchesExplicitMarkersOnly() {
        assertTrue(isLikelyAi(song("5", "Song", "Suno AI")))
        assertTrue(isLikelyAi(song("6", "Made with AI", "X")))
        // A bare "AI" is not a marker: human artists use that name.
        assertFalse(isLikelyAi(song("7", "Plain Song", "AI")))
        assertFalse(isLikelyAi(song("8", "Ordinary", "Drake")))
    }

    @Test
    fun blankIdNeverMatchesSongSet() {
        val rules = ExclusionRules(songIds = setOf(""))
        assertFalse(rules.excludes(song("", "T", "A")))
    }
}
