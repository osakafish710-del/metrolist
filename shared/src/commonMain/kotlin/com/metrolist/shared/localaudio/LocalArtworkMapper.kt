package com.metrolist.shared.localaudio

import coil3.Uri
import coil3.map.Mapper
import coil3.request.Options
import coil3.toUri

/**
 * Resolves stored local-artwork identifiers (`hibiki/local-artwork/<file>`) against
 * the platform's local-library root, mirroring `IosPlaylistCoverMapper`.
 * Register it in the platform image loader with the same root the importer
 * copies files into; anything else (remote URLs, other relative paths) is
 * left for the next mapper.
 */
class LocalArtworkMapper(
    private val localLibraryRoot: String,
) : Mapper<String, Uri> {
    override fun map(
        data: String,
        options: Options,
    ): Uri? {
        if (!isLocalArtworkPath(data)) return null
        val root = localLibraryRoot.trimEnd('/')
        if (root.isEmpty()) return null
        return "$root/$data".toUri()
    }
}
