/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.db.entities

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * A user-imported audio file. Kept apart from `cached_audio`: cache/download
 * reconcile and quarantine logic deletes managed files, and must never be able
 * to delete a file the user imported. Paths are relative to the platform's
 * local-library root (see `com.metrolist.shared.localaudio`), never absolute,
 * so they survive the app container moving. The song id is `local_<sha256>`,
 * so the primary key already deduplicates by content.
 */
@Entity(
    tableName = "local_audio",
    indices = [
        Index(value = ["relativePath"], unique = true),
        Index(value = ["importedAt"]),
    ],
)
data class LocalAudioEntity(
    @PrimaryKey val songId: String,
    val relativePath: String,
    val originalFileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long,
    val durationSeconds: Long? = null,
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    val bitrate: Long? = null,
    val channels: Int? = null,
    val codec: String? = null,
    val artworkRelativePath: String? = null,
    val customArtworkRelativePath: String? = null,
    val importedAt: Long,
) {
    /** User-picked artwork wins over the artwork extracted from the file. */
    val effectiveArtworkRelativePath: String?
        get() = customArtworkRelativePath ?: artworkRelativePath
}
