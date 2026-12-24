// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsResolverTest {
    private val query = LyricsQuery("Luz de neón", "Satélite Norte", "Norte", 221)

    @Test
    fun prefersSyncedLyricsAndCachesTheResult() = runBlocking {
        val cache = MemoryCache()
        val first = FakeProvider("A", LyricsLookup.Found(LyricsResult(LyricsKind.PLAIN, "hola", "A")))
        val second = FakeProvider(
            "B",
            LyricsLookup.Found(LyricsResult(LyricsKind.SYNCED, "[00:01.00] hola", "B")),
        )
        val resolver = LyricsResolver(listOf(first, second), cache)

        val result = resolver.resolve(query)
        assertEquals(LyricsKind.SYNCED, result.kind)
        assertEquals("B", result.source)
        assertEquals(1, first.calls)
        assertEquals(1, second.calls)

        // La segunda consulta sale de caché sin volver a llamar a los proveedores.
        val again = resolver.resolve(query)
        assertEquals(result, again)
        assertEquals(1, first.calls)
        assertEquals(1, second.calls)
    }

    @Test
    fun fallsBackToPlainWhenNoSyncedExists() = runBlocking {
        val cache = MemoryCache()
        val first = FakeProvider("A", LyricsLookup.Found(LyricsResult(LyricsKind.PLAIN, "hola", "A")))
        val second = FakeProvider("B", LyricsLookup.NotFound)
        val resolver = LyricsResolver(listOf(first, second), cache)

        val result = resolver.resolve(query)
        assertEquals(LyricsKind.PLAIN, result.kind)
        assertEquals("hola", result.text)
    }

    @Test
    fun networkFailureIsNotCachedButNotFoundIs() = runBlocking {
        val cache = MemoryCache()
        val offline = FakeProvider("LRCLIB", LyricsLookup.Unavailable)
        val resolver = LyricsResolver(listOf(offline), cache)

        assertEquals(LyricsResult.None, resolver.resolve(query))
        assertNull(cache.get(query.cacheKey()))

        val missing = FakeProvider("LRCLIB", LyricsLookup.NotFound)
        val missingResolver = LyricsResolver(listOf(missing), cache)
        assertEquals(LyricsResult.None, missingResolver.resolve(query))
        assertNotNull(cache.get(query.cacheKey()))
    }

    @Test
    fun cacheKeyNormalizesWhitespaceAndCase() {
        val a = LyricsQuery("  Luz   de Neón ", "Satélite Norte", "Norte", 221)
        val b = LyricsQuery("luz de neón", "satélite   norte", "norte", 221)
        assertEquals(a.cacheKey(), b.cacheKey())
    }

    private class FakeProvider(
        override val source: String,
        private val response: LyricsLookup,
    ) : LyricsProvider {
        var calls = 0

        override suspend fun find(query: LyricsQuery): LyricsLookup {
            calls += 1
            return response
        }
    }

    private class MemoryCache : LyricsCache {
        private val map = mutableMapOf<String, LyricsResult>()

        override fun get(key: String): LyricsResult? = map[key]

        override fun put(key: String, result: LyricsResult) {
            map[key] = result
        }
    }
}
