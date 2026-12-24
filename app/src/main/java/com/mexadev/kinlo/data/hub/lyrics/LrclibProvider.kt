// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.lyrics

import android.util.Log
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.domain.media.LyricsKind
import com.mexadev.kinlo.domain.media.LyricsLookup
import com.mexadev.kinlo.domain.media.LyricsProvider
import com.mexadev.kinlo.domain.media.LyricsQuery
import com.mexadev.kinlo.domain.media.LyricsResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

private const val TAG = "Kinlo"

// Busca la letra en LRCLIB (lrclib.net): primero coincidencia exacta (/api/get) y si no existe,
// búsqueda libre (/api/search). Solo corre cuando la PC pide la letra con el panel visible.
class LrclibProvider(private val appVersion: String) : LyricsProvider {
    override val source: String = SOURCE_NAME

    override suspend fun find(query: LyricsQuery): LyricsLookup = withContext(Dispatchers.IO) {
        val exact = fetchExact(query)
        when (exact) {
            is LyricsLookup.Found -> exact
            LyricsLookup.Unavailable -> exact
            LyricsLookup.NotFound -> fetchSearch(query)
        }
    }

    private fun fetchExact(query: LyricsQuery): LyricsLookup {
        val params = buildList {
            add("track_name" to query.title)
            if (query.artist.isNotBlank()) add("artist_name" to query.artist)
            if (query.album.isNotBlank()) add("album_name" to query.album)
            if (query.durationSec > 0) add("duration" to query.durationSec.toString())
        }
        return when (val response = get(ENDPOINT_GET, params)) {
            is HttpResult.Ok -> parseSingle(response.body)
            HttpResult.NotFound -> LyricsLookup.NotFound
            HttpResult.Error -> LyricsLookup.Unavailable
        }
    }

    private fun fetchSearch(query: LyricsQuery): LyricsLookup {
        val params = buildList {
            add("track_name" to query.title)
            if (query.artist.isNotBlank()) add("artist_name" to query.artist)
        }
        return when (val response = get(ENDPOINT_SEARCH, params)) {
            is HttpResult.Ok -> parseSearch(response.body, query.durationSec)
            HttpResult.NotFound -> LyricsLookup.NotFound
            HttpResult.Error -> LyricsLookup.Unavailable
        }
    }

    private fun parseSingle(json: String): LyricsLookup {
        val entry = try {
            ProtocolJson.decodeFromString<LrclibEntry>(json)
        } catch (error: SerializationException) {
            Log.i(TAG, "respuesta de LRCLIB inválida: ${error.message}")
            return LyricsLookup.NotFound
        }
        return entry.toResult()?.let(LyricsLookup::Found) ?: LyricsLookup.NotFound
    }

    private fun parseSearch(json: String, durationSec: Int): LyricsLookup {
        val entries = try {
            ProtocolJson.decodeFromString<List<LrclibEntry>>(json)
        } catch (error: SerializationException) {
            Log.i(TAG, "búsqueda de LRCLIB inválida: ${error.message}")
            return LyricsLookup.NotFound
        }
        val matching = if (durationSec > 0) {
            entries.filter { it.duration == null || abs(it.duration - durationSec) <= DURATION_GAP }
                .ifEmpty { entries }
        } else {
            entries
        }
        val best = matching.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
            ?: matching.firstOrNull { it.instrumental }
            ?: matching.firstOrNull { !it.plainLyrics.isNullOrBlank() }
        return best?.toResult()?.let(LyricsLookup::Found) ?: LyricsLookup.NotFound
    }

    private fun LrclibEntry.toResult(): LyricsResult? = when {
        instrumental -> LyricsResult(LyricsKind.INSTRUMENTAL, source = SOURCE_NAME)
        !syncedLyrics.isNullOrBlank() -> LyricsResult(LyricsKind.SYNCED, syncedLyrics, SOURCE_NAME)
        !plainLyrics.isNullOrBlank() -> LyricsResult(LyricsKind.PLAIN, plainLyrics, SOURCE_NAME)
        else -> null
    }

    private fun get(path: String, params: List<Pair<String, String>>): HttpResult {
        val query = params.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, Charsets.UTF_8.name())}"
        }
        val connection = try {
            URL("$BASE_URL$path?$query").openConnection() as HttpURLConnection
        } catch (error: IOException) {
            Log.i(TAG, "no se pudo abrir LRCLIB: ${error.message}")
            return HttpResult.Error
        }
        return try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty(
                "User-Agent",
                "Kinlo/$appVersion (https://github.com/Abdiel130/kinlo-android)",
            )
            connection.setRequestProperty("Accept", "application/json")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    HttpResult.Ok(connection.inputStream.bufferedReader().use { it.readText() })
                HttpURLConnection.HTTP_NOT_FOUND -> HttpResult.NotFound
                else -> HttpResult.Error
            }
        } catch (error: IOException) {
            Log.i(TAG, "sin respuesta de LRCLIB: ${error.message}")
            HttpResult.Error
        } finally {
            connection.disconnect()
        }
    }

    private sealed interface HttpResult {
        data class Ok(val body: String) : HttpResult

        data object NotFound : HttpResult

        data object Error : HttpResult
    }

    @Serializable
    private data class LrclibEntry(
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
        val instrumental: Boolean = false,
        val duration: Double? = null,
    )

    private companion object {
        const val SOURCE_NAME = "LRCLIB"
        const val BASE_URL = "https://lrclib.net"
        const val ENDPOINT_GET = "/api/get"
        const val ENDPOINT_SEARCH = "/api/search"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 6_000
        const val DURATION_GAP = 6.0
    }
}
