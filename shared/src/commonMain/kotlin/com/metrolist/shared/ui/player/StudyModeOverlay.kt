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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.hibiki_study_dim
import com.metrolist.shared.generated.resources.hibiki_study_mode
import com.metrolist.shared.generated.resources.hibiki_study_show
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.images.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/**
 * Hibiki study mode: large clock + artwork, no timer.
 * Portrait keeps the clock above the artwork; landscape puts artwork left and clock right.
 * The dim state hides the contents behind a near-black layer until tapped.
 */
@Composable
fun StudyModeOverlay(
    currentSong: SongItem?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dimmed by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Clock.System.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Clock.System.now()
            val millis = now.toEpochMilliseconds()
            delay(60_000L - (millis % 60_000L))
        }
    }
    val local = now.toLocalDateTime(TimeZone.currentSystemDefault())
    val clockText =
        "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
    val dateText = local.date.toString().replace("-", "/")

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().background(Color.Black),
    ) {
        val landscape = maxWidth > maxHeight
        val contentAlpha = if (dimmed) 0.04f else 1f
        if (landscape) {
            Row(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .alpha(contentAlpha)
                        .padding(32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                StudyArtwork(currentSong, Modifier.weight(1f))
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    StudyClock(clockText, dateText)
                    Spacer(Modifier.height(16.dp))
                    StudySongTitle(currentSong)
                }
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .alpha(contentAlpha)
                        .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                StudyClock(clockText, dateText)
                Spacer(Modifier.height(28.dp))
                StudyArtwork(currentSong, Modifier.fillMaxWidth(0.78f))
                Spacer(Modifier.height(18.dp))
                StudySongTitle(currentSong)
            }
        }

        if (dimmed) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clickable { dimmed = false },
            )
        } else {
            Row(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = { dimmed = true }) {
                    Text(stringResource(Res.string.hibiki_study_dim))
                }
                TextButton(onClick = onClose) {
                    Text(
                        text = stringResource(Res.string.hibiki_study_show),
                        color = Color.White,
                    )
                }
            }
            Text(
                text = stringResource(Res.string.hibiki_study_mode),
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelLarge,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 24.dp),
            )
        }
    }
}

@Composable
private fun StudyClock(
    clockText: String,
    dateText: String,
) {
    Text(
        text = clockText,
        color = Color.White,
        fontSize = 96.sp,
        fontWeight = FontWeight.Light,
        textAlign = TextAlign.Center,
    )
    Text(
        text = dateText,
        color = Color.White.copy(alpha = 0.7f),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun StudyArtwork(
    currentSong: SongItem?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.aspectRatio(1f).clip(shape).background(Color.DarkGray),
        contentAlignment = Alignment.Center,
    ) {
        val thumbnail = currentSong?.thumbnail
        if (!thumbnail.isNullOrBlank()) {
            AsyncImage(
                url = thumbnail,
                modifier = Modifier.fillMaxSize(),
                shape = shape,
            )
        }
    }
}

@Composable
private fun StudySongTitle(currentSong: SongItem?) {
    if (currentSong == null) return
    Text(
        text = currentSong.title,
        color = Color.White,
        style = MaterialTheme.typography.titleLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
    val artists = currentSong.artists.joinToString(", ") { it.name }
    if (artists.isNotBlank()) {
        Text(
            text = artists,
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
