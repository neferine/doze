package com.doze.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchRankingTest {
    @Test fun `lead song comes first and user profiles are hidden`() {
        val profile = SongItem(id = "", title = "Dark Red", subtitle = "@DarkRed-u8p",
            browseId = "UCx", kind = ItemKind.ARTIST)
        val song = SongItem(id = "abc", title = "Dark Red", kind = ItemKind.SONG,
            artistRefs = listOf(ArtistRef("Steve Lacy", "UCs")))
        val top = rankTopResults(listOf(profile, song), "dark red")
        assertEquals(listOf("Dark Red", "Steve Lacy"), top.map { it.title })
    }

    @Test fun `drops karaoke and unrelated songs`() {
        fun song(id: String, title: String, by: String) = SongItem(id = id, title = title,
            kind = ItemKind.SONG, artistRefs = listOf(ArtistRef(by, "UC$id")))
        val top = rankTopResults(
            listOf(song("a", "Man I Need", "Olivia Dean"), song("b", "Man I Need (vocal)", "Party Tyme"),
                song("c", "Your Man", "Josh Turner")),
            "man i need",
        )
        assertEquals(listOf("Man I Need", "Olivia Dean"), top.map { it.title })
    }

    @Test fun `artist ranked first stays first followed by songs`() {
        val artist = SongItem(id = "", title = "Steve Lacy", subtitle = "Artist",
            browseId = "UCs", kind = ItemKind.ARTIST)
        val song = SongItem(id = "abc", title = "Dark Red", kind = ItemKind.SONG,
            artistRefs = listOf(ArtistRef("Steve Lacy", "UCs")))
        val top = rankTopResults(listOf(artist, song), "steve lacy")
        assertEquals(listOf("Steve Lacy", "Dark Red"), top.map { it.title })
    }

    @Test fun `artists filter hides user profiles`() {
        val profile = SongItem(id = "", title = "Dark Red", subtitle = "@DarkRed-u8p",
            browseId = "UCx", kind = ItemKind.ARTIST)
        val artist = SongItem(id = "", title = "Steve Lacy", subtitle = "Artist",
            browseId = "UCs", kind = ItemKind.ARTIST)
        assertEquals(listOf("Steve Lacy"), filterCatalogItems(listOf(profile, artist), SearchFilter.ARTISTS).map { it.title })
        assertTrue(profile.isUserProfile)
    }
}
