/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.hibiki_audio
import com.metrolist.shared.generated.resources.hibiki_mv
import com.metrolist.shared.generated.resources.hibiki_study_date
import com.metrolist.shared.generated.resources.hibiki_study_dim
import com.metrolist.shared.generated.resources.hibiki_study_mode
import com.metrolist.shared.generated.resources.hibiki_weekday_fri
import com.metrolist.shared.generated.resources.hibiki_weekday_mon
import com.metrolist.shared.generated.resources.hibiki_weekday_sat
import com.metrolist.shared.generated.resources.hibiki_weekday_sun
import com.metrolist.shared.generated.resources.hibiki_weekday_thu
import com.metrolist.shared.generated.resources.hibiki_weekday_tue
import com.metrolist.shared.generated.resources.hibiki_weekday_wed
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

private val StudyBackgroundTop = Color(0xFF2A1A2E)
private val StudyBackgroundMiddle = Color(0xFF171221)
private val StudyBackgroundBottom = Color(0xFF0C0A14)
private val StudyBadge = Color(0xFF7B5CC9)
private val StudyText = Color(0xFFF2EFFA)
private val StudyMutedText = Color(0xFFB8B2CC)
private val StudyPlayContainer = Color(0xFF3A3648)

/**
 * Hibiki study mode, following the mock: purple badge top-right, a large bold
 * clock with the date under it, artwork, one title/artist line, a thin seek
 * bar and previous/play/next. Portrait stacks clock over artwork; landscape
 * puts the artwork on the left and the clock column on the right. No timer.
 * The top-left buttons dim the screen (tap anywhere to bring it back) and
 * close study mode. MV is off by default here even if MV mode is active
 * underneath; the MV pill reveals the video in place of the artwork, and
 * hiding it again (or closing study mode) leaves MV mode itself untouched.
 */
@Composable
fun StudyModeOverlay(
    currentSong: SongItem?,
    isPlaying: Boolean,
    positionMs: StateFlow<Long>,
    durationMs: Long,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean,
    playbackEnabled: Boolean,
    onTogglePlay: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    showVideoButton: Boolean = false,
    isVideoModeActive: Boolean = false,
    isVideoResolving: Boolean = false,
    onSetVideoMode: (Boolean) -> Unit = {},
    videoSurface: @Composable (Modifier) -> Unit = {},
) {
    var dimmed by remember { mutableStateOf(false) }
    // Local to study mode: default is the traditional clock + artwork.
    var studyVideoVisible by remember { mutableStateOf(false) }
    val showVideo = studyVideoVisible && isVideoModeActive
    var now by remember { mutableStateOf(Clock.System.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Clock.System.now()
            val millis = now.toEpochMilliseconds()
            delay(60_000L - (millis % 60_000L))
        }
    }
    val local = now.toLocalDateTime(TimeZone.currentSystemDefault())
    val clockText = "${local.hour}:${local.minute.toString().padStart(2, '0')}"
    val weekday =
        stringResource(
            when (local.date.dayOfWeek) {
                DayOfWeek.MONDAY -> Res.string.hibiki_weekday_mon
                DayOfWeek.TUESDAY -> Res.string.hibiki_weekday_tue
                DayOfWeek.WEDNESDAY -> Res.string.hibiki_weekday_wed
                DayOfWeek.THURSDAY -> Res.string.hibiki_weekday_thu
                DayOfWeek.FRIDAY -> Res.string.hibiki_weekday_fri
                DayOfWeek.SATURDAY -> Res.string.hibiki_weekday_sat
                DayOfWeek.SUNDAY -> Res.string.hibiki_weekday_sun
            },
        )
    val dateText =
        stringResource(
            Res.string.hibiki_study_date,
            local.date.monthNumber,
            local.date.day,
            weekday,
        )

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(StudyBackgroundTop, StudyBackgroundMiddle, StudyBackgroundBottom),
                    ),
                ),
    ) {
        // Warm glow in the top-right corner, as in the mock.
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .size(420.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF8A5A3A).copy(alpha = 0.32f), Color.Transparent),
                        ),
                    ),
        )
        val landscape = maxWidth > maxHeight
        val boxMaxWidth = maxWidth
        val boxMaxHeight = maxHeight
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .alpha(if (dimmed) 0.04f else 1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            if (landscape) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 48.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                ) {
                    val artworkSize = minOf(boxMaxHeight * 0.72f, boxMaxWidth * 0.38f)
                    if (showVideo) {
                        Box(
                            modifier =
                                Modifier
                                    .width(minOf(boxMaxWidth * 0.52f, boxMaxHeight * 1.1f))
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color(0xFF2E2A3D)),
                        ) {
                            videoSurface(Modifier.fillMaxSize())
                        }
                    } else {
                        StudyArtwork(currentSong, Modifier.size(artworkSize))
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        StudyClock(
                            clockText = clockText,
                            dateText = dateText,
                            clockFontSize = minOf(boxMaxWidth.value * 0.16f, boxMaxHeight.value * 0.30f, 132f),
                        )
                        Spacer(Modifier.height(20.dp))
                        StudySongLine(currentSong)
                        if (showVideoButton) {
                            Spacer(Modifier.height(12.dp))
                            StudyVideoPill(
                                videoVisible = studyVideoVisible,
                                resolving = isVideoResolving,
                                onClick = {
                                    studyVideoVisible = !studyVideoVisible
                                    if (studyVideoVisible && !isVideoModeActive) onSetVideoMode(true)
                                },
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        StudySeekBar(
                            currentSong = currentSong,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            enabled = playbackEnabled,
                            onSeek = onSeek,
                        )
                        Spacer(Modifier.height(10.dp))
                        StudyTransport(
                            isPlaying = isPlaying,
                            playbackEnabled = playbackEnabled && currentSong != null,
                            canSkipPrevious = canSkipPrevious,
                            canSkipNext = canSkipNext,
                            onTogglePlay = onTogglePlay,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                        )
                    }
                }
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(minOf(boxMaxHeight * 0.085f, 72.dp)))
                    StudyClock(
                        clockText = clockText,
                        dateText = dateText,
                        clockFontSize = minOf(boxMaxWidth.value * 0.30f, boxMaxHeight.value * 0.16f, 148f),
                    )
                    Spacer(Modifier.height(32.dp))
                    val artworkSize = minOf(boxMaxWidth * 0.66f, boxMaxHeight * 0.32f)
                    if (showVideo) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color(0xFF2E2A3D)),
                        ) {
                            videoSurface(Modifier.fillMaxSize())
                        }
                    } else {
                        StudyArtwork(currentSong, Modifier.size(artworkSize))
                    }
                    Spacer(Modifier.height(24.dp))
                    StudySongLine(currentSong)
                    if (showVideoButton) {
                        Spacer(Modifier.height(14.dp))
                        StudyVideoPill(
                            videoVisible = studyVideoVisible,
                            resolving = isVideoResolving,
                            onClick = {
                                studyVideoVisible = !studyVideoVisible
                                if (studyVideoVisible && !isVideoModeActive) onSetVideoMode(true)
                            },
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    StudySeekBar(
                        currentSong = currentSong,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        enabled = playbackEnabled,
                        onSeek = onSeek,
                    )
                    Spacer(Modifier.height(16.dp))
                    StudyTransport(
                        isPlaying = isPlaying,
                        playbackEnabled = playbackEnabled && currentSong != null,
                        canSkipPrevious = canSkipPrevious,
                        canSkipNext = canSkipNext,
                        onTogglePlay = onTogglePlay,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                    )
                    Spacer(Modifier.weight(1f))
                }
            }

            Row(
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 20.dp, top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StudyTopButton(
                    icon = MetrolistIcons.Outlined.Close,
                    contentDescription = stringResource(Res.string.close),
                    onClick = onClose,
                )
                StudyTopButton(
                    icon = MetrolistIcons.Outlined.DarkMode,
                    contentDescription = stringResource(Res.string.hibiki_study_dim),
                    onClick = { dimmed = true },
                )
            }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 20.dp, top = 20.dp)
                        .clip(RoundedCornerShape(50))
                        .background(StudyBadge)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text(
                    text = stringResource(Res.string.hibiki_study_mode),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        if (dimmed) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clickable { dimmed = false },
            )
        }
    }
}

@Composable
private fun StudyTopButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier =
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = StudyText,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun StudyClock(
    clockText: String,
    dateText: String,
    clockFontSize: Float,
) {
    Text(
        text = clockText,
        color = StudyText,
        fontSize = clockFontSize.sp,
        lineHeight = clockFontSize.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = dateText,
        color = StudyMutedText,
        fontSize = 20.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

@Composable
private fun StudyArtwork(
    currentSong: SongItem?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier.aspectRatio(1f).clip(shape).background(Color(0xFF2E2A3D)),
        contentAlignment = Alignment.Center,
    ) {
        val thumbnail = currentSong?.thumbnail
        if (!thumbnail.isNullOrBlank()) {
            AsyncImage(
                url = thumbnail,
                modifier = Modifier.fillMaxSize(),
                shape = shape,
            )
        } else {
            Icon(
                imageVector = MetrolistIcons.Rounded.MusicNote,
                contentDescription = null,
                tint = StudyMutedText,
                modifier = Modifier.size(64.dp),
            )
        }
    }
}

@Composable
private fun StudySongLine(currentSong: SongItem?) {
    val artists = currentSong?.artists?.joinToString(", ") { it.name }.orEmpty()
    val line =
        when {
            currentSong == null -> ""
            artists.isBlank() -> currentSong.title
            else -> "${currentSong.title}  •  $artists"
        }
    Text(
        text = line,
        color = StudyText.copy(alpha = 0.85f),
        fontSize = 17.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudySeekBar(
    currentSong: SongItem?,
    positionMs: StateFlow<Long>,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    val position by positionMs.collectAsState()
    var dragFraction by remember(currentSong?.id) { mutableStateOf<Float?>(null) }
    val fraction =
        dragFraction
            ?: if (durationMs > 0L) {
                (position.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    val seekEnabled = enabled && currentSong != null && durationMs > 0L
    // Custom thumb/track only exist on the SliderState overload; keep the
    // state synced to playback position (or the in-progress drag) each frame.
    val sliderState = rememberSliderState(value = fraction)
    sliderState.value = fraction
    Slider(
        state = sliderState,
        onValueChange = { dragFraction = it },
        onValueChangeFinished = {
            dragFraction?.let { onSeek((it.coerceIn(0f, 1f) * durationMs).toLong()) }
            dragFraction = null
        },
        enabled = seekEnabled,
        colors =
            SliderDefaults.colors(
                thumbColor = StudyText,
                activeTrackColor = StudyText.copy(alpha = 0.85f),
                inactiveTrackColor = StudyText.copy(alpha = 0.30f),
                disabledThumbColor = StudyText.copy(alpha = 0.5f),
                disabledActiveTrackColor = StudyText.copy(alpha = 0.5f),
                disabledInactiveTrackColor = StudyText.copy(alpha = 0.18f),
            ),
        modifier = Modifier.fillMaxWidth(),
        // Hibiki mock: thin line with a small round thumb.
        thumb = {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(StudyText),
            )
        },
        track = { state ->
            Box(Modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.CenterStart) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(StudyText.copy(alpha = 0.30f)),
                )
                Box(
                    Modifier
                        .fillMaxWidth(state.value.coerceIn(0f, 1f))
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(StudyText.copy(alpha = 0.85f)),
                )
            }
        },
    )
}

@Composable
private fun StudyTransport(
    isPlaying: Boolean,
    playbackEnabled: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean,
    onTogglePlay: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(36.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onSkipPrevious,
            enabled = playbackEnabled && canSkipPrevious,
            modifier = Modifier.size(56.dp),
        ) {
            Icon(
                imageVector = MetrolistIcons.Rounded.SkipPrevious,
                contentDescription = stringResource(Res.string.previous),
                tint = StudyText,
                modifier = Modifier.size(36.dp),
            )
        }
        FilledIconButton(
            onClick = onTogglePlay,
            enabled = playbackEnabled,
            shapes = IconButtonDefaults.shapes(shape = CircleShape),
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = StudyPlayContainer,
                    contentColor = Color.White,
                    disabledContainerColor = StudyPlayContainer.copy(alpha = 0.5f),
                    disabledContentColor = Color.White.copy(alpha = 0.5f),
                ),
            modifier = Modifier.size(72.dp),
        ) {
            Icon(
                imageVector =
                    if (isPlaying) {
                        MetrolistIcons.Rounded.Pause
                    } else {
                        MetrolistIcons.Rounded.PlayArrow
                    },
                contentDescription =
                    stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                modifier = Modifier.size(38.dp),
            )
        }
        IconButton(
            onClick = onSkipNext,
            enabled = playbackEnabled && canSkipNext,
            modifier = Modifier.size(56.dp),
        ) {
            Icon(
                imageVector = MetrolistIcons.Rounded.SkipNext,
                contentDescription = stringResource(Res.string.next),
                tint = StudyText,
                modifier = Modifier.size(36.dp),
            )
        }
    }
}

@Composable
private fun StudyVideoPill(
    videoVisible: Boolean,
    resolving: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (videoVisible) StudyBadge else Color.White.copy(alpha = 0.14f))
                .clickable { onClick() }
                .padding(horizontal = 28.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (resolving && videoVisible) {
            CircularProgressIndicator(
                color = StudyText,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Text(
                text = stringResource(if (videoVisible) Res.string.hibiki_audio else Res.string.hibiki_mv),
                color = StudyText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
