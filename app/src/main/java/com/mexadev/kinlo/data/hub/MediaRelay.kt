// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.protocol.DeliveryBody
import com.mexadev.kinlo.data.link.protocol.Errors
import com.mexadev.kinlo.data.link.protocol.MediaActionBody
import com.mexadev.kinlo.data.link.protocol.MediaActionIconBody
import com.mexadev.kinlo.data.link.protocol.MediaActionInvokeBody
import com.mexadev.kinlo.data.link.protocol.MediaCoverBody
import com.mexadev.kinlo.data.link.protocol.MediaCoverRequestBody
import com.mexadev.kinlo.data.link.protocol.MediaCoverResultBody
import com.mexadev.kinlo.data.link.protocol.MediaLyricsResultBody
import com.mexadev.kinlo.data.link.protocol.MediaOutputBody
import com.mexadev.kinlo.data.link.protocol.MediaQueueItemBody
import com.mexadev.kinlo.data.link.protocol.MediaQueueResultBody
import com.mexadev.kinlo.data.link.protocol.MediaRepeatBody
import com.mexadev.kinlo.data.link.protocol.MediaSessionBody
import com.mexadev.kinlo.data.link.protocol.MediaSessionsResultBody
import com.mexadev.kinlo.data.link.protocol.MediaShuffleBody
import com.mexadev.kinlo.data.link.protocol.MediaSkipToBody
import com.mexadev.kinlo.data.link.protocol.MediaSpeedBody
import com.mexadev.kinlo.data.link.protocol.MediaStateBody
import com.mexadev.kinlo.data.link.protocol.MediaTrackBody
import com.mexadev.kinlo.data.link.protocol.MediaUseBody
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.SeekBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.VolumeBody
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.media.AudioOutputKind
import com.mexadev.kinlo.domain.media.LyricsKind
import com.mexadev.kinlo.domain.media.LyricsQuery
import com.mexadev.kinlo.domain.media.LyricsResolver
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaDiff
import com.mexadev.kinlo.domain.media.MediaError
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.NowPlaying
import com.mexadev.kinlo.domain.media.OpenDelivery
import com.mexadev.kinlo.domain.media.OpenOutcome
import com.mexadev.kinlo.domain.media.RepeatMode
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
// Lo pesado (portada grande, cola, letra) solo sale cuando la PC lo pide explícitamente.
class MediaRelay(
    private val source: MediaSource,
    private val apps: AppCatalog,
    private val lyrics: LyricsResolver? = null,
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
        when (type) {
            Types.MEDIA_COVER -> handleCover(body)
            Types.MEDIA_QUEUE -> handleQueue()
            Types.MEDIA_SESSIONS -> handleSessions()
            Types.MEDIA_OPEN -> handleOpen()
            Types.MEDIA_LYRICS -> handleLyrics()
            else -> resultOf(order(type, body))
        }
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
        Types.MEDIA_UNLIKE -> source.like(false)
        Types.MEDIA_ACTION -> {
            val action = ProtocolJson.decodeFromJsonElement<MediaActionInvokeBody>(body)
            if (action.id.isBlank()) throw IllegalArgumentException("id vacío")
            source.customAction(action.id)
        }
        Types.MEDIA_SHUFFLE -> {
            val shuffle = ProtocolJson.decodeFromJsonElement<MediaShuffleBody>(body)
            source.shuffle(shuffle.on)
        }
        Types.MEDIA_REPEAT -> {
            val repeat = ProtocolJson.decodeFromJsonElement<MediaRepeatBody>(body)
            val mode = when (repeat.mode) {
                "off" -> RepeatMode.OFF
                "one" -> RepeatMode.ONE
                "all" -> RepeatMode.ALL
                else -> throw IllegalArgumentException("modo inválido")
            }
            source.repeat(mode)
        }
        Types.MEDIA_SPEED -> {
            val speed = ProtocolJson.decodeFromJsonElement<MediaSpeedBody>(body)
            if (!speed.rate.isFinite() || speed.rate <= 0f) {
                throw IllegalArgumentException("velocidad inválida")
            }
            source.speed(speed.rate)
        }
        Types.MEDIA_SKIP_TO -> {
            val skip = ProtocolJson.decodeFromJsonElement<MediaSkipToBody>(body)
            source.skipTo(skip.queueId)
        }
        else -> {
            val use = ProtocolJson.decodeFromJsonElement<MediaUseBody>(body)
            source.useSession(use.app)
        }
    }

    private fun handleCover(body: JsonObject): JsonObject {
        val request = ProtocolJson.decodeFromJsonElement<MediaCoverRequestBody>(body)
        if (request.id.isBlank()) return failure(Errors.BAD_REQUEST)
        val cover = if (request.size == "large") {
            source.largeCover(request.id)
        } else {
            source.cover(request.id)
        } ?: return failure(Errors.NOT_FOUND)
        return bodyOf(MediaCoverResultBody(id = cover.id, image = base64(cover.jpeg)))
    }

    private fun handleQueue(): JsonObject {
        val items = source.queue().map {
            MediaQueueItemBody(it.id, it.title.take(MAX_TEXT), it.artist.take(MAX_TEXT))
        }
        return bodyOf(MediaQueueResultBody(items = items))
    }

    private fun handleSessions(): JsonObject {
        val items = source.sessions().map { info ->
            val appInfo = apps.app(info.app)
            MediaSessionBody(
                app = info.app,
                appName = appInfo?.name ?: info.app,
                title = info.title.take(MAX_TEXT),
                artist = info.artist.take(MAX_TEXT),
                isPlaying = info.playing,
                active = info.active,
                icon = appInfo?.icon?.let(::base64),
            )
        }
        return bodyOf(MediaSessionsResultBody(items = items))
    }

    private fun handleOpen(): JsonObject = when (val outcome = source.openApp()) {
        is OpenOutcome.Done -> bodyOf(
            DeliveryBody(
                delivery = when (outcome.delivery) {
                    OpenDelivery.OPENED -> "opened"
                    OpenDelivery.NOTIFIED -> "notified"
                },
            ),
        )
        is OpenOutcome.Failed -> failure(errorCode(outcome.error))
    }

    private suspend fun handleLyrics(): JsonObject {
        val resolver = lyrics ?: return bodyOf(MediaLyricsResultBody(kind = "none"))
        val now = source.current() ?: return failure(Errors.NOT_FOUND)
        val track = now.track
        val result = resolver.resolve(
            LyricsQuery(
                title = track.title,
                artist = track.artists.joinToString(", "),
                album = track.album,
                durationSec = (track.durationMs / MS_PER_SECOND).toInt(),
            ),
        )
        val kind = when (result.kind) {
            LyricsKind.SYNCED -> "synced"
            LyricsKind.PLAIN -> "plain"
            LyricsKind.INSTRUMENTAL -> "instrumental"
            LyricsKind.NONE -> "none"
        }
        return bodyOf(MediaLyricsResultBody(kind = kind, text = result.text, source = result.source))
    }

    // Portada e íconos que la PC aún no conoce, seguidos del estado.
    private fun messages(now: NowPlaying?, memo: MutableSet<String>): List<Outgoing> {
        val out = mutableListOf<Outgoing>()
        if (now != null) {
            appendCover(now, memo, out)
            appendAppIcon(now, memo, out)
            appendActionIcons(now, memo, out)
        }
        out += Outgoing(Types.MEDIA_STATE, bodyOf(stateBody(now)))
        return out
    }

    private fun appendCover(now: NowPlaying, memo: MutableSet<String>, out: MutableList<Outgoing>) {
        val id = now.track.coverId ?: return
        val key = COVER_MEMO + id
        if (key in memo) return
        val cover = source.cover(id) ?: return
        memo.removeAll { it.startsWith(COVER_MEMO) }
        memo += key
        out += Outgoing(Types.MEDIA_COVER, bodyOf(MediaCoverBody(id, base64(cover.jpeg))))
    }

    private fun appendAppIcon(
        now: NowPlaying,
        memo: MutableSet<String>,
        out: MutableList<Outgoing>,
    ) {
        val icon = apps.app(now.app)?.icon ?: return
        val id = APP_ICON_PREFIX + now.app
        if (!memo.add(ICON_MEMO + id)) return
        out += Outgoing(Types.MEDIA_ACTION_ICON, bodyOf(MediaActionIconBody(id, base64(icon))))
    }

    private fun appendActionIcons(
        now: NowPlaying,
        memo: MutableSet<String>,
        out: MutableList<Outgoing>,
    ) {
        for (action in now.actions) {
            val id = action.iconId ?: continue
            if (ICON_MEMO + id in memo) continue
            val png = source.actionIcon(id) ?: continue
            memo += ICON_MEMO + id
            out += Outgoing(Types.MEDIA_ACTION_ICON, bodyOf(MediaActionIconBody(id, base64(png))))
        }
    }

    private fun stateBody(now: NowPlaying?): MediaStateBody {
        now ?: return MediaStateBody(active = false)
        val track = now.track
        val appInfo = apps.app(now.app)
        return MediaStateBody(
            active = true,
            app = now.app,
            appName = appInfo?.name,
            appIcon = appInfo?.icon?.let { APP_ICON_PREFIX + now.app },
            track = MediaTrackBody(
                title = track.title.take(MAX_TEXT),
                artists = track.artists.map { it.take(MAX_TEXT) },
                album = track.album.take(MAX_TEXT),
                durationMs = track.durationMs,
                cover = track.coverId,
            ),
            positionMs = now.positionMs,
            isPlaying = now.playing,
            speed = now.speed,
            canSpeed = now.canSpeed,
            volume = now.volume,
            canSeek = now.canSeek,
            canNext = now.canNext,
            canPrevious = now.canPrevious,
            canLike = now.canLike,
            isLiked = now.liked,
            shuffle = now.shuffle,
            repeat = now.repeat?.let {
                when (it) {
                    RepeatMode.OFF -> "off"
                    RepeatMode.ONE -> "one"
                    RepeatMode.ALL -> "all"
                }
            },
            actions = now.actions.map {
                MediaActionBody(it.id, it.name.take(MAX_ACTION_NAME), it.iconId)
            },
            output = now.output?.let {
                MediaOutputBody(
                    kind = when (it.kind) {
                        AudioOutputKind.SPEAKER -> "speaker"
                        AudioOutputKind.WIRED -> "wired"
                        AudioOutputKind.BLUETOOTH -> "bluetooth"
                        AudioOutputKind.CAST -> "cast"
                        AudioOutputKind.OTHER -> "other"
                    },
                    name = it.name?.take(MAX_ACTION_NAME),
                )
            },
            hasQueue = now.hasQueue,
            sessions = now.sessions,
        )
    }

    private fun resultOf(outcome: MediaOutcome): JsonObject = when (outcome) {
        MediaOutcome.Done -> bodyOf(ResultBody(true))
        is MediaOutcome.Failed -> failure(errorCode(outcome.error))
    }

    private fun errorCode(error: MediaError): String = when (error) {
        MediaError.NOT_FOUND -> Errors.NOT_FOUND
        MediaError.UNAVAILABLE -> Errors.UNAVAILABLE
        MediaError.NO_ACCESS -> Errors.NO_ACCESS
    }

    private fun base64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    private companion object {
        const val MAX_TEXT = 300
        const val MAX_ACTION_NAME = 80
        const val PERCENT = 100
        const val MS_PER_SECOND = 1_000L
        const val COVER_MEMO = "cover:"
        const val ICON_MEMO = "micon:"
        const val APP_ICON_PREFIX = "app:"
        val ORDERS = setOf(
            Types.MEDIA_PLAY,
            Types.MEDIA_PAUSE,
            Types.MEDIA_NEXT,
            Types.MEDIA_PREVIOUS,
            Types.MEDIA_SEEK,
            Types.MEDIA_VOLUME,
            Types.MEDIA_LIKE,
            Types.MEDIA_UNLIKE,
            Types.MEDIA_COVER,
            Types.MEDIA_ACTION,
            Types.MEDIA_SHUFFLE,
            Types.MEDIA_REPEAT,
            Types.MEDIA_SPEED,
            Types.MEDIA_QUEUE,
            Types.MEDIA_SKIP_TO,
            Types.MEDIA_SESSIONS,
            Types.MEDIA_USE,
            Types.MEDIA_OPEN,
            Types.MEDIA_LYRICS,
        )
    }
}
