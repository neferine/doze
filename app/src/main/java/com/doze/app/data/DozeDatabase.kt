package com.doze.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * One logged play (>= 30 seconds, see MusicService stats listener).
 */
@Entity(tableName = "play_events")
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String? = null,
    val playedAtMs: Long,
    val durationMs: Long,
)

/**
 * Aggregated most-played row (grouped in SQL).
 */
data class MostPlayedRow(
    val songId: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val totalMs: Long,
    val plays: Int,
)

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val songId: String,
    val title: String,
    val artistName: String = "",
    val thumbnailUrl: String? = null,
    val durationMs: Long? = null,
    val albumBrowseId: String? = null,
    val albumTitle: String? = null,
    val updatedAtMs: Long = 0,
)

@Entity(tableName = "artists")
data class ArtistEntity(
    @PrimaryKey val browseId: String,
    val name: String,
    val thumbnailUrl: String? = null,
    val updatedAtMs: Long = 0,
)

@Entity(tableName = "albums")
data class AlbumEntity(
    @PrimaryKey val browseId: String,
    val title: String,
    val artistBrowseId: String? = null,
    val artistName: String? = null,
    val thumbnailUrl: String? = null,
    val year: Int? = null,
    val updatedAtMs: Long = 0,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

/**
 * One entry in a local playlist; `position` orders entries (0-based, rewritten on reorder).
 */
@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class, parentColumns = ["id"],
            childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class, parentColumns = ["songId"],
            childColumns = ["songId"], onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("songId"), Index(value = ["playlistId", "position"])],
)
data class PlaylistSongEntity(
    val playlistId: Long,
    val songId: String,
    val position: Int,
    val addedAtMs: Long,
)

@Entity(
    tableName = "likes",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class, parentColumns = ["songId"],
            childColumns = ["songId"], onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class LikeEntity(
    @PrimaryKey val songId: String,
    val likedAtMs: Long,
)

@Entity(tableName = "follows")
data class FollowEntity(
    @PrimaryKey val artistBrowseId: String,
    val followedAtMs: Long,
)

@Entity(
    tableName = "downloads",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class, parentColumns = ["songId"],
            childColumns = ["songId"], onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class DownloadEntity(
    @PrimaryKey val songId: String,
    val filePath: String,
    val mimeType: String,
    val bytes: Long,
    val downloadedAtMs: Long,
)

/**
 * Downloads list row: download columns joined with song metadata.
 */
data class DownloadedSongRow(
    val songId: String,
    val title: String,
    val artistName: String,
    val thumbnailUrl: String?,
    val durationMs: Long?,
    val filePath: String,
    val mimeType: String,
    val bytes: Long,
    val downloadedAtMs: Long,
)

/**
 * Playlist list row: playlist columns plus its song count.
 */
data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val songCount: Int,
)

/**
 * One playlist-collage thumbnail slot (first 4 songs by position).
 */
data class PlaylistPreviewThumb(
    val playlistId: Long,
    val thumbnailUrl: String?,
)

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity)

    @Query("DELETE FROM play_events")
    suspend fun clearAllHistory()

    @Query("SELECT * FROM play_events ORDER BY playedAtMs DESC LIMIT :limit")
    fun recentEvents(limit: Int): Flow<List<PlayEventEntity>>

    @Query(
        """
        SELECT songId, title, subtitle, thumbnailUrl, SUM(durationMs) AS totalMs, COUNT(*) AS plays
        FROM play_events
        GROUP BY songId
        ORDER BY totalMs DESC
        LIMIT :limit
        """
    )
    fun mostPlayed(limit: Int): Flow<List<MostPlayedRow>>
}

@Dao
interface SongDao {
    // @Upsert (not @Insert(REPLACE)): REPLACE deletes the old row first, and the ON DELETE CASCADE
    // children (likes, playlist entries, downloads) would vanish every time a song is re-catalogued (e.g.
    // on its next play).
    @Upsert
    suspend fun upsert(song: SongEntity)

    @Upsert
    suspend fun upsertAll(songs: List<SongEntity>)

    @Query("SELECT * FROM songs WHERE songId = :songId")
    suspend fun byId(songId: String): SongEntity?

    @Query("SELECT * FROM songs WHERE songId = :songId")
    fun observeById(songId: String): Flow<SongEntity?>
}

@Dao
interface ArtistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(artist: ArtistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(artists: List<ArtistEntity>)

    /**
     * All catalogued artists (used to name followed artist ids for taste scoring).
     */
    @Query("SELECT * FROM artists")
    suspend fun all(): List<ArtistEntity>
}

@Dao
interface AlbumDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(album: AlbumEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(albums: List<AlbumEntity>)
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.createdAtMs, p.updatedAtMs, COUNT(ps.songId) AS songCount
        FROM playlists p LEFT JOIN playlist_songs ps ON ps.playlistId = p.id
        GROUP BY p.id ORDER BY p.updatedAtMs DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistWithCount>>

    /**
     * First four thumbnails per playlist (by position) for the collage header/cards.
     */
    @Query(
        """
        SELECT ps.playlistId AS playlistId, s.thumbnailUrl AS thumbnailUrl
        FROM playlist_songs ps JOIN songs s ON s.songId = ps.songId
        ORDER BY ps.playlistId, ps.position
        """
    )
    fun observePreviewThumbs(): Flow<List<PlaylistPreviewThumb>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    suspend fun byId(playlistId: Long): PlaylistEntity?

    @Query(
        """
        SELECT s.* FROM playlist_songs ps JOIN songs s ON s.songId = ps.songId
        WHERE ps.playlistId = :playlistId ORDER BY ps.position ASC
        """
    )
    fun observeSongs(playlistId: Long): Flow<List<SongEntity>>

    @Insert
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, updatedAtMs = :nowMs WHERE id = :playlistId")
    suspend fun rename(playlistId: Long, name: String, nowMs: Long)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun delete(playlistId: Long)

    /**
     * Append at the next free position (no-op if the song is already in the playlist).
     */
    @Query(
        """
        INSERT OR IGNORE INTO playlist_songs (playlistId, songId, position, addedAtMs)
        VALUES (:playlistId, :songId,
            (SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_songs WHERE playlistId = :playlistId),
            :nowMs)
        """
    )
    suspend fun addSong(playlistId: Long, songId: String, nowMs: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSong(playlistId: Long, songId: String)

    @Query("UPDATE playlist_songs SET position = :position WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun setPosition(playlistId: Long, songId: String, position: Int)

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun songIdsInOrder(playlistId: Long): List<String>

    @Query("UPDATE playlists SET updatedAtMs = :nowMs WHERE id = :playlistId")
    suspend fun touch(playlistId: Long, nowMs: Long)

    /**
     * Move the entry at [fromPosition] to [toPosition], rewriting positions 0..n-1.
     */
    @Transaction
    suspend fun move(playlistId: Long, fromPosition: Int, toPosition: Int, nowMs: Long) {
        if (fromPosition == toPosition) return
        val ids = songIdsInOrder(playlistId).toMutableList()
        if (fromPosition !in ids.indices || toPosition !in ids.indices) return
        val moved = ids.removeAt(fromPosition)
        ids.add(toPosition, moved)
        ids.forEachIndexed { index, songId -> setPosition(playlistId, songId, index) }
        touch(playlistId, nowMs)
    }
}

@Dao
interface LikeDao {
    @Query("SELECT songId FROM likes ORDER BY likedAtMs DESC")
    fun observeLikedIds(): Flow<List<String>>

    @Query(
        """
        SELECT s.* FROM likes l JOIN songs s ON s.songId = l.songId
        ORDER BY l.likedAtMs DESC
        """
    )
    fun observeLikedSongs(): Flow<List<SongEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun like(entity: LikeEntity)

    @Query("DELETE FROM likes WHERE songId = :songId")
    suspend fun unlike(songId: String)
}

@Dao
interface FollowDao {
    @Query("SELECT artistBrowseId FROM follows ORDER BY followedAtMs DESC")
    fun observeFollowedIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun follow(entity: FollowEntity)

    @Query("DELETE FROM follows WHERE artistBrowseId = :artistBrowseId")
    suspend fun unfollow(artistBrowseId: String)
}

@Dao
interface DownloadDao {
    @Query(
        """
        SELECT d.songId, s.title, s.artistName, s.thumbnailUrl, s.durationMs,
               d.filePath, d.mimeType, d.bytes, d.downloadedAtMs
        FROM downloads d JOIN songs s ON s.songId = d.songId
        ORDER BY d.downloadedAtMs DESC
        """
    )
    fun observeAll(): Flow<List<DownloadedSongRow>>

    @Query("SELECT songId FROM downloads")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT * FROM downloads WHERE songId = :songId")
    suspend fun byId(songId: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity)

    @Query("DELETE FROM downloads WHERE songId = :songId")
    suspend fun remove(songId: String)
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `songs` (`songId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artistName` TEXT NOT NULL, `thumbnailUrl` TEXT, `durationMs` INTEGER, " +
                "`albumBrowseId` TEXT, `albumTitle` TEXT, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`songId`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `artists` (`browseId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`thumbnailUrl` TEXT, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`browseId`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `albums` (`browseId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artistBrowseId` TEXT, `artistName` TEXT, `thumbnailUrl` TEXT, `year` INTEGER, " +
                "`updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`browseId`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_songs` (`playlistId` INTEGER NOT NULL, `songId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `addedAtMs` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `songId`), " +
                "FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`songId`) REFERENCES `songs`(`songId`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_playlist_songs_songId` ON `playlist_songs` (`songId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_playlist_songs_playlistId_position` " +
                "ON `playlist_songs` (`playlistId`, `position`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `likes` (`songId` TEXT NOT NULL, `likedAtMs` INTEGER NOT NULL, " +
                "PRIMARY KEY(`songId`), FOREIGN KEY(`songId`) REFERENCES `songs`(`songId`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `follows` (`artistBrowseId` TEXT NOT NULL, " +
                "`followedAtMs` INTEGER NOT NULL, PRIMARY KEY(`artistBrowseId`))"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `downloads` (`songId` TEXT NOT NULL, " +
                "`filePath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `bytes` INTEGER NOT NULL, " +
                "`downloadedAtMs` INTEGER NOT NULL, PRIMARY KEY(`songId`), " +
                "FOREIGN KEY(`songId`) REFERENCES `songs`(`songId`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
    }
}

@Database(
    entities = [
        PlayEventEntity::class,
        SongEntity::class,
        ArtistEntity::class,
        AlbumEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        LikeEntity::class,
        FollowEntity::class,
        DownloadEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class DozeDatabase : RoomDatabase() {
    abstract fun playEventDao(): PlayEventDao
    abstract fun songDao(): SongDao
    abstract fun artistDao(): ArtistDao
    abstract fun albumDao(): AlbumDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun likeDao(): LikeDao
    abstract fun followDao(): FollowDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile private var instance: DozeDatabase? = null

        /**
         * Process-wide singleton (manual DI, no Hilt).
         */
        fun get(context: Context): DozeDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, DozeDatabase::class.java, "doze.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }
    }
}
