package com.metrolist.shared.playback

import com.metrolist.shared.api.artwork.CanvasPlaybackWatchdog
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.cancelPendingSeeks
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.preferredForwardBufferDuration
import platform.AVFoundation.prerollAtRate
import platform.AVFoundation.preventsDisplaySleepDuringVideoPlayback
import platform.AVFoundation.rate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.status
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import kotlin.math.abs
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@OptIn(ExperimentalForeignApi::class)
internal class IosMusicVideoSurfacePlayer(
    url: String,
    headers: Map<String, String>,
) {
    private val player = AVPlayer()
    val layer = AVPlayerLayer.playerLayerWithPlayer(player)
    private var closed = false
    private var surfaceGeneration = 0L
    private var attachedSurfaceGeneration: Long? = null

    // The player screen and the study-mode overlay can hold the same
    // surface at once; only the last detach pauses it, otherwise closing
    // study mode would freeze the MV underneath.
    private var attachCount = 0
    private val seekLifecycle = MusicVideoSeekLifecycle()
    private val driftRetryPolicy = MusicVideoDriftRetryPolicy(SLOW_SEEK_THRESHOLD_MS, MAX_SLOW_SEEK_CORRECTIONS)
    var driftRecoveryFailed = false
        private set
    private var latestTargetPositionMs = 0L
    private var latestTargetUpdatedAt: TimeMark? = null
    private var latestPlaybackSpeed = 1f
    private var userSeekPending = false
    private var forceSeekPending = false
    val positionSynchronized: Boolean
        get() = seekLifecycle.positionSynchronized
    private val foreground: Boolean
        get() = seekLifecycle.isForeground
    private var expectingProgress = false
    private var lastPositionMs: Long? = null
    private var renderedProgress = 0L
    private var completedSeekGeneration = 0L
    private var lastProgressSeekGeneration = 0L
    private var seekCooldownStartedAt: TimeMark? = null
    private val watchdog = CanvasPlaybackWatchdog()
    private val watchdogClock = TimeSource.Monotonic.markNow()
    private var failureObserver: Any? = null
    private var didFail = false

    // True once preload() has warmed the item near the audio position, so the
    // first frame can be shown as soon as the layer is ready instead of
    // waiting for the exact-position seek to land.
    var preloaded = false
        private set

    init {
        player.muted = true
        player.preventsDisplaySleepDuringVideoPlayback = false
        setFillContainer(false)
        val nativeUrl = NSURL.URLWithString(url)
        if (nativeUrl != null) {
            val asset =
                AVURLAsset(
                    uRL = nativeUrl,
                    options = headers.takeIf { it.isNotEmpty() }?.let { mapOf("AVURLAssetHTTPHeaderFieldsKey" to it) },
                )
            val item = AVPlayerItem(asset = asset)
            // Small forward buffer: first frame sooner and less data used
            // while the muted surface is only catching up to the audio. A few
            // seconds also covers the drift between preload refreshes.
            item.preferredForwardBufferDuration = 4.0
            player.replaceCurrentItemWithPlayerItem(item)
            failureObserver =
                NSNotificationCenter.defaultCenter.addObserverForName(
                    AVPlayerItemFailedToPlayToEndTimeNotification,
                    item,
                    NSOperationQueue.mainQueue,
                ) {
                    didFail = true
                }
        }
    }

    val failed: Boolean
        get() = closed || didFail || player.currentItem == null || player.currentItem?.status == AVPlayerItemStatusFailed

    val ready: Boolean
        get() = !closed && layer.readyForDisplay

    fun setFillContainer(fillContainer: Boolean) {
        if (!closed) {
            // Hibiki always aspect-fits the MV: the player artwork box is
            // square, so filling it crops a 16:9 video down to its center
            // and the picture looks wrong. Letterbox margins stay clear so
            // the blurred player backdrop shows through instead of bars.
            layer.videoGravity = AVLayerVideoGravityResizeAspect
            layer.backgroundColor = null
        }
    }

    fun attach(): Long =
        (++surfaceGeneration).also {
            attachedSurfaceGeneration = it
            attachCount++
        }

    /**
     * Warm the item at [positionMs] while still in audio mode. When the
     * audio is playing, play muted in sync with it: the buffered window
     * then always covers the current position and the first MV press only
     * reveals an already-playing frame. The previous paused seek-refresh
     * every 15s left the frame stale and its buffer behind the audio, so
     * the press still waited on a seek into unbuffered video. When the
     * audio is paused, seek to the position and preroll instead. Called
     * about once a second by the controller when the MV preload setting
     * allows it on the current network.
     */
    fun preload(
        positionMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
    ) {
        if (closed) return
        setForeground(true)
        synchronize(positionMs, playing = playing, playbackSpeed = playbackSpeed, surfaceVisible = true)
        // Only claim preloaded once the item is ready AND positioned at the
        // audio position; ReadyToPlay alone used to reveal a stale frame
        // and then jump seconds later.
        preloaded =
            player.currentItem?.status == AVPlayerItemStatusReadyToPlay &&
            seekLifecycle.positionSynchronized
        if (preloaded && !playing && player.rate == 0f) {
            player.prerollAtRate(1f) { }
        }
    }

    /** Stop muted preload playback (backgrounded, guest lock, cast). */
    fun pausePreload() {
        if (closed || attachCount > 0) return
        expectingProgress = false
        watchdog.reset()
        if (player.rate != 0f) player.pause()
    }

    fun synchronize(
        positionMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
        surfaceVisible: Boolean = true,
    ) {
        if (closed) return
        if (!surfaceVisible) {
            expectingProgress = false
            watchdog.reset()
            cancelPendingSeek()
            seekLifecycle.markUnsynchronized()
            player.pause()
            return
        }
        val startingPlayback = playing && !expectingProgress
        if (expectingProgress != playing) {
            expectingProgress = playing
            watchdog.reset()
        }
        latestPlaybackSpeed = playbackSpeed
        val targetPositionMs = positionMs.coerceAtLeast(0L)
        val targetDeltaMs = targetPositionMs - latestTargetPositionMs
        val targetUpdateElapsedMs = latestTargetUpdatedAt?.elapsedNow()?.inWholeMilliseconds ?: 0L
        val expectedPlaybackAdvanceMs = if (expectingProgress) (targetUpdateElapsedMs * playbackSpeed).toLong() else 0L
        if (isMaterialMusicVideoTargetChange(targetDeltaMs, expectedPlaybackAdvanceMs, SEEK_USER_TARGET_CHANGE_TOLERANCE_MS)) {
            driftRetryPolicy.reset()
            driftRecoveryFailed = false
            userSeekPending = true
            seekLifecycle.markUnsynchronized()
        }
        latestTargetPositionMs = targetPositionMs
        latestTargetUpdatedAt = TimeSource.Monotonic.markNow()
        // A preloaded frame can be seconds stale by the time MV is pressed;
        // seek on start instead of slowly rate-chasing from behind.
        if (startingPlayback && abs(targetPositionMs - currentPositionMs()) > SEEK_DRIFT_TOLERANCE_MS) {
            forceSeekPending = true
            seekLifecycle.markUnsynchronized()
        }
        applyPendingSeek()
        // Do not start from 0 while the first seek is still landing; that is the
        // visible rewind-then-jump when switching to video. Once a frame has
        // rendered, keep playing through correction seeks: pausing while the
        // audio moves on only makes the video fall further behind.
        val hasRenderedFrame = completedSeekGeneration > 0L || preloaded
        if (playing && (seekLifecycle.positionSynchronized || driftRecoveryFailed || hasRenderedFrame)) {
            adjustRate(effectiveTargetMs() - currentPositionMs())
        } else if (player.rate != 0f) {
            player.pause()
        }
    }

    fun setForeground(isForeground: Boolean) {
        if (closed || foreground == isForeground) return
        val wasForeground = foreground
        seekLifecycle.setForeground(isForeground)
        if (!isForeground) {
            expectingProgress = false
            watchdog.reset()
            cancelPendingSeek()
            userSeekPending = false
            forceSeekPending = false
            seekCooldownStartedAt = null
            driftRetryPolicy.reset()
            driftRecoveryFailed = false
            player.pause()
        } else if (!wasForeground && isForeground) {
            userSeekPending = false
            forceSeekPending = false
            seekCooldownStartedAt = null
            driftRetryPolicy.reset()
            driftRecoveryFailed = false
        }
    }

    fun applyPendingSeek() {
        val itemReady = player.currentItem?.status == AVPlayerItemStatusReadyToPlay
        if (closed || !itemReady || !foreground) return
        if (seekLifecycle.seekInFlight) return
        // Extrapolate the audio position to now; chasing the last reported
        // position leaves the video behind by the reporting interval.
        val targetPositionMs = effectiveTargetMs()
        val driftMs = targetPositionMs - currentPositionMs()
        if (abs(driftMs) <= SEEK_DRIFT_TOLERANCE_MS) {
            userSeekPending = false
            forceSeekPending = false
            seekLifecycle.markSynchronized()
            if (expectingProgress) adjustRate(driftMs)
            return
        }
        // Moderate drift while playing is corrected by rate, not by seeking:
        // a seek stalls rendering and lands behind again. Rate catch-up is
        // smooth and converges in a couple of seconds.
        if (expectingProgress && !userSeekPending && !forceSeekPending &&
            abs(driftMs) <= RATE_CORRECTION_MAX_DRIFT_MS
        ) {
            seekLifecycle.markSynchronized()
            adjustRate(driftMs)
            return
        }
        val sinceLastSeekMs = seekCooldownStartedAt?.elapsedNow()?.inWholeMilliseconds
        if (sinceLastSeekMs != null && sinceLastSeekMs < SEEK_RETRY_COOLDOWN_MS &&
            !userSeekPending && !forceSeekPending && abs(driftMs) <= SEEK_COOLDOWN_BYPASS_DRIFT_MS &&
            completedSeekGeneration > 0L
        ) {
            return
        }
        if (!driftRetryPolicy.shouldRetry(userSeekPending || forceSeekPending)) {
            driftRecoveryFailed = true
            return
        }
        userSeekPending = false
        forceSeekPending = false
        val currentSeekGeneration = seekLifecycle.beginSeek() ?: return
        // Aim slightly ahead while playing so the seek lands on the audio
        // position instead of behind it.
        val seekTargetMs = if (expectingProgress) targetPositionMs + SEEK_LEAD_MS else targetPositionMs
        val target = CMTimeMakeWithSeconds(seekTargetMs.coerceAtLeast(0L) / 1000.0, 600)
        // A small tolerance lands close to the target; the old 0.75s window
        // could leave the video visibly behind the audio for good.
        val tolerance = CMTimeMakeWithSeconds(SEEK_TOLERANCE_SECONDS, 600)
        val seekStartedAt = TimeSource.Monotonic.markNow()
        player.seekToTime(target, toleranceBefore = tolerance, toleranceAfter = tolerance) { finished ->
            if (!seekLifecycle.isCurrentSeek(currentSeekGeneration)) return@seekToTime
            val seekDurationMs = seekStartedAt.elapsedNow().inWholeMilliseconds
            val remainingDriftMs = effectiveTargetMs() - currentPositionMs()
            // Within rate-correction range counts as aligned: the rate
            // adjustment closes the rest without another stalling seek.
            val stillAligned = abs(remainingDriftMs) <= RATE_CORRECTION_MAX_DRIFT_MS
            if (!seekLifecycle.completeSeek(currentSeekGeneration, finished, synchronized = stillAligned)) {
                driftRetryPolicy.recordSeek(seekDurationMs, succeeded = false)
                if (driftRetryPolicy.exhausted) {
                    driftRecoveryFailed = true
                    seekLifecycle.markUnsynchronized()
                    return@seekToTime
                }
                if (foreground) {
                    if (userSeekPending || forceSeekPending) {
                        seekCooldownStartedAt = null
                        applyPendingSeek()
                    } else {
                        seekCooldownStartedAt = TimeSource.Monotonic.markNow()
                    }
                }
                return@seekToTime
            }
            driftRetryPolicy.recordSeek(seekDurationMs, succeeded = stillAligned)
            completedSeekGeneration++
            seekCooldownStartedAt = TimeSource.Monotonic.markNow()
            if (!stillAligned) {
                seekLifecycle.markUnsynchronized()
                if (driftRetryPolicy.exhausted) {
                    driftRecoveryFailed = true
                    return@seekToTime
                }
            } else if (expectingProgress) {
                adjustRate(remainingDriftMs)
            }
            if (userSeekPending || forceSeekPending || !stillAligned) {
                // Audio kept moving during the seek; chase it now instead of
                // waiting out the cooldown visibly out of sync.
                seekCooldownStartedAt = null
                applyPendingSeek()
            }
        }
    }

    private fun currentPositionMs(): Long {
        val seconds = CMTimeGetSeconds(player.currentTime())
        return if (seconds.isFinite()) (seconds * 1000.0).toLong() else 0L
    }

    private fun effectiveTargetMs(): Long {
        if (!expectingProgress) return latestTargetPositionMs
        val elapsedMs = latestTargetUpdatedAt?.elapsedNow()?.inWholeMilliseconds ?: 0L
        val extrapolatedMs = (elapsedMs.coerceAtMost(MAX_TARGET_EXTRAPOLATION_MS) * latestPlaybackSpeed).toLong()
        return latestTargetPositionMs + extrapolatedMs
    }

    /**
     * Nudge the muted video rate so it converges on the audio position:
     * faster when behind, slower when ahead, exact speed once within
     * [RATE_DEADBAND_MS]. Called on every position update and on the
     * surface loop, so the correction tracks the current drift.
     */
    private fun adjustRate(driftMs: Long) {
        if (!expectingProgress) return
        val factor =
            when {
                driftMs > RATE_DEADBAND_MS -> {
                    (1f + (driftMs - RATE_DEADBAND_MS) / RATE_CATCH_UP_DIVISOR_MS).coerceAtMost(MAX_RATE_FACTOR)
                }

                driftMs < -RATE_DEADBAND_MS -> {
                    (1f + (driftMs + RATE_DEADBAND_MS) / RATE_SLOW_DOWN_DIVISOR_MS).coerceAtLeast(MIN_RATE_FACTOR)
                }

                else -> {
                    1f
                }
            }
        val desiredRate = latestPlaybackSpeed * factor
        if (abs(player.rate - desiredRate) > RATE_EPSILON) {
            player.rate = desiredRate
        }
    }

    fun hasFailed(): Boolean {
        if (failed) return true
        val seconds = CMTimeGetSeconds(player.currentTime())
        if (seconds.isFinite()) {
            val positionMs = (seconds * 1000.0).toLong()
            val previousPositionMs = lastPositionMs
            if (ready && previousPositionMs != null &&
                positionMs - previousPositionMs in 1..MAX_NATURAL_PROGRESS_STEP_MS &&
                completedSeekGeneration == lastProgressSeekGeneration
            ) {
                renderedProgress++
            }
            lastPositionMs = positionMs
            lastProgressSeekGeneration = completedSeekGeneration
        }
        return watchdog.isStalled(watchdogClock.elapsedNow().inWholeMilliseconds, renderedProgress, expectingProgress && foreground)
    }

    fun detach(surfaceGeneration: Long) {
        if (closed) return
        attachCount = (attachCount - 1).coerceAtLeast(0)
        if (attachCount > 0) return
        attachedSurfaceGeneration = null
        seekLifecycle.setForeground(false)
        expectingProgress = false
        cancelPendingSeek()
        userSeekPending = false
        forceSeekPending = false
        seekCooldownStartedAt = null
        watchdog.reset()
        player.pause()
    }

    fun close() {
        if (closed) return
        attachCount = 0
        attachedSurfaceGeneration = null
        seekLifecycle.setForeground(false)
        expectingProgress = false
        cancelPendingSeek()
        userSeekPending = false
        forceSeekPending = false
        watchdog.reset()
        player.pause()
        closed = true
        failureObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        failureObserver = null
        layer.player = null
        player.replaceCurrentItemWithPlayerItem(null)
    }

    private companion object {
        const val MAX_NATURAL_PROGRESS_STEP_MS = 2_000L

        // Drift at or below this is treated as in sync. The old 750ms /
        // 1500ms tolerances let the video sit over a second behind the
        // audio indefinitely, which reads as broken lip sync.
        const val SEEK_DRIFT_TOLERANCE_MS = 250L
        const val SEEK_USER_TARGET_CHANGE_TOLERANCE_MS = 1_500L
        const val SEEK_RETRY_COOLDOWN_MS = 500L
        const val SEEK_COOLDOWN_BYPASS_DRIFT_MS = 1_500L
        const val SLOW_SEEK_THRESHOLD_MS = 2_000L
        const val MAX_SLOW_SEEK_CORRECTIONS = 5
        const val SEEK_TOLERANCE_SECONDS = 0.2
        const val SEEK_LEAD_MS = 200L
        const val MAX_TARGET_EXTRAPOLATION_MS = 2_000L

        // Playing drift within this range is closed by rate adjustment
        // instead of seeking; beyond it, seek immediately.
        const val RATE_CORRECTION_MAX_DRIFT_MS = 700L
        const val RATE_DEADBAND_MS = 80L
        const val RATE_CATCH_UP_DIVISOR_MS = 1_000f
        const val RATE_SLOW_DOWN_DIVISOR_MS = 1_200f
        const val MAX_RATE_FACTOR = 1.35f
        const val MIN_RATE_FACTOR = 0.7f
        const val RATE_EPSILON = 0.01f
    }

    private fun cancelPendingSeek() {
        seekLifecycle.cancelSeek()
        player.currentItem?.cancelPendingSeeks()
    }
}
