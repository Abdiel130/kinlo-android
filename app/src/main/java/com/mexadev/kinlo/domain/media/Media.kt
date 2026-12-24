// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.media

import kotlin.math.abs

// Portada de una canción, ya lista para viajar. `id` la identifica sin mandar los bytes.
class Cover(val id: String, val jpeg: ByteArray)

// La canción cargada en el celular.
data class Track(
    val title: String,
    val artists: List<String>,
    val album: String,
    // 0 si no se conoce (una transmisión en vivo).
    val durationMs: Long,
    val coverId: String?,
)

enum class RepeatMode { OFF, ONE, ALL }

enum class AudioOutputKind { SPEAKER, WIRED, BLUETOOTH, CAST, OTHER }

data class AudioOutput(val kind: AudioOutputKind, val name: String? = null)

// Acción extra publicada por la app en su sesión de medios (guardar, pulgar abajo, +30 s…).
data class CustomMediaAction(val id: String, val name: String, val iconId: String? = null)

// Un elemento próximo de la cola de reproducción.
data class QueueEntry(val id: Long, val title: String, val artist: String)

// Una app con sesión de medios activa en el celular.
data class MediaSessionInfo(
    val app: String,
    val title: String,
    val artist: String,
    val playing: Boolean,
    val active: Boolean,
)

enum class OpenDelivery { OPENED, NOTIFIED }

sealed interface OpenOutcome {
    data class Done(val delivery: OpenDelivery) : OpenOutcome

    data class Failed(val error: MediaError) : OpenOutcome
}

// Lo que suena en el celular en un instante. `measuredAt` es del reloj monótono del celular:
// con él se sabe dónde va la canción sin volver a preguntarle a la app.
data class NowPlaying(
    val app: String,
    val track: Track,
    val positionMs: Long,
    val measuredAt: Long,
    val playing: Boolean,
    val speed: Float,
    val volume: Int,
    val canSeek: Boolean,
    val canNext: Boolean,
    val canPrevious: Boolean,
    val canLike: Boolean,
    // null si la app no lo dice.
    val liked: Boolean?,
    val canSpeed: Boolean = false,
    val shuffle: Boolean? = null,
    val repeat: RepeatMode? = null,
    val actions: List<CustomMediaAction> = emptyList(),
    val output: AudioOutput? = null,
    val hasQueue: Boolean = false,
    val sessions: Int = 1,
) {
    // Dónde va la canción en `at`, contando lo que avanzó desde que se midió.
    fun positionAt(at: Long): Long {
        val run = if (playing) ((at - measuredAt).coerceAtLeast(0) * speed).toLong() else 0L
        val position = positionMs + run
        val duration = track.durationMs
        return if (duration > 0) position.coerceIn(0, duration) else position
    }
}

enum class MediaCommand { PLAY, PAUSE, NEXT, PREVIOUS }

enum class MediaError { NOT_FOUND, UNAVAILABLE, NO_ACCESS }

// Cómo terminó una orden. Hecha solo quiere decir que la app la recibió: el efecto llega
// después como un cambio de estado.
sealed interface MediaOutcome {
    data object Done : MediaOutcome

    data class Failed(val error: MediaError) : MediaOutcome
}

// Decide si un estado nuevo vale un mensaje. Android avisa de más (la misma canción otra vez, un
// volumen que no cambió, la posición reportada de nuevo): eso no se manda, para no despertar la
// radio del Wi-Fi sin motivo.
object MediaDiff {
    // Diferencia de posición que ya no es ruido de medición sino un salto de verdad.
    const val JUMP_MS = 1_500L

    fun worthSending(last: NowPlaying?, next: NowPlaying?): Boolean {
        if (last == null || next == null) return last != next
        val same = last.copy(positionMs = 0, measuredAt = 0) ==
            next.copy(positionMs = 0, measuredAt = 0)
        if (!same) return true
        val expected = last.positionAt(next.measuredAt)
        return abs(expected - next.positionMs) > JUMP_MS
    }
}
