package com.doze.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.doze.core.AudioQuality
import com.doze.core.ItemKind
import com.doze.core.SongItem
import com.doze.core.YouTube
import com.doze.core.classifiedKind
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "doze_prefs")

/**
 * Manual dependency container (no Hilt, per architecture). Holds the database,
 * the innertube facade, and tiny DataStore-backed local stores (recent searches in M3).
 */
class AppContainer(private val appContext: Context) {
    val database: DozeDatabase by lazy { DozeDatabase.get(appContext) }
    val playEventDao: PlayEventDao by lazy { database.playEventDao() }
    val likeDao: LikeDao by lazy { database.likeDao() }
    val followDao: FollowDao by lazy { database.followDao() }
    val artistDao: ArtistDao by lazy { database.artistDao() }
    val listeningSessionDao: ListeningSessionDao by lazy { database.listeningSessionDao() }
    val recommendationImpressionDao: RecommendationImpressionDao by lazy {
        database.recommendationImpressionDao()
    }
    val likedAlbumDao: LikedAlbumDao by lazy { database.likedAlbumDao() }
    val libraryRepository: LibraryRepository by lazy { LibraryRepository(database) }
    val youTube: YouTube by lazy { YouTube() }

    /** Imports a playlist from a pasted Spotify/Deezer/YouTube Music link. */
    val playlistImporter: PlaylistImporter by lazy { PlaylistImporter(youTube) }

    /** Local taste-based recommendations (Home "For you" shelf). */
    val recommendations: RecommendationEngine by lazy { RecommendationEngine(this) }

    /** Synced lyrics: YouTube Music's own tab plus the community databases. */
    val lyrics: com.doze.core.lyrics.LyricsRepository by lazy {
        com.doze.core.lyrics.LyricsRepository(
            youTubeLyrics = { videoId -> youTube.lyrics(videoId) },
        )
    }

    /** A5 downloads: own resolver instance is fine - StreamResolver caches are process-wide. */
    val downloader: com.doze.app.playback.Downloader by lazy {
        com.doze.app.playback.Downloader(
            appContext,
            com.doze.app.playback.StreamResolver(
                qualityProvider = { audioQuality() },
            ),
            database,
        )
    }

    private val recentSearchesKey = stringPreferencesKey("recent_searches")

    /** Recent searches, newest first. Stored newline-joined (queries are single-line). */
    suspend fun recentSearches(): List<String> {
        val raw = appContext.dataStore.data.first()[recentSearchesKey].orEmpty()
        return raw.split('\n').filter { it.isNotBlank() }
    }

    suspend fun addRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        val updated = (listOf(trimmed) + recentSearches())
            .distinctBy { it.lowercase() }
            .take(10)
        appContext.dataStore.edit { it[recentSearchesKey] = updated.joinToString("\n") }
    }

    suspend fun clearRecentSearches() {
        appContext.dataStore.edit { it.remove(recentSearchesKey) }
    }

    private val notificationAskedKey = booleanPreferencesKey("notification_permission_asked")

    /** Whether the notification permission has ever been asked (QA-05: ask once, at first play). */
    suspend fun notificationPermissionAsked(): Boolean =
        appContext.dataStore.data.first()[notificationAskedKey] ?: false

    suspend fun setNotificationPermissionAsked() {
        appContext.dataStore.edit { it[notificationAskedKey] = true }
    }

    private val audioQualityKey = stringPreferencesKey("audio_quality")

    private val keepPlayingKey = booleanPreferencesKey("keep_playing_after_close")

    /** Keep the music running when the app is swiped from Recents (Settings toggle). */
    suspend fun keepPlayingAfterClose(): Boolean =
        appContext.dataStore.data.first()[keepPlayingKey] ?: false

    suspend fun setKeepPlayingAfterClose(value: Boolean) {
        appContext.dataStore.edit { it[keepPlayingKey] = value }
    }

    private val checkUpdatesAtLaunchKey = booleanPreferencesKey("check_updates_at_launch")

    /** Automatic update check on launch (Settings toggle); manual checks always work. */
    suspend fun checkUpdatesAtLaunch(): Boolean =
        appContext.dataStore.data.first()[checkUpdatesAtLaunchKey] ?: true

    suspend fun setCheckUpdatesAtLaunch(value: Boolean) {
        appContext.dataStore.edit { it[checkUpdatesAtLaunchKey] = value }
    }

    private val onboardedKey = booleanPreferencesKey("onboarding_done")

    /** First-launch boundary already seen? */
    suspend fun onboarded(): Boolean = appContext.dataStore.data.first()[onboardedKey] ?: false

    suspend fun setOnboarded() {
        appContext.dataStore.edit { it[onboardedKey] = true }
    }

    /** Saved audio quality preference (Settings). Defaults to AUTO. */
    suspend fun audioQuality(): AudioQuality =
        runCatching {
            AudioQuality.valueOf(appContext.dataStore.data.first()[audioQualityKey] ?: "AUTO")
        }.getOrDefault(AudioQuality.AUTO)

    suspend fun setAudioQuality(quality: AudioQuality) {
        val previous = audioQuality()
        appContext.dataStore.edit { it[audioQualityKey] = quality.name }
        // The disk stream cache is keyed per song, not per format: cached chunks of the
        // old quality would be spliced into streams of the new one (audible noise).
        if (previous != quality) com.doze.app.playback.PlayerCacheHolder.evictAll()
    }

    // New key on purpose: the old key held top search results; this holds songs actually
    // clicked/played from search, which is what the overlay must show now.
    private val previousSongsKey = stringPreferencesKey("played_from_search_songs_json")

    /** Songs the user actually clicked/played from previous searches (compact search overlay). */
    suspend fun previousSongs(): List<SongItem> {
        val raw = appContext.dataStore.data.first()[previousSongsKey].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                SongItem(
                    id = obj.optString("id"),
                    title = obj.optString("title"),
                    subtitle = obj.optString("subtitle"),
                    durationText = obj.optString("durationText").ifBlank { null },
                    thumbnailUrl = obj.optString("thumbnailUrl").ifBlank { null },
                    // A1: kind persisted when present; older saves classify from the subtitle fallback.
                    kind = runCatching { ItemKind.valueOf(obj.optString("kind")) }.getOrDefault(ItemKind.UNKNOWN),
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun clearPreviousSongs() {
        appContext.dataStore.edit { it.remove(previousSongsKey) }
    }

    suspend fun savePreviousSongs(songs: List<SongItem>) {
        val array = JSONArray()
        songs.forEach { song ->
            array.put(
                JSONObject()
                    .put("id", song.id)
                    .put("title", song.title)
                    .put("subtitle", song.subtitle)
                    .put("durationText", song.durationText ?: "")
                    .put("thumbnailUrl", song.thumbnailUrl ?: "")
                    .put("kind", song.classifiedKind.name)
            )
        }
        appContext.dataStore.edit { it[previousSongsKey] = array.toString() }
    }

    // ---- Player queue persistence (A3) ----
    // The queue itself lives in the media session's timeline; this on-disk copy is only
    // read when the process died and a fresh service starts with an empty player.

    /** Queue snapshot: songs in order, current index, playback position and source label. */
    data class SavedQueue(
        val songs: List<SongItem>,
        val index: Int,
        val positionMs: Long,
        val label: String? = null,
    )

    private val queueKey = stringPreferencesKey("player_queue_json")

    suspend fun savedQueue(): SavedQueue? {
        val raw = appContext.dataStore.data.first()[queueKey].orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val array = root.optJSONArray("songs") ?: return@runCatching null
            val songs = (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id")
                if (id.isBlank()) return@mapNotNull null
                SongItem(
                    id = id,
                    title = obj.optString("title"),
                    subtitle = obj.optString("subtitle"),
                    durationText = obj.optString("durationText").ifBlank { null },
                    thumbnailUrl = obj.optString("thumbnailUrl").ifBlank { null },
                    durationMs = obj.optLong("durationMs").takeIf { it > 0 },
                    kind = runCatching { ItemKind.valueOf(obj.optString("kind")) }
                        .getOrDefault(ItemKind.UNKNOWN),
                )
            }
            SavedQueue(
                songs = songs,
                index = root.optInt("index", 0),
                positionMs = root.optLong("positionMs", 0L),
                label = root.optString("label").ifBlank { null },
            ).takeIf { it.songs.isNotEmpty() }
        }.getOrNull()
    }

    suspend fun saveQueue(
        songs: List<SongItem>,
        index: Int,
        positionMs: Long,
        label: String? = null,
    ) {
        if (songs.isEmpty()) {
            clearSavedQueue()
            return
        }
        val array = JSONArray()
        songs.forEach { song ->
            array.put(
                JSONObject()
                    .put("id", song.id)
                    .put("title", song.title)
                    .put("subtitle", song.subtitle)
                    .put("durationText", song.durationText ?: "")
                    .put("thumbnailUrl", song.thumbnailUrl ?: "")
                    .put("durationMs", song.durationMs ?: -1L)
                    .put("kind", song.classifiedKind.name)
            )
        }
        val root = JSONObject()
            .put("index", index)
            .put("positionMs", positionMs)
            .put("label", label ?: "")
            .put("songs", array)
        appContext.dataStore.edit { it[queueKey] = root.toString() }
    }

    suspend fun clearSavedQueue() {
        appContext.dataStore.edit { it.remove(queueKey) }
    }

    // ---- In-app updater (GitHub Releases) ----

    private val lastUpdateCheckKey = longPreferencesKey("last_update_check_ms")
    private val dismissedUpdateVersionKey = stringPreferencesKey("dismissed_update_version")

    /** Minimum gap between automatic release checks (6 hours). */
    private val updateCheckIntervalMs = 6 * 60 * 60 * 1000L

    /** True when the automatic check is due (first run or the interval elapsed). */
    suspend fun shouldCheckForUpdates(): Boolean {
        val last = appContext.dataStore.data.first()[lastUpdateCheckKey] ?: 0L
        return last <= 0L || System.currentTimeMillis() - last >= updateCheckIntervalMs
    }

    suspend fun markUpdateChecked() {
        appContext.dataStore.edit { it[lastUpdateCheckKey] = System.currentTimeMillis() }
    }

    /** Release the user chose "Not now" on - not re-prompted until a newer one ships. */
    suspend fun dismissedUpdateVersion(): String? =
        appContext.dataStore.data.first()[dismissedUpdateVersionKey]

    suspend fun setDismissedUpdateVersion(version: String) {
        appContext.dataStore.edit { it[dismissedUpdateVersionKey] = version }
    }
}
