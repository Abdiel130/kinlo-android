// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.protocol.Errors
import com.mexadev.kinlo.data.link.protocol.MediaCoverBody
import com.mexadev.kinlo.data.link.protocol.MediaStateBody
import com.mexadev.kinlo.data.link.protocol.MediaTrackBody
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.SeekBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.VolumeBody
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaDiff
import com.mexadev.kinlo.domain.media.MediaError
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.NowPlaying
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.Base64

// Comparte con sus PCs lo que suena en el celular (tema `media` del protocolo) y les deja
// controlarlo. Solo manda algo cuando la música cambia de verdad: la PC avanza el tiempo sola.
class MediaRelay(
    private val source: MediaSource,
    private val apps: AppCatalog,
) : Relay {
    override val topic: String = Protocol.TOPIC_MEDIA

    // Lo último que recibieron las PCs, para no repetirlo.
    @Volatile
    private var sent: NowPlaying? = null

    @OptIn(FlowPreview::class)
    override fun start(scope: CoroutineScope, out: Broadcaster) {
        scope.launch {
            source.changes.debounce(Protocol.COALESCE_MILLIS).collect {
                val now = source.current()
                if (!MediaDiff.worthSending(sent, now)) return@collect
                sent = now
                out.send { memo -> messages(now, memo) }
            }
        }
    }

    override fun setActive(active: Boolean) {
        if (!active) sent = null
        source.setActive(active)
    }

    override fun opening(memo: MutableSet<String>): List<Outgoing> {
        source.setActive(true)
        val now = source.current()
        sent = now
        return messages(now, memo)
    }

    override fun handles(type: String) = type in ORDERS

    override suspend fun handle(type: String, body: JsonObject): JsonObject = try {
        resultOf(order(type, body))
    } catch (_: SerializationException) {
        failure(Errors.BAD_REQUEST)
    } catch (_: IllegalArgumentException) {
        failure(Errors.BAD_REQUEST)
    }

    private fun order(type: String, body: JsonObject): MediaOutcome = when (type) {
        Types.MEDIA_PLAY -> source.command(MediaCommand.PLAY)
        Types.MEDIA_PAUSE -> source.command(MediaCommand.PAUSE)
        Types.MEDIA_NEXT -> source.command(MediaCommand.NEXT)
        Types.MEDIA_PREVIOUS -> source.command(MediaCommand.PREVIOUS)
        Types.MEDIA_SEEK -> {
            val seek = ProtocolJson.decodeFromJsonElement<SeekBody>(body)
            source.seek(seek.positionMs.coerceAtLeast(0))
        }
        Types.MEDIA_VOLUME -> {
            val volume = ProtocolJson.decodeFromJsonElement<VolumeBody>(body)
            source.volume(volume.percent.coerceIn(0, PERCENT))
        }
        Types.MEDIA_LIKE -> source.like(true)
        else -> source.like(false)
    }

    // El estado y, si esa PC aún no la tiene, la portada antes que él.
    private fun messages(now: NowPlaying?, memo: MutableSet<String>): List<Outgoing> {
        val state = Outgoing(Types.MEDIA_STATE, bodyOf(stateBody(now)))
        val id = now?.track?.coverId ?: return listOf(state)
        val key = COVER_MEMO + id
        if (key in memo) return listOf(state)
        val cover = source.cover(id) ?: return listOf(state)
        memo.removeAll { it.startsWith(COVER_MEMO) }
        memo += key
        val image = Base64.getEncoder().encodeToString(cover.jpeg)
        return listOf(Outgoing(Types.MEDIA_COVER, bodyOf(MediaCoverBody(id, image))), state)
    }

    private fun stateBody(now: NowPlaying?): MediaStateBody {
        now ?: return MediaStateBody(active = false)
        val track = now.track
        return MediaStateBody(
            active = true,
            app = now.app,
            appName = apps.app(now.app)?.name,
            track = MediaTrackBody(
                title = track.title.take(MAX_TEXT),
                artists = track.artists.map { it.take(MAX_TEXT) },
                album = track.album.take(MAX_TEXT),
                durationMs = track.durationMs,
                cover = track.coverId,
            ),
            positionMs = now.positionMs,
            isPlaying = now.playing,
            volume = now.volume,
            canSeek = now.canSeek,
            canNext = now.canNext,
            canPrevious = now.canPrevious,
            canLike = now.canLike,
            isLiked = now.liked,
        )
    }

    private fun resultOf(outcome: MediaOutcome): JsonObject = when (outcome) {
        MediaOutcome.Done -> bodyOf(ResultBody(true))
        is MediaOutcome.Failed -> failure(
            when (outcome.error) {
                MediaError.NOT_FOUND -> Errors.NOT_FOUND
                MediaError.UNAVAILABLE -> Errors.UNAVAILABLE
                MediaError.NO_ACCESS -> Errors.NO_ACCESS
            },
        )
    }

    private companion object {
        const val MAX_TEXT = 300
        const val PERCENT = 100
        const val COVER_MEMO = "cover:"
        val ORDERS = setOf(
            Types.MEDIA_PLAY,
            Types.MEDIA_PAUSE,
            Types.MEDIA_NEXT,
            Types.MEDIA_PREVIOUS,
            Types.MEDIA_SEEK,
            Types.MEDIA_VOLUME,
            Types.MEDIA_LIKE,
            Types.MEDIA_UNLIKE,
        )
    }
}
