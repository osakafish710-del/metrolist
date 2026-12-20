/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.charts
import com.metrolist.shared.generated.resources.genres
import com.metrolist.shared.generated.resources.hibiki_genre_anime
import com.metrolist.shared.generated.resources.hibiki_genre_classical
import com.metrolist.shared.generated.resources.hibiki_genre_edm
import com.metrolist.shared.generated.resources.hibiki_genre_hiphop
import com.metrolist.shared.generated.resources.hibiki_genre_jazz
import com.metrolist.shared.generated.resources.hibiki_genre_jpop
import com.metrolist.shared.generated.resources.hibiki_genre_rock
import com.metrolist.shared.generated.resources.hibiki_genre_western
import com.metrolist.shared.generated.resources.hibiki_ranking_empty
import com.metrolist.shared.generated.resources.hibiki_ranking_global
import com.metrolist.shared.generated.resources.hibiki_ranking_japan
import com.metrolist.shared.generated.resources.hibiki_ranking_rising
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.images.AsyncImage
import org.jetbrains.compose.resources.stringResource

private data class HibikiGenreTile(
    val label: String,
    val colors: List<Color>,
)

/**
 * Hibiki search discovery: fixed genre tiles plus chart rankings.
 * The genre tiles and ranking header always render, even before the home
 * feed loads; tapping a tile runs a search for that genre.
 *
 * The three ranking tabs currently share the single chart feed from the
 * home request, which is bound to the configured content region. They
 * cannot be split with the APIs available here: the home chart shelves all
 * carry the same `FEmusic_charts` browse id and differ by content type
 * (songs/albums), not by country, and [com.metrolist.shared.model.HomeSection]
 * has no country field. Real per-country charts need a `FEmusic_charts`
 * browse with `formData.selectedValues` set to the country code (`JP` for
 * Japan and its trending section, `ZZ` for global), but the InnerTube
 * browse call exposed to this module only takes browseId/params/
 * continuation, so that needs an InnerTubeX and repository change first.
 * Until then the tabs intentionally show the same real feed rather than
 * fabricated per-tab data.
 */
@Composable
fun HibikiSearchDiscovery(
    trending: List<SongItem>,
    onGenreQueryClick: (String) -> Unit,
    onSongClick: (SongItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var rankingTab by remember { mutableIntStateOf(0) }
    val tiles =
        listOf(
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_jpop), listOf(Color(0xFFE5487A), Color(0xFF9B3FA0))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_rock), listOf(Color(0xFF4A4A5A), Color(0xFF23232E))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_anime), listOf(Color(0xFFF2994A), Color(0xFFE5484D))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_hiphop), listOf(Color(0xFF1F9E8E), Color(0xFF146B7A))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_jazz), listOf(Color(0xFFC99A3C), Color(0xFF8A5A2B))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_classical), listOf(Color(0xFF9B7ED9), Color(0xFF6A4FB0))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_edm), listOf(Color(0xFF3FA7D6), Color(0xFF2B5FCE))),
            HibikiGenreTile(stringResource(Res.string.hibiki_genre_western), listOf(Color(0xFF57B36B), Color(0xFF2E7D5B))),
        )
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.genres),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        tiles.chunked(2).forEach { rowTiles ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowTiles.forEach { tile ->
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(tile.colors))
                                .clickable { onGenreQueryClick(tile.label) }
                                .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = tile.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Text(
            text = stringResource(Res.string.charts),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val labels =
                listOf(
                    stringResource(Res.string.hibiki_ranking_japan),
                    stringResource(Res.string.hibiki_ranking_global),
                    stringResource(Res.string.hibiki_ranking_rising),
                )
            labels.forEachIndexed { index, label ->
                FilterChip(
                    selected = rankingTab == index,
                    onClick = { rankingTab = index },
                    label = { Text(label) },
                )
            }
        }
        if (trending.isEmpty()) {
            Text(
                text = stringResource(Res.string.hibiki_ranking_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                trending.take(10).forEachIndexed { index, song ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSongClick(song) }
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        AsyncImage(
                            url = song.thumbnail,
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(8.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artists.joinToString(", ") { it.name },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
