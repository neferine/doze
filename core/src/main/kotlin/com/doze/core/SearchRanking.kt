package com.doze.core

/** A regular user's channel (handle page), as opposed to a music artist. */
val SongItem.isUserProfile: Boolean
    get() = destinationPageType?.contains("USER_CHANNEL") == true ||
        typeLabel == "Profile" || artist.startsWith("@")

private val knockOff = Regex(
    """karaoke|tribute|instrumental|originally performed|made famous|party tyme|vocal version|\(vocal\)|\bcover\b""",
    RegexOption.IGNORE_CASE,
)

private fun words(text: String) =
    text.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }

/** Every query word is in the title or artist; the last may be half typed. */
private fun SongItem.matches(query: List<String>): Boolean {
    val have = words("$title $artist")
    return query.dropLast(1).all { it in have } &&
        query.lastOrNull()?.let { last -> have.any { it.startsWith(last) } } != false
}

/** The artist of the server's best match: an artist ranked first, else the first song's artist. */
fun leadArtistId(items: List<SongItem>): String? {
    val official = items.filterNot { it.isUserProfile }
    val first = official.firstOrNull()?.takeIf { it.classifiedKind == ItemKind.ARTIST }
    return first?.browseId
        ?: filterCatalogItems(official, SearchFilter.SONGS).firstOrNull()
            ?.artistRefs?.firstOrNull()?.browseId
}

/**
 * The "Top" view: best match, its artist, more songs by that artist, then a few
 * other songs that really match the query. Karaoke/tribute/cover knock-offs are
 * left out of Top unless asked for (they stay in the Songs tab); unrelated
 * matches are dropped instead of padding the list with filler.
 * [artistSongs] is the lead artist's "Top songs" shelf (empty until it loads).
 */
fun rankTopResults(
    items: List<SongItem>,
    query: String,
    artistSongs: List<SongItem> = emptyList(),
): List<SongItem> {
    val official = items.filterNot { it.isUserProfile }
    if (official.isEmpty()) return emptyList()
    val songs = filterCatalogItems(official, SearchFilter.SONGS)
    val artists = filterCatalogItems(official, SearchFilter.ARTISTS)
    val topArtist = official.first().takeIf { it.classifiedKind == ItemKind.ARTIST }

    val lead = if (topArtist == null) songs.firstOrNull() else null
    val name = topArtist?.title ?: lead?.artist.orEmpty()
    val id = leadArtistId(items)

    // Only the artist who made the lead song, never just any channel with a matching name.
    val artist = topArtist
        ?: artists.firstOrNull { it.browseId == id || it.title.equals(name, ignoreCase = true) }
        ?: if (id != null && name.isNotBlank()) {
            SongItem(id = "", title = name, subtitle = "Artist", browseId = id, kind = ItemKind.ARTIST)
        } else null

    fun SongItem.byLead() = name.isNotBlank() && this.artist.equals(name, ignoreCase = true)
    val wanted = words(query)
    val genuine = songs.filter {
        knockOff.containsMatchIn(query) || !knockOff.containsMatchIn("${it.title} ${it.artist}")
    }
    val more = (genuine.filter { it.byLead() } + filterCatalogItems(artistSongs, SearchFilter.SONGS))
        .filterNot { it.title.equals(lead?.title, ignoreCase = true) }
        .distinctBy { it.title.lowercase() }
        .take(4)
    val others = genuine.filter { it != lead && !it.byLead() && it.matches(wanted) }.take(3)

    return buildList {
        lead?.let { add(it) }
        artist?.let { add(it) }
        addAll(more)
        addAll(others)
        addAll(filterCatalogItems(official, SearchFilter.ALBUMS).filter { it.byLead() }.take(2))
        filterCatalogItems(official, SearchFilter.PLAYLISTS).firstOrNull()?.let { add(it) }
    }.distinctBy { "${it.id}|${it.browseId}|${it.title}" }
}
