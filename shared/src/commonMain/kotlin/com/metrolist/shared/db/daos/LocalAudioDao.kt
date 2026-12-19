package com.metrolist.shared.db.daos

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.LocalAudioEntity
import com.metrolist.shared.db.entities.Song
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalAudioDao {
    @Transaction
    @Query("SELECT * FROM local_audio ORDER BY importedAt DESC, songId")
    fun localAudio(): Flow<List<LocalAudioEntity>>

    @Transaction
    @Query(
        "SELECT song.* FROM song JOIN local_audio ON local_audio.songId = song.id " +
            "ORDER BY local_audio.importedAt DESC, song.id",
    )
    fun localSongs(): Flow<List<Song>>

    @Query("SELECT songId FROM local_audio ORDER BY importedAt DESC, songId")
    fun localAudioSongIds(): Flow<List<String>>

    @Query("SELECT * FROM local_audio WHERE songId = :songId")
    fun observeLocalAudio(songId: String): Flow<LocalAudioEntity?>

    @Query("SELECT * FROM local_audio WHERE songId = :songId")
    suspend fun localAudio(songId: String): LocalAudioEntity?

    @Query("SELECT * FROM local_audio WHERE relativePath = :relativePath")
    suspend fun localAudioByRelativePath(relativePath: String): LocalAudioEntity?

    @Query("SELECT * FROM local_audio WHERE songId IN (:songIds)")
    suspend fun localAudioBySongIds(songIds: List<String>): List<LocalAudioEntity>

    @Query("SELECT COUNT(*) FROM local_audio")
    fun localAudioCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM local_audio")
    suspend fun localAudioTotalSize(): Long

    @Upsert
    suspend fun upsert(localAudio: LocalAudioEntity)

    @Query("UPDATE local_audio SET customArtworkRelativePath = :customArtworkRelativePath WHERE songId = :songId")
    suspend fun updateLocalCustomArtworkPath(
        songId: String,
        customArtworkRelativePath: String?,
    ): Int

    @Query("UPDATE local_audio SET artworkRelativePath = :artworkRelativePath WHERE songId = :songId")
    suspend fun updateLocalArtworkPath(
        songId: String,
        artworkRelativePath: String?,
    ): Int

    @Query("DELETE FROM local_audio WHERE songId = :songId")
    suspend fun deleteLocalAudio(songId: String): Int

    @Query("SELECT * FROM artist WHERE isLocal = 1 AND name = :name ORDER BY rowId LIMIT 1")
    suspend fun localArtistByName(name: String): ArtistEntity?

    // IGNORE so a generated-id collision can never overwrite an existing artist.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtistIgnore(artist: ArtistEntity): Long
}
