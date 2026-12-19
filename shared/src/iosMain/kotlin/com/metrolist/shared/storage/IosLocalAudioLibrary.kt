package com.metrolist.shared.storage

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.localaudio.LOCAL_ARTWORK_DIRECTORY
import com.metrolist.shared.localaudio.LOCAL_AUDIO_DIRECTORY
import com.metrolist.shared.localaudio.LOCAL_SONG_ID_PREFIX
import com.metrolist.shared.localaudio.LocalAudioImport
import com.metrolist.shared.localaudio.importLocalAudio
import com.metrolist.shared.localaudio.isLocalSongId
import com.metrolist.shared.localaudio.isValidLocalRelativePath
import com.metrolist.shared.localaudio.localSongId
import com.metrolist.shared.localaudio.removeLocalAudio
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.settings.IOS_LOCAL_AUDIO_EXTENSIONS
import com.metrolist.shared.ui.settings.IosNativeFiles
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVarOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.HashingSink
import okio.Path.Companion.toPath
import okio.buffer
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.closeFile
import platform.Foundation.create
import platform.Foundation.fileHandleForReadingAtPath
import platform.Foundation.writeToFile

/** Outcome of one import run, for display in the library UI. */
internal data class IosLocalAudioImportSummary(
    val imported: Int,
    val duplicates: Int,
    val failed: Int,
    val lyricsImported: Int,
    val truncated: Boolean,
)

/** Root that stored relative paths (`local_audio/…`, `local_artwork/…`) resolve against. */
@OptIn(ExperimentalForeignApi::class)
internal fun iosLocalLibraryRoot(): String {
    val support =
        NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
            .firstOrNull() as? String ?: error("Application Support directory unavailable")
    return "$support/hibiki"
}

/**
 * Owns audio files the user imported from the Files app.
 *
 * Copies live under `Library/Application Support/hibiki/local_audio/<sha256>.<ext>` with
 * cover art in `hibiki/local_artwork/`; the database only stores paths relative to the
 * `hibiki` root. The user's original files are never modified or deleted: imports only
 * read them, existing copies are never overwritten, and removal only deletes managed
 * copies after a strict path check.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class IosLocalAudioLibrary(
    private val database: MusicDatabase,
) {
    private val fileManager = NSFileManager.defaultManager
    private val importMutex = Mutex()
    private val rootDirectory: String by lazy { iosLocalLibraryRoot() }
    private val audioDirectory: String get() = "$rootDirectory/$LOCAL_AUDIO_DIRECTORY"
    private val artworkDirectory: String get() = "$rootDirectory/$LOCAL_ARTWORK_DIRECTORY"

    /** Imports sandbox copies handed over by the document picker (`asCopy = true`). */
    suspend fun importFiles(urls: List<NSURL>): IosLocalAudioImportSummary =
        importMutex.withLock {
            var imported = 0
            var duplicates = 0
            var failed = 0
            for (url in urls) {
                currentCoroutineContext().ensureActive()
                val path = url.path
                if (path == null) {
                    failed++
                    continue
                }
                when (importOne(path).outcome) {
                    ImportOutcome.IMPORTED -> imported++
                    ImportOutcome.DUPLICATE -> duplicates++
                    ImportOutcome.FAILED -> failed++
                }
            }
            IosLocalAudioImportSummary(imported, duplicates, failed, lyricsImported = 0, truncated = false)
        }

    /**
     * Imports a user-picked folder in place. Security-scoped access to [folderUrl] is held
     * for the whole enumeration and import, then released. Matching `.lrc` files (same
     * folder and base name as an imported track) are stored as user lyrics.
     */
    suspend fun importFolder(folderUrl: NSURL): IosLocalAudioImportSummary =
        importMutex.withLock {
            val folderPath = folderUrl.path ?: return@withLock emptySummary()
            val accessed = folderUrl.startAccessingSecurityScopedResource()
            try {
                val contents = withContext(Dispatchers.IO) { IosNativeFiles.enumerateAudioFolder(folderPath) }
                val lyricsByBasePath = contents.lyricsPaths.associateBy { it.substringBeforeLast('.') }
                var imported = 0
                var duplicates = 0
                var failed = 0
                var lyricsImported = 0
                for (path in contents.audioPaths) {
                    currentCoroutineContext().ensureActive()
                    val result = importOne(path)
                    when (result.outcome) {
                        ImportOutcome.IMPORTED -> imported++
                        ImportOutcome.DUPLICATE -> duplicates++
                        ImportOutcome.FAILED -> failed++
                    }
                    val songId = result.songId
                    val lyricsPath = lyricsByBasePath[path.substringBeforeLast('.')]
                    if (songId != null && lyricsPath != null && importLyrics(songId, lyricsPath)) {
                        lyricsImported++
                    }
                }
                IosLocalAudioImportSummary(imported, duplicates, failed, lyricsImported, contents.truncated)
            } finally {
                if (accessed) folderUrl.stopAccessingSecurityScopedResource()
            }
        }

    /**
     * Playback resource for a `local_<sha256>` song, or null when the song has no local
     * entry or its file is missing. The file is played in place; nothing is downloaded,
     * quarantined or deleted on failure.
     */
    suspend fun playbackResource(song: SongItem): PlaybackResource? =
        withContext(Dispatchers.IO) {
            val entry = database.dao().localAudio(song.id) ?: return@withContext null
            val path = resolveManagedPath(entry.relativePath, LOCAL_AUDIO_DIRECTORY) ?: return@withContext null
            val size = fileSize(path)
            if (size <= 0L) return@withContext null
            PlaybackResource(
                videoId = song.id,
                url = requireNotNull(NSURL.fileURLWithPath(path).absoluteString),
                headers = emptyMap(),
                loudnessDb = null,
                expiresAt = null,
                contentLengthBytes = size,
                mimeType = entry.mimeType,
                codecs = entry.codec,
                bitrate = entry.bitrate?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt(),
                sampleRate = entry.sampleRate,
                durationSeconds =
                    entry.durationSeconds?.takeIf { it > 0L }
                        ?: song.duration?.takeIf { it > 0L },
                clientName = "local",
                profileId = "local-file",
                requireBoundedRange = false,
                allowPlaybackTrackingFallback = false,
            )
        }

    /**
     * Explicit user removal of an imported track. Database rows go first (via
     * [removeLocalAudio], which keeps the song row for history/playlists); the managed
     * copies are deleted afterwards, so a failure orphans a copy instead of losing the
     * only record of it.
     */
    suspend fun delete(songId: String): Boolean =
        importMutex.withLock {
            val removed = removeLocalAudio(database, songId) ?: return@withLock false
            withContext(Dispatchers.IO) {
                for (relativePath in removed.relativePaths) {
                    val directory =
                        when {
                            relativePath.startsWith("$LOCAL_AUDIO_DIRECTORY/") -> LOCAL_AUDIO_DIRECTORY
                            relativePath.startsWith("$LOCAL_ARTWORK_DIRECTORY/") -> LOCAL_ARTWORK_DIRECTORY
                            else -> continue
                        }
                    resolveManagedPath(relativePath, directory, strictName = false)?.let { path ->
                        fileManager.removeItemAtPath(path, error = null)
                    }
                }
            }
            true
        }

    /**
     * Stores user-picked artwork (already normalized to JPEG by the picker) as the local
     * song's custom cover and returns its relative path for `setLocalCustomArtwork`. The
     * file name is derived from the song's content hash, so re-picking overwrites the same
     * managed copy instead of orphaning the previous one; the embedded artwork file and
     * the user's original photo are never touched. Refuses songs with no local entry.
     */
    suspend fun storeCustomArtwork(
        songId: String,
        jpegBytes: ByteArray,
    ): String =
        importMutex.withLock {
            require(isLocalSongId(songId)) { "Custom artwork is only for local songs" }
            val hash = songId.removePrefix(LOCAL_SONG_ID_PREFIX)
            require(CONTENT_HASH.matches(hash)) { "Local song id has no content hash" }
            require(jpegBytes.isNotEmpty() && jpegBytes.size <= MAX_CUSTOM_ARTWORK_BYTES) {
                "Artwork size is out of range"
            }
            require(database.dao().localAudio(songId) != null) { "Song is not a local file" }
            withContext(Dispatchers.IO) {
                ensureDirectories()
                val relativePath = "$LOCAL_ARTWORK_DIRECTORY/$hash-custom.jpg"
                val target = "$rootDirectory/$relativePath"
                val written =
                    jpegBytes.usePinned { pinned ->
                        NSData
                            .create(pinned.addressOf(0), jpegBytes.size.toULong())
                            .writeToFile(target, atomically = true)
                    }
                check(written) { "Could not store cover art" }
                relativePath
            }
        }

    /** Deletes leftover `.part` copies from interrupted imports, inside our directories only. */
    suspend fun cleanupOrphanPartFiles() {
        withContext(Dispatchers.IO) {
            for (directory in listOf(audioDirectory, artworkDirectory)) {
                val names =
                    fileManager
                        .contentsOfDirectoryAtPath(directory, error = null)
                        ?.filterIsInstance<String>()
                        .orEmpty()
                for (name in names) {
                    if (name.endsWith(PART_SUFFIX)) {
                        fileManager.removeItemAtPath("$directory/$name", error = null)
                    }
                }
            }
        }
    }

    private enum class ImportOutcome { IMPORTED, DUPLICATE, FAILED }

    private data class ImportResult(
        val outcome: ImportOutcome,
        val songId: String?,
    )

    private suspend fun importOne(sourcePath: String): ImportResult {
        var partPath: String? = null
        var publishedPath: String? = null
        var publishedByUs = false
        var artworkPath: String? = null
        var artworkByUs = false
        return try {
            withContext(Dispatchers.IO) {
                val fileName = sourcePath.substringAfterLast('/')
                val extension = fileName.substringAfterLast('.', "").lowercase()
                require(extension in IOS_LOCAL_AUDIO_EXTENSIONS) { "Unsupported audio file" }
                val sourceSize = fileSize(sourcePath)
                require(sourceSize in 1..MAX_AUDIO_FILE_BYTES) { "Audio file size is out of range" }
                ensureDirectories()
                requireFreeSpace(sourceSize)

                // Copy to a .part file while hashing; the original is only ever read.
                val part = "$audioDirectory/${NSUUID().UUIDString}$PART_SUFFIX"
                partPath = part
                val sha256 = copyWithSha256(sourcePath, part, sourceSize)
                check(fileSize(part) == sourceSize) { "Copied file size does not match the source" }

                val songId = localSongId(sha256)
                val relativePath = "$LOCAL_AUDIO_DIRECTORY/$sha256.$extension"
                val destination = "$rootDirectory/$relativePath"
                if (fileManager.fileExistsAtPath(destination)) {
                    // Same content hash: never overwrite or delete the file already there.
                    // A size mismatch means it is not the file its name claims, so fail
                    // this import instead of replacing anything.
                    check(fileSize(destination) == sourceSize) { "Existing local file has an unexpected size" }
                    removePart(part)
                    partPath = null
                } else {
                    check(fileManager.moveItemAtPath(part, toPath = destination, error = null)) {
                        "Could not store the imported file"
                    }
                    partPath = null
                    publishedPath = destination
                    publishedByUs = true
                }

                val metadata =
                    readIosLocalAudioMetadata(
                        path = destination,
                        fallbackTitle = fileName.substringBeforeLast('.').ifBlank { fileName },
                    )
                val artworkRelativePath =
                    metadata.artwork?.let { artwork ->
                        val relative = "$LOCAL_ARTWORK_DIRECTORY/$sha256.${artwork.extension}"
                        val target = "$rootDirectory/$relative"
                        if (fileManager.fileExistsAtPath(target)) {
                            relative
                        } else {
                            val artworkPart = "$artworkDirectory/${NSUUID().UUIDString}$PART_SUFFIX"
                            try {
                                val written =
                                    artwork.bytes.usePinned { pinned ->
                                        NSData
                                            .create(pinned.addressOf(0), artwork.bytes.size.toULong())
                                            .writeToFile(artworkPart, atomically = false)
                                    }
                                check(written) { "Could not store cover art" }
                                check(fileManager.moveItemAtPath(artworkPart, toPath = target, error = null)) {
                                    "Could not store cover art"
                                }
                                artworkPath = target
                                artworkByUs = true
                                relative
                            } catch (error: Throwable) {
                                fileManager.removeItemAtPath(artworkPart, error = null)
                                if (error is CancellationException) throw error
                                Logger.w("IosLocalAudioLibrary", "Cover art import failed type=${error::class.simpleName}")
                                null
                            }
                        }
                    }

                val result =
                    importLocalAudio(
                        database,
                        LocalAudioImport(
                            contentHash = sha256,
                            relativePath = relativePath,
                            originalFileName = fileName,
                            title = metadata.title,
                            artist = metadata.artist,
                            album = metadata.album,
                            year = metadata.year,
                            mimeType = mimeTypeForExtension(extension),
                            fileSize = sourceSize,
                            // Metadata duration is milliseconds; the import contract stores seconds.
                            durationSeconds =
                                metadata.durationMs
                                    ?.takeIf { it > 0L }
                                    ?.let { (it + 500) / 1000 }
                                    ?.takeIf { it > 0L },
                            sampleRate = metadata.sampleRate,
                            bitDepth = metadata.bitDepth,
                            bitrate = metadata.bitrate?.toLong(),
                            channels = metadata.channels,
                            codec = extension,
                            artworkRelativePath = artworkRelativePath,
                        ),
                    )
                // The database now owns the files; a later failure must not remove them.
                publishedByUs = false
                artworkByUs = false
                ImportResult(
                    outcome = if (result.created) ImportOutcome.IMPORTED else ImportOutcome.DUPLICATE,
                    songId = songId,
                )
            }
        } catch (error: CancellationException) {
            cleanupAfterFailure(partPath, publishedPath, publishedByUs, artworkPath, artworkByUs)
            throw error
        } catch (error: Exception) {
            cleanupAfterFailure(partPath, publishedPath, publishedByUs, artworkPath, artworkByUs)
            Logger.w("IosLocalAudioLibrary", "Local audio import failed type=${error::class.simpleName}")
            ImportResult(ImportOutcome.FAILED, null)
        }
    }

    private suspend fun importLyrics(
        songId: String,
        lyricsPath: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val dao = database.dao()
                if (!dao.cachedLyrics(songId)?.userLyrics.isNullOrBlank()) return@withContext false
                val size = fileSize(lyricsPath)
                if (size !in 1..MAX_LYRICS_BYTES) return@withContext false
                val text = readFileBytes(lyricsPath, size).decodeToString().trim()
                if (text.isBlank()) return@withContext false
                dao.saveUserLyrics(songId, text, null)
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.w("IosLocalAudioLibrary", "Lyrics import failed type=${error::class.simpleName}")
                false
            }
        }

    private suspend fun cleanupAfterFailure(
        partPath: String?,
        publishedPath: String?,
        publishedByUs: Boolean,
        artworkPath: String?,
        artworkByUs: Boolean,
    ) {
        // Only files this import created are removed; pre-existing copies stay untouched.
        withContext(NonCancellable + Dispatchers.IO) {
            partPath?.let { fileManager.removeItemAtPath(it, error = null) }
            if (publishedByUs) publishedPath?.let { fileManager.removeItemAtPath(it, error = null) }
            if (artworkByUs) artworkPath?.let { fileManager.removeItemAtPath(it, error = null) }
        }
    }

    private suspend fun copyWithSha256(
        sourcePath: String,
        partPath: String,
        sourceSize: Long,
    ): String {
        val source = NSFileHandle.fileHandleForReadingAtPath(sourcePath) ?: error("Could not open the selected file")
        try {
            val hashing = HashingSink.sha256(FileSystem.SYSTEM.sink(partPath.toPath()))
            var copied = 0L
            // BufferedSink is not AutoCloseable on Kotlin/Native, so close it explicitly.
            val sink = hashing.buffer()
            try {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val data =
                        source.readDataUpToLength(COPY_CHUNK_BYTES.toULong(), error = null)
                            ?: error("Could not read the selected file")
                    val count = data.length.toLong()
                    if (count == 0L) break
                    check(count <= sourceSize - copied) { "Selected file changed while being copied" }
                    val bytes =
                        data.bytes?.reinterpret<ByteVarOf<Byte>>()?.readBytes(count.toInt())
                            ?: error("Selected file data is unavailable")
                    sink.write(bytes)
                    copied += count
                }
                sink.flush()
            } finally {
                sink.close()
            }
            check(copied == sourceSize) { "Selected file changed while being copied" }
            return hashing.hash.hex()
        } finally {
            source.closeFile()
        }
    }

    private fun readFileBytes(
        path: String,
        size: Long,
    ): ByteArray {
        val file = NSFileHandle.fileHandleForReadingAtPath(path) ?: error("Could not open the lyrics file")
        try {
            val bytes = ByteArray(size.toInt())
            var offset = 0
            while (offset < bytes.size) {
                val data =
                    file.readDataUpToLength((bytes.size - offset).toULong(), error = null)
                        ?: error("Could not read the lyrics file")
                val count = data.length.toInt()
                if (count == 0) break
                val chunk =
                    data.bytes?.reinterpret<ByteVarOf<Byte>>()?.readBytes(count)
                        ?: error("Lyrics data is unavailable")
                chunk.copyInto(bytes, offset)
                offset += count
            }
            check(offset == bytes.size) { "Lyrics file changed while being read" }
            return bytes
        } finally {
            file.closeFile()
        }
    }

    private fun ensureDirectories() {
        for (directory in listOf(audioDirectory, artworkDirectory)) {
            if (!fileManager.fileExistsAtPath(directory)) {
                check(
                    fileManager.createDirectoryAtPath(
                        directory,
                        withIntermediateDirectories = true,
                        attributes = null,
                        error = null,
                    ),
                ) { "Could not create local audio storage" }
            }
        }
    }

    private fun requireFreeSpace(sourceSize: Long) {
        val free =
            (fileManager.attributesOfFileSystemForPath(audioDirectory, error = null)?.get(NSFileSystemFreeSize) as? NSNumber)
                ?.longLongValue
        if (free != null) {
            require(free > sourceSize + FREE_SPACE_RESERVE_BYTES) { "Not enough free space for the import" }
        }
    }

    private fun removePart(partPath: String) {
        fileManager.removeItemAtPath(partPath, error = null)
    }

    /**
     * Resolves a stored relative path only when it is a managed `<directory>/<sha256>.<ext>`
     * name; anything else is refused so a corrupt or foreign database row can never point
     * playback or deletion at another file.
     */
    private fun resolveManagedPath(
        relativePath: String,
        expectedDirectory: String,
        strictName: Boolean = true,
    ): String? {
        if (!isValidLocalRelativePath(relativePath, expectedDirectory)) return null
        val fileName = relativePath.removePrefix("$expectedDirectory/")
        // Single file directly inside the managed directory; playback additionally
        // requires the content-hash name this importer writes.
        if ('/' in fileName) return null
        if (strictName && !MANAGED_FILE_NAME.matches(fileName)) return null
        return "$rootDirectory/$relativePath"
    }

    private fun fileSize(path: String): Long =
        fileManager
            .attributesOfItemAtPath(path, error = null)
            ?.get(NSFileSize)
            ?.toString()
            ?.toLongOrNull()
            ?: -1L

    private fun emptySummary() = IosLocalAudioImportSummary(0, 0, 0, lyricsImported = 0, truncated = false)

    private companion object {
        const val PART_SUFFIX = ".part"
        const val COPY_CHUNK_BYTES = 256 * 1024
        const val MAX_AUDIO_FILE_BYTES = 4L * 1024L * 1024L * 1024L
        const val MAX_LYRICS_BYTES = 2L * 1024L * 1024L
        const val FREE_SPACE_RESERVE_BYTES = 256L * 1024L * 1024L
        const val MAX_CUSTOM_ARTWORK_BYTES = 16 * 1024 * 1024
        val MANAGED_FILE_NAME = Regex("[0-9a-f]{64}\\.[a-z0-9]{2,5}")
        val CONTENT_HASH = Regex("[0-9a-f]{64}")
    }
}

private fun mimeTypeForExtension(extension: String): String? =
    when (extension) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "aiff", "aif" -> "audio/aiff"
        "flac" -> "audio/flac"
        else -> null
    }
