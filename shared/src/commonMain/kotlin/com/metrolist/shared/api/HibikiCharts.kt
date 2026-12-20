/*
 * Metrolist Project (C) 2026
 *
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.api

import com.metrolist.shared.api.YouTubeResponseParser.asObject
import com.metrolist.shared.api.YouTubeResponseParser.findAllObjects
import com.metrolist.shared.api.YouTubeResponseParser.primitiveText
import com.metrolist.shared.api.YouTubeResponseParser.runText
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.network.readTextLimited
import com.metrolist.shared.state.GlobalYouTube
import io.ktor.client.plugins.timeout
import io.ktor.client.request.parameter
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Real per-country chart songs for the Hibiki search ranking tabs. */
data class HibikiRankings(
    val japan: List<SongItem> = emptyList(),
    val global: List<SongItem> = emptyList(),
    val rising: List<SongItem> = emptyList(),
) {
    fun forTab(tab: Int): List<SongItem> =
        when (tab) {
            1 -> global
            2 -> rising
            else -> japan
        }
}

internal data class ChartPlaylist(
    val title: String,
    val browseId: String,
)

/**
 * The InnerTubeX browse call exposed to this module cannot pass
 * `formData.selectedValues`, which is how the charts page selects a country
 * (`JP` for Japan, `ZZ` for global). Following the existing own-request
 * precedent in [fetchYouTubeAiLabel], this posts the browse request directly
 * and then resolves the chart playlists through the normal repository, so
 * song parsing, filtering and playback stay on the shared paths.
 *
 * Japan uses the daily top music videos playlist, global its global
 * counterpart, and rising the trending songs playlist from the Japan page.
 * Any failure leaves that tab empty so the caller can fall back to the home
 * chart feed instead of showing fabricated data.
 */
suspend fun YouTubeRepository.getHibikiRankings(): HibikiRankings =
    coroutineScope {
        val japanPlaylists = async { chartPlaylists("JP") }
        val globalPlaylists = async { chartPlaylists("ZZ") }
        val jp = japanPlaylists.await()
        val zz = globalPlaylists.await()
        val japanId = jp.pickDaily(fallbackIndex = 2)
        val risingId = jp.pickRising()
        val globalId = zz.pickDaily(fallbackIndex = 0)
        val japan = async { chartSongs(japanId) }
        val global = async { chartSongs(globalId) }
        val rising = async { chartSongs(risingId) }
        HibikiRankings(
            japan = japan.await(),
            global = global.await(),
            rising = rising.await(),
        )
    }

private fun List<ChartPlaylist>.pickDaily(fallbackIndex: Int): String? =
    firstOrNull { playlist ->
        val title = playlist.title
        ("デイリー" in title || "Daily" in title) && "人気上昇" !in title && "Trending" !in title
    }?.browseId ?: getOrNull(fallbackIndex)?.browseId ?: firstOrNull()?.browseId

private fun List<ChartPlaylist>.pickRising(): String? =
    firstOrNull { playlist ->
        "人気上昇" in playlist.title || "Trending" in playlist.title || "Rising" in playlist.title
    }?.browseId

private suspend fun YouTubeRepository.chartSongs(browseId: String?): List<SongItem> {
    if (browseId.isNullOrBlank()) return emptyList()
    return try {
        getPlaylistPageData(browseId.removePrefix("VL")).songs.take(10)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
}

private suspend fun chartPlaylists(country: String): List<ChartPlaylist> =
    try {
        val locale = GlobalYouTube.innerTube.locale
        val response =
            GlobalYouTube.client
                .preparePost("https://music.youtube.com/youtubei/v1/browse") {
                    parameter("prettyPrint", false)
                    timeout { requestTimeoutMillis = 15_000 }
                    contentType(ContentType.Application.Json)
                    setBody(
                        buildJsonObject {
                            put("browseId", "FEmusic_charts")
                            putJsonObject("formData") {
                                putJsonArray("selectedValues") { add(country) }
                            }
                            putJsonObject("context") {
                                putJsonObject("client") {
                                    put("clientName", "WEB_REMIX")
                                    put("clientVersion", "1.20231204.01.00")
                                    if (locale.hl.isNotBlank()) put("hl", locale.hl)
                                    val gl = if (country == "ZZ") locale.gl else country
                                    if (gl.isNotBlank()) put("gl", gl)
                                }
                            }
                        },
                    )
                }.readTextLimited(2 * 1024 * 1024)
        if (!response.status.isSuccess()) {
            emptyList()
        } else {
            response.body?.let { decodeYouTubeJson(it).chartPlaylists() }.orEmpty()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

internal fun JsonObject.chartPlaylists(): List<ChartPlaylist> =
    findAllObjects("musicTwoRowItemRenderer")
        .mapNotNull { item ->
            val browseId =
                item["navigationEndpoint"]
                    .asObject()
                    ?.get("browseEndpoint")
                    .asObject()
                    ?.get("browseId")
                    .primitiveText()
                    ?.takeIf { it.startsWith("VL") }
                    ?: return@mapNotNull null
            ChartPlaylist(
                title = item["title"].asObject().runText().orEmpty(),
                browseId = browseId,
            )
        }.distinctBy { it.browseId }
