package com.metrolist.shared.localaudio

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.LocalAudioEntity
import com.metrolist.shared.db.entities.SongArtistMap
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Contract with the platform importer (iOS `IosLocalAudioLibrary`):
 * - Files are copied under a platform-chosen local-library root, into
 *   [LOCAL_AUDIO_DIRECTORY] / [LOCAL_ARTWORK_DIRECTORY]. Only the relative
 *   path (`hibiki/local-audio/<file>`) is stored, so rows survive container moves.
 * - Copy to a deterministic name derived from the content hash and finish the
 *   copy (atomic rename) *before* calling [importLocalAudio]. Re-importing
 *   the same content then overwrites the same path and returns the existing
 *   song untouched; user edits are never overwritten by a re-import.
 * - Nothing here deletes files. [removeLocalAudio] only drops database rows
 *   and returns the paths, so the platform deletes files after the database
 *   commit and only for an explicit user removal.
 */
const val LOCAL_AUDIO_DIRECTORY = "hibiki/local-audio"
const val LOCAL_ARTWORK_DIRECTORY = "hibiki/local-artwork"
const val LOCAL_SONGS_COLLECTION_TYPE = "local_songs"
const val LOCAL_SONG_ID_PREFIX = "local_"

private val contentHashPattern = Regex("[0-9a-fA-F]{16,128}")

fun isLocalSongId(id: String): Boolean = id.startsWith(LOCAL_SONG_ID_PREFIX)

fun localSongId(contentHash: String): String {
    val normalized = contentHash.trim().lowercase()
    require(contentHashPattern.matches(normalized)) { "Local audio content hash must be hex" }
    return LOCAL_SONG_ID_PREFIX + normalized
}

/** Relative paths only: no absolute paths, no traversal out of the managed directories. */
fun isValidLocalRelativePath(
    path: String,
    directory: String,
): Boolean {
    if (!path.startsWith("$directory/")) return false
    val segments = path.split('/')
    return segments.size >= 2 && segments.all { it.isNotEmpty() && it != "." && it != ".." && '\\' !in it }
}

fun isLocalArtworkPath(path: String?): Boolean = path != null && isValidLocalRelativePath(path, LOCAL_ARTWORK_DIRECTORY)

/** Metadata the platform importer read from the file; the file itself is already copied. */
data class LocalAudioImport(
    val contentHash: String,
    val relativePath: String,
    val originalFileName: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val year: Int? = null,
    val mimeType: String? = null,
    val fileSize: Long,
    val durationSeconds: Long? = null,
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    val bitrate: Long? = null,
    val channels: Int? = null,
    val codec: String? = null,
    val artworkRelativePath: String? = null,
    val importedAt: Long = Clock.System.now().toEpochMilliseconds(),
)

data class LocalAudioImportResult(
    val song: SongItem,
    val localAudio: LocalAudioEntity,
    /** False when the same content was already imported; the existing rows were left untouched. */
    val created: Boolean,
)

/** Paths the platform may delete after [removeLocalAudio] commits. */
data class RemovedLocalAudio(
    val localAudio: LocalAudioEntity,
) {
    val relativePaths: List<String>
        get() =
            listOfNotNull(
                localAudio.relativePath,
                localAudio.artworkRelativePath,
                localAudio.customArtworkRelativePath,
            ).distinct()
}

fun LocalAudioEntity.toSongItem(stored: SongItem?): SongItem =
    (
        stored
            ?: SongItem(
                id = songId,
                title = originalFileName.orEmpty(),
                thumbnail = null,
                artists = emptyList(),
                album = null,
                isLocal = true,
            )
    ).copy(
        thumbnail = effectiveArtworkRelativePath ?: stored?.thumbnail,
        duration = stored?.duration ?: durationSeconds,
        isLocal = true,
    )

/** Local songs, newest import first, with artwork/duration from `local_audio`. */
fun localSongs(database: MusicDatabase): Flow<List<SongItem>> =
    combine(database.dao().localAudio(), database.dao().localSongs()) { entries, songs ->
        val storedById = songs.associateBy { it.id }
        entries.map { entry -> entry.toSongItem(storedById[entry.songId]?.toSongItem()) }
    }

suspend fun importLocalAudio(
    database: MusicDatabase,
    import: LocalAudioImport,
): LocalAudioImportResult {
    val songId = localSongId(import.contentHash)
    require(isValidLocalRelativePath(import.relativePath, LOCAL_AUDIO_DIRECTORY)) {
        "Local audio path must be relative under $LOCAL_AUDIO_DIRECTORY/"
    }
    require(import.artworkRelativePath == null || isLocalArtworkPath(import.artworkRelativePath)) {
        "Local artwork path must be relative under $LOCAL_ARTWORK_DIRECTORY/"
    }
    require(import.fileSize > 0) { "Local audio file is empty" }

    return database.withDatabaseTransaction {
        val dao = database.dao()
        val existing = dao.localAudio(songId)
        if (existing != null) {
            // Same content already imported: keep the user's edits and metadata as they are.
            val stored = dao.getSongById(existing.songId)?.toSongItem()
            return@withDatabaseTransaction LocalAudioImportResult(existing.toSongItem(stored), existing, created = false)
        }
        val pathOwner = dao.localAudioByRelativePath(import.relativePath)
        require(pathOwner == null) { "Local audio path is already used by another song" }

        val title =
            import.title?.trim()?.takeIf(String::isNotEmpty)
                ?: import.originalFileName
                    ?.substringBeforeLast('.')
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                ?: import.relativePath.substringAfterLast('/').substringBeforeLast('.')
        val artistName = import.artist?.trim()?.takeIf(String::isNotEmpty)
        val durationSeconds = import.durationSeconds?.takeIf { it > 0 }?.toInt() ?: -1
        val importedAt = Instant.fromEpochMilliseconds(import.importedAt).toLocalDateTime(TimeZone.UTC)

        // A song row may already exist (backup restore without files, re-import after
        // removal): preserve likes, play time and user edits, only fill what is missing.
        val storedSong = dao.getSongById(songId)?.song
        val song =
            storedSong?.copy(
                title = storedSong.title.ifBlank { title },
                duration = if (storedSong.duration > 0) storedSong.duration else durationSeconds,
                thumbnailUrl = storedSong.thumbnailUrl?.takeIf { isLocalArtworkPath(it) } ?: import.artworkRelativePath,
                albumName = storedSong.albumName ?: import.album?.trim()?.takeIf(String::isNotEmpty),
                year = storedSong.year ?: import.year,
                inLibrary = storedSong.inLibrary ?: importedAt,
                isLocal = true,
            ) ?: SongEntity(
                id = songId,
                title = title,
                duration = durationSeconds,
                thumbnailUrl = import.artworkRelativePath,
                albumName = import.album?.trim()?.takeIf(String::isNotEmpty),
                year = import.year,
                inLibrary = importedAt,
                isLocal = true,
            )
        dao.upsertSongEntity(song)

        if (artistName != null && dao.songArtistMap(songId).isEmpty()) {
            val artist = dao.localArtistByName(artistName) ?: insertLocalArtist(database, artistName)
            dao.upsert(SongArtistMap(songId, artist.id, 0))
        }

        val localAudio =
            LocalAudioEntity(
                songId = songId,
                relativePath = import.relativePath,
                originalFileName = import.originalFileName,
                mimeType = import.mimeType,
                fileSize = import.fileSize,
                durationSeconds = import.durationSeconds,
                sampleRate = import.sampleRate,
                bitDepth = import.bitDepth,
                bitrate = import.bitrate,
                channels = import.channels,
                codec = import.codec,
                artworkRelativePath = import.artworkRelativePath,
                importedAt = import.importedAt,
            )
        dao.upsert(localAudio)
        val stored = dao.getSongById(songId)?.toSongItem()
        LocalAudioImportResult(localAudio.toSongItem(stored), localAudio, created = true)
    }
}

private suspend fun insertLocalArtist(
    database: MusicDatabase,
    name: String,
): ArtistEntity {
    val dao = database.dao()
    repeat(8) {
        val artist = ArtistEntity(id = ArtistEntity.generateArtistId(), name = name, isLocal = true)
        if (dao.insertArtistIgnore(artist) != -1L) return artist
    }
    error("Could not allocate a local artist id")
}

/**
 * Sets (or clears, with null) the user-picked artwork. Returns the previous
 * custom path so the platform can delete that file after this commits; the
 * embedded artwork is kept, so clearing restores it.
 */
suspend fun setLocalCustomArtwork(
    database: MusicDatabase,
    songId: String,
    customArtworkPath: String?,
): String? {
    require(customArtworkPath == null || isLocalArtworkPath(customArtworkPath)) {
        "Local artwork path must be relative under $LOCAL_ARTWORK_DIRECTORY/"
    }
    return database.withDatabaseTransaction {
        val dao = database.dao()
        val current = dao.localAudio(songId) ?: return@withDatabaseTransaction null
        val previous = current.customArtworkRelativePath
        if (previous == customArtworkPath) return@withDatabaseTransaction previous
        dao.updateLocalCustomArtworkPath(songId, customArtworkPath)
        syncSongThumbnail(database, current.copy(customArtworkRelativePath = customArtworkPath))
        previous
    }
}

/** Records artwork extracted from the file after import; never overrides a user pick. */
suspend fun setLocalExtractedArtwork(
    database: MusicDatabase,
    songId: String,
    artworkPath: String?,
): String? {
    require(artworkPath == null || isLocalArtworkPath(artworkPath)) {
        "Local artwork path must be relative under $LOCAL_ARTWORK_DIRECTORY/"
    }
    return database.withDatabaseTransaction {
        val dao = database.dao()
        val current = dao.localAudio(songId) ?: return@withDatabaseTransaction null
        val previous = current.artworkRelativePath
        if (previous == artworkPath) return@withDatabaseTransaction previous
        dao.updateLocalArtworkPath(songId, artworkPath)
        syncSongThumbnail(database, current.copy(artworkRelativePath = artworkPath))
        previous
    }
}

// SongEntity.thumbnailUrl carries the same relative identifier (playlist-cover
// pattern) so every surface that renders a SongItem shows the artwork; the
// Coil mapper resolves it against the local-library root.
private suspend fun syncSongThumbnail(
    database: MusicDatabase,
    localAudio: LocalAudioEntity,
) {
    val dao = database.dao()
    val song = dao.getSongById(localAudio.songId)?.song ?: return
    val thumbnail = localAudio.effectiveArtworkRelativePath
    if (song.thumbnailUrl != thumbnail) {
        dao.upsertSongEntity(song.copy(thumbnailUrl = thumbnail))
    }
}

/**
 * Explicit user removal: drops the `local_audio` row and marks the song out of
 * the library, but keeps the song row (history, playlists, likes) intact.
 * Returns the relative paths for the platform to delete after commit, or null
 * when the song was not a local file. Never call this from reconcile/cleanup.
 */
suspend fun removeLocalAudio(
    database: MusicDatabase,
    songId: String,
): RemovedLocalAudio? =
    database.withDatabaseTransaction {
        val dao = database.dao()
        val current = dao.localAudio(songId) ?: return@withDatabaseTransaction null
        dao.deleteLocalAudio(songId)
        dao.getSongById(songId)?.song?.let { song ->
            dao.upsertSongEntity(
                song.copy(
                    inLibrary = null,
                    thumbnailUrl = song.thumbnailUrl?.takeUnless { isLocalArtworkPath(it) },
                ),
            )
        }
        RemovedLocalAudio(current)
    }
