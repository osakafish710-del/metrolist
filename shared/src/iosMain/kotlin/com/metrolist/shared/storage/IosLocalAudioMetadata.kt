package com.metrolist.shared.storage

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVarOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.pointed
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.Image
import org.jetbrains.skia.impl.use
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMetadataItem
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.commonKey
import platform.AVFoundation.commonMetadata
import platform.AVFoundation.dataValue
import platform.AVFoundation.estimatedDataRate
import platform.AVFoundation.formatDescriptions
import platform.AVFoundation.metadata
import platform.AVFoundation.stringValue
import platform.AVFoundation.tracksWithMediaType
import platform.CoreMedia.CMAudioFormatDescriptionGetStreamBasicDescription
import platform.CoreMedia.CMTimeGetSeconds
import platform.Foundation.NSData
import platform.Foundation.NSURL
import kotlin.coroutines.resume
import kotlin.math.roundToLong

/**
 * Tag and stream information read from a local audio file. Every field is best-effort:
 * files without tags fall back to the file name for [title] and null elsewhere.
 */
internal data class IosLocalAudioMetadata(
    val title: String,
    val artist: String?,
    val album: String?,
    val year: Int?,
    val durationMs: Long?,
    val sampleRate: Int?,
    val bitDepth: Int?,
    val bitrate: Int?,
    val channels: Int?,
    val artwork: IosLocalArtwork?,
)

/** Embedded cover art that passed size and decode validation. */
internal data class IosLocalArtwork(
    val bytes: ByteArray,
    val extension: String,
) {
    override fun equals(other: Any?): Boolean = other is IosLocalArtwork && extension == other.extension && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + extension.hashCode()
}

private const val MAX_ARTWORK_BYTES = 10 * 1024 * 1024
private const val MAX_ARTWORK_DIMENSION = 8192
private const val METADATA_LOAD_TIMEOUT_MS = 15_000L

/**
 * Reads metadata for the audio file at [path]. [fallbackTitle] (usually the original file
 * name without extension) is used when the file carries no title tag. Never throws for
 * unreadable tags; a file AVFoundation cannot parse at all still yields a fallback record
 * so the import can proceed and playback decides whether the file is playable.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal suspend fun readIosLocalAudioMetadata(
    path: String,
    fallbackTitle: String,
): IosLocalAudioMetadata =
    withContext(Dispatchers.IO) {
        val asset = AVURLAsset(uRL = NSURL.fileURLWithPath(path), options = null)
        loadAssetValues(asset)
        val items = (asset.commonMetadata + asset.metadata).filterIsInstance<AVMetadataItem>()

        fun text(commonKey: String): String? =
            items
                .firstOrNull { it.commonKey == commonKey }
                ?.stringValue
                ?.trim()
                ?.takeIf(String::isNotBlank)
        val durationMs =
            CMTimeGetSeconds(asset.duration)
                .takeIf { it.isFinite() && it > 0.0 }
                ?.times(1000.0)
                ?.roundToLong()
                ?.takeIf { it > 0L }
        val track = asset.tracksWithMediaType(AVMediaTypeAudio).firstOrNull() as? AVAssetTrack
        var sampleRate: Int? = null
        var bitDepth: Int? = null
        var channels: Int? = null
        val formatDescription = track?.formatDescriptions?.firstOrNull()
        if (formatDescription != null) {
            // formatDescriptions elements are CMAudioFormatDescriptionRef values.
            @Suppress("UNCHECKED_CAST")
            val description = formatDescription as? kotlinx.cinterop.CPointer<*>
            val basic =
                description
                    ?.let {
                        CMAudioFormatDescriptionGetStreamBasicDescription(it.reinterpret())
                    }?.pointed
            if (basic != null) {
                sampleRate =
                    basic.mSampleRate
                        .takeIf { it > 0.0 }
                        ?.roundToLong()
                        ?.toInt()
                // Compressed formats report 0 bits per channel; only PCM/FLAC-style depths count.
                bitDepth = basic.mBitsPerChannel.toInt().takeIf { it in 8..64 }
                channels = basic.mChannelsPerFrame.toInt().takeIf { it in 1..64 }
            }
        }
        val estimatedBitrate =
            track
                ?.estimatedDataRate
                ?.takeIf { it > 0f }
                ?.roundToLong()
                ?.toInt()
        IosLocalAudioMetadata(
            title = text("title") ?: fallbackTitle,
            artist = text("artist"),
            album = text("albumName"),
            year = text("creationDate")?.take(4)?.toIntOrNull()?.takeIf { it in 1000..9999 },
            durationMs = durationMs,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            bitrate = estimatedBitrate,
            channels = channels,
            artwork = items.firstNotNullOfOrNull { item -> item.artworkOrNull() },
        )
    }

@OptIn(ExperimentalForeignApi::class)
private suspend fun loadAssetValues(asset: AVURLAsset) {
    // Synchronous property access would load lazily on this thread anyway; asking AVFoundation
    // to load first keeps a corrupt file from stalling the import indefinitely.
    withTimeoutOrNull(METADATA_LOAD_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            asset.loadValuesAsynchronouslyForKeys(listOf("duration", "commonMetadata", "metadata", "tracks")) {
                if (continuation.isActive) continuation.resume(Unit)
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun AVMetadataItem.artworkOrNull(): IosLocalArtwork? {
    if (commonKey != "artwork") return null
    val data = dataValue ?: return null
    return validateArtwork(data)
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun validateArtwork(data: NSData): IosLocalArtwork? {
    val length = data.length.toLong()
    if (length !in 1..MAX_ARTWORK_BYTES.toLong()) return null
    val bytes =
        data.bytes?.reinterpret<ByteVarOf<Byte>>()?.readBytes(length.toInt()) ?: return null
    val extension =
        when {
            bytes.isJpeg() -> "jpg"
            bytes.isPng() -> "png"
            else -> return null
        }
    // Decode once so a truncated or non-image payload is never stored as cover art.
    val decoded =
        runCatching {
            Image.makeFromEncoded(bytes).use { image ->
                image.width in 1..MAX_ARTWORK_DIMENSION && image.height in 1..MAX_ARTWORK_DIMENSION
            }
        }.getOrDefault(false)
    return if (decoded) IosLocalArtwork(bytes, extension) else null
}

private fun ByteArray.isJpeg(): Boolean =
    size >= 3 &&
        this[0] == 0xFF.toByte() &&
        this[1] == 0xD8.toByte() &&
        this[2] == 0xFF.toByte()

private fun ByteArray.isPng(): Boolean =
    size >= 8 &&
        this[0] == 0x89.toByte() &&
        this[1] == 'P'.code.toByte() &&
        this[2] == 'N'.code.toByte() &&
        this[3] == 'G'.code.toByte()
