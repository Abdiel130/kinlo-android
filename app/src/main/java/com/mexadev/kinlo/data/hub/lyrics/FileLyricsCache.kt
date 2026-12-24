// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.lyrics

import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.media.LyricsCache
import com.mexadev.kinlo.domain.media.LyricsKind
import com.mexadev.kinlo.domain.media.LyricsResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import java.security.MessageDigest

// Caché LRU pequeña en disco (solo texto, unas 200 canciones) para no repetir peticiones a LRCLIB.
class FileLyricsCache(
    private val dir: File,
    private val clock: Clock,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) : LyricsCache {
    private val lock = Any()

    override fun get(key: String): LyricsResult? = synchronized(lock) {
        val file = fileFor(key)
        if (!file.isFile) return null
        val entry = try {
            ProtocolJson.decodeFromString<CachedLyrics>(file.readText())
        } catch (_: IOException) {
            return null
        } catch (_: SerializationException) {
            file.delete()
            return null
        }
        // Marca uso reciente para la poda LRU.
        file.setLastModified(clock.nowMillis())
        val kind = LyricsKind.entries.firstOrNull { it.name == entry.kind } ?: return null
        LyricsResult(kind, entry.text, entry.source)
    }

    override fun put(key: String, result: LyricsResult) {
        synchronized(lock) {
            if (!dir.exists() && !dir.mkdirs()) return
            val file = fileFor(key)
            val tmp = File(dir, "${file.name}.tmp")
            val payload = ProtocolJson.encodeToString(
                CachedLyrics.serializer(),
                CachedLyrics(result.kind.name, result.text, result.source),
            )
            try {
                tmp.writeText(payload)
                if (!tmp.renameTo(file)) {
                    file.writeText(payload)
                    tmp.delete()
                }
            } catch (_: IOException) {
                tmp.delete()
                return
            }
            prune()
        }
    }

    private fun prune() {
        val files = dir.listFiles { entry -> entry.isFile && entry.name.endsWith(EXT) } ?: return
        if (files.size <= maxEntries) return
        files.sortBy { it.lastModified() }
        val excess = files.size - maxEntries
        for (i in 0 until excess) {
            files[i].delete()
        }
    }

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val name = digest.take(HASH_BYTES).joinToString("") { "%02x".format(it) }
        return File(dir, "$name$EXT")
    }

    @Serializable
    private data class CachedLyrics(
        val kind: String,
        val text: String? = null,
        val source: String? = null,
    )

    private companion object {
        const val DEFAULT_MAX_ENTRIES = 200
        const val HASH_BYTES = 16
        const val EXT = ".json"
    }
}
