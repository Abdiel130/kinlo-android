// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.media

enum class LyricsKind { SYNCED, PLAIN, INSTRUMENTAL, NONE }

// Letra de una canción en crudo (LRC o texto simple): la PC la interpreta.
data class LyricsResult(
    val kind: LyricsKind,
    val text: String? = null,
    val source: String? = null,
) {
    companion object {
        val None = LyricsResult(LyricsKind.NONE)
    }
}

// Lo que identifica una canción al pedir su letra.
data class LyricsQuery(
    val title: String,
    val artist: String,
    val album: String,
    // 0 si la app no reportó duración.
    val durationSec: Int,
) {
    fun cacheKey(): String = listOf(
        normalize(title),
        normalize(artist),
        normalize(album),
        durationSec.coerceAtLeast(0).toString(),
    ).joinToString("|")

    private fun normalize(value: String): String =
        value.trim().lowercase().replace(SPACES, " ")

    private companion object {
        val SPACES = Regex("\\s+")
    }
}

// Respuesta de un proveedor al consultar una canción.
sealed interface LyricsLookup {
    data class Found(val result: LyricsResult) : LyricsLookup

    // El proveedor respondió que no la tiene: se puede cachear si nadie más la encuentra.
    data object NotFound : LyricsLookup

    // Sin red o error temporal: no se guarda en caché para reintentar más tarde.
    data object Unavailable : LyricsLookup
}

interface LyricsProvider {
    val source: String

    suspend fun find(query: LyricsQuery): LyricsLookup
}

interface LyricsCache {
    fun get(key: String): LyricsResult?

    fun put(key: String, result: LyricsResult)
}

// Recorre los proveedores en orden bajo demanda, prefiere la sincronizada y guarda el resultado
// en caché para no repetir peticiones por la misma canción.
class LyricsResolver(
    private val providers: List<LyricsProvider>,
    private val cache: LyricsCache,
) {
    suspend fun resolve(query: LyricsQuery): LyricsResult {
        if (query.title.isBlank()) return LyricsResult.None
        val key = query.cacheKey()
        cache.get(key)?.let { return it }

        var fallback: LyricsResult? = null
        var hadError = false
        for (provider in providers) {
            when (val lookup = provider.find(query)) {
                is LyricsLookup.Found -> {
                    val result = lookup.result
                    if (result.kind == LyricsKind.SYNCED || result.kind == LyricsKind.INSTRUMENTAL) {
                        cache.put(key, result)
                        return result
                    }
                    if (fallback == null) fallback = result
                }
                LyricsLookup.NotFound -> Unit
                LyricsLookup.Unavailable -> hadError = true
            }
        }
        val chosen = fallback ?: LyricsResult.None
        if (fallback != null || !hadError) cache.put(key, chosen)
        return chosen
    }
}
