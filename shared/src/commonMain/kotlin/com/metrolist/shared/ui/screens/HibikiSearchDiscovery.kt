/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.charts
import com.metrolist.shared.generated.resources.hibiki_ranking_global
import com.metrolist.shared.generated.resources.hibiki_ranking_japan
import com.metrolist.shared.generated.resources.hibiki_ranking_rising
import com.metrolist.shared.generated.resources.mood_and_genres
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.GenreCard
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.viewmodels.HomeViewModel
import org.jetbrains.compose.resources.stringResource

/**
 * Hibiki search discovery: genre tiles plus chart rankings above the search history.
 * Genre and chart data come from the existing home feed (YouTube Music moods/charts).
 * The three ranking tabs currently share the chart feed for the configured content
 * region; splitting Japan/Global/Rising needs separate chart requests (unverified).
 */
@Composable
fun HibikiSearchDiscovery(
    genres: List<HomeViewModel.Genre>,
    trending: List<SongItem>,
    onGenreClick: (BrowseItem) -> Unit,
    onSongClick: (SongItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (genres.isEmpty() && trending.isEmpty()) return
    var rankingTab by remember { mutableIntStateOf(0) }
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (genres.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.mood_and_genres),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(genres.distinctBy { it.id to it.params }.take(16)) { genre ->
                    GenreCard(
                        title = genre.name,
                        onClick = {
                            onGenreClick(
                                BrowseItem(
                                    id = genre.id,
                                    title = genre.name,
                                    thumbnail = genre.thumbnail,
                                    params = genre.params,
                                ),
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
        }
        if (trending.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.charts),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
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
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                trending.take(5).forEachIndexed { index, song ->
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
                            modifier = Modifier.size(44.dp),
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
