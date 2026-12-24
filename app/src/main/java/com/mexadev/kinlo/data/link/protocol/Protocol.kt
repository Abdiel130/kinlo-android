// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

// El protocolo de Kinlo tal como lo define kinlo-desktop/protocol/PROTOCOL.md.
object Protocol {
    const val VERSION = 1
    const val PORT = 47820
    const val MAX_FRAME = 1 shl 20
    const val MAX_DATAGRAM = 512
    const val HANDSHAKE_MILLIS = 10_000
    // Sin recibir nada de la PC en este tiempo, la conexión se da por muerta. La PC late cada 10 s:
    // así el celular nunca necesita temporizadores propios.
    const val IDLE_MILLIS = 45_000
    // Cambios de un mismo tema más seguidos que esto se agrupan y se manda solo el último.
    const val COALESCE_MILLIS = 250L
    const val TOPIC_BATTERY = "battery"
    const val TOPIC_NOTIF = "notif"
    const val TOPIC_MEDIA = "media"
}

object Types {
    const val HELLO = "sys.hello"
    const val WELCOME = "sys.welcome"
    const val PING = "sys.ping"
    const val PONG = "sys.pong"
    const val RESULT = "sys.result"
    const val BYE = "sys.bye"
    const val PAIR_REQUEST = "pair.request"
    const val PAIR_ACCEPT = "pair.accept"
    const val PAIR_REVOKE = "pair.revoke"
    const val PRESENCE_STATE = "presence.state"
    const val BATTERY_STATE = "battery.state"
    const val NOTIF_STATE = "notif.state"
    const val NOTIF_POSTED = "notif.posted"
    const val NOTIF_REMOVED = "notif.removed"
    const val NOTIF_APP = "notif.app"
    const val NOTIF_DISMISS = "notif.dismiss"
    const val NOTIF_REPLY = "notif.reply"
    const val NOTIF_MEDIA = "notif.media"
    const val CONTACTS_LIST = "contacts.list"
    const val MSG_SEND = "msg.send"
    const val MEDIA_STATE = "media.state"
    const val MEDIA_COVER = "media.cover"
    const val MEDIA_PLAY = "media.play"
    const val MEDIA_PAUSE = "media.pause"
    const val MEDIA_NEXT = "media.next"
    const val MEDIA_PREVIOUS = "media.previous"
    const val MEDIA_SEEK = "media.seek"
    const val MEDIA_VOLUME = "media.volume"
    const val MEDIA_LIKE = "media.like"
    const val MEDIA_UNLIKE = "media.unlike"
    const val MEDIA_ACTION_ICON = "media.actionIcon"
    const val MEDIA_ACTION = "media.action"
    const val MEDIA_SHUFFLE = "media.shuffle"
    const val MEDIA_REPEAT = "media.repeat"
    const val MEDIA_SPEED = "media.speed"
    const val MEDIA_QUEUE = "media.queue"
    const val MEDIA_SKIP_TO = "media.skipTo"
    const val MEDIA_SESSIONS = "media.sessions"
    const val MEDIA_USE = "media.use"
    const val MEDIA_OPEN = "media.open"
    const val MEDIA_LYRICS = "media.lyrics"
}

object Reasons {
    const val UNSUPPORTED_VERSION = "unsupported_version"
    const val SCAN_REQUIRED = "scan_required"
    const val NETWORK_NOT_ALLOWED = "network_not_allowed"
    const val UNPAIRED = "unpaired"
    const val SHUTTING_DOWN = "shutting_down"
    const val LEFT_NETWORK = "left_network"
    const val REPLACED = "replaced"
    const val TIMEOUT = "timeout"
    const val PROTOCOL_ERROR = "protocol_error"
}

object Errors {
    const val UNKNOWN_TYPE = "unknown_type"
    const val BAD_PROOF = "bad_proof"
    const val BAD_REQUEST = "bad_request"
    const val NO_ACCESS = "no_access"
    const val NOT_FOUND = "not_found"
    const val CANNOT_REPLY = "cannot_reply"
    const val UNAVAILABLE = "unavailable"
    const val FAILED = "failed"
}

val ProtocolJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class Envelope(
    val id: Long,
    val type: String,
    val re: Long? = null,
    val body: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class Hello(
    val protocol: Int,
    val name: String,
    val os: String = "",
    val appVersion: String = "",
)

@Serializable
data class PresenceInfo(val ble: Boolean = false)

@Serializable
data class Welcome(
    val protocol: Int,
    val name: String,
    val os: String,
    val appVersion: String,
    val paired: Boolean,
    val autoReconnect: Boolean,
    val presenceKey: String? = null,
    val presence: PresenceInfo = PresenceInfo(),
    val topics: List<String> = emptyList(),
)

@Serializable
data class ResultBody(val ok: Boolean, val error: String? = null, val message: String? = null)

@Serializable
data class Bye(val reason: String)

@Serializable
data class ProofBody(val proof: String)

@Serializable
data class BatteryBody(val percent: Int, val charging: Boolean)

// ── Notificaciones ─────────────────────────────────────────────────────────────────────────

@Serializable
data class NotifMediaBody(
    val id: String,
    val kind: String,
    val width: Int,
    val height: Int,
)

@Serializable
data class NotifMessageBody(
    val sender: String,
    val text: String,
    val ageMs: Long,
    val me: Boolean = false,
    val media: NotifMediaBody? = null,
)

@Serializable
data class NotifItemBody(
    val key: String,
    val app: String,
    val title: String,
    val text: String,
    val ageMs: Long,
    val conversation: Boolean = false,
    val canReply: Boolean = false,
    val avatar: String? = null,
    val media: NotifMediaBody? = null,
    val messages: List<NotifMessageBody> = emptyList(),
)

@Serializable
data class NotifAppBody(
    val app: String,
    val name: String,
    val icon: String? = null,
    val tint: String? = null,
)

@Serializable
data class NotifStateBody(
    val access: Boolean,
    val items: List<NotifItemBody> = emptyList(),
    val apps: List<NotifAppBody> = emptyList(),
)

@Serializable
data class NotifPostedBody(val item: NotifItemBody, val alert: Boolean)

@Serializable
data class KeysBody(val keys: List<String>)

@Serializable
data class ReplyBody(val key: String, val text: String)

@Serializable
data class NotifMediaRequestBody(val id: String, val size: String = "thumb")

@Serializable
data class NotifMediaResultBody(
    val ok: Boolean = true,
    val id: String,
    val format: String,
    val image: String,
)

// ── Mensajes ───────────────────────────────────────────────────────────────────────────────

@Serializable
data class ChannelBody(
    val id: String,
    val app: String,
    val name: String,
    val icon: String? = null,
    val tint: String? = null,
    val ready: Boolean = true,
)

@Serializable
data class NumberBody(val number: String, val kind: String, val label: String? = null)

@Serializable
data class ContactBody(
    val id: String,
    val name: String,
    val starred: Boolean = false,
    val numbers: List<NumberBody>,
    val channels: List<String> = emptyList(),
    val direct: List<String> = emptyList(),
)

@Serializable
data class ContactsBody(
    val ok: Boolean = true,
    val access: Boolean,
    val channels: List<ChannelBody> = emptyList(),
    val items: List<ContactBody> = emptyList(),
)

@Serializable
data class SendBody(
    val channel: String,
    val to: String,
    val text: String,
    val name: String? = null,
)

@Serializable
data class DeliveryBody(val ok: Boolean = true, val delivery: String)

// ── Música ─────────────────────────────────────────────────────────────────────────────────

@Serializable
data class MediaTrackBody(
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String = "",
    val durationMs: Long = 0,
    val cover: String? = null,
)

@Serializable
data class MediaActionBody(
    val id: String,
    val name: String,
    val icon: String? = null,
)

@Serializable
data class MediaOutputBody(
    val kind: String,
    val name: String? = null,
)

@Serializable
data class MediaStateBody(
    val active: Boolean,
    val app: String? = null,
    val appName: String? = null,
    val appIcon: String? = null,
    val track: MediaTrackBody? = null,
    val positionMs: Long = 0,
    val isPlaying: Boolean = false,
    val speed: Float = 1f,
    val canSpeed: Boolean = false,
    val volume: Int = 0,
    val canSeek: Boolean = false,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val canLike: Boolean = false,
    // Ausente si no se sabe: no es lo mismo que «no le gusta».
    val isLiked: Boolean? = null,
    val shuffle: Boolean? = null,
    val repeat: String? = null,
    val actions: List<MediaActionBody> = emptyList(),
    val output: MediaOutputBody? = null,
    val hasQueue: Boolean = false,
    val sessions: Int = 0,
)

@Serializable
data class MediaCoverBody(val id: String, val image: String)

@Serializable
data class MediaCoverRequestBody(val id: String, val size: String = "large")

@Serializable
data class MediaCoverResultBody(val ok: Boolean = true, val id: String, val image: String)

@Serializable
data class MediaActionIconBody(val id: String, val image: String)

@Serializable
data class MediaActionInvokeBody(val id: String)

@Serializable
data class MediaShuffleBody(val on: Boolean)

@Serializable
data class MediaRepeatBody(val mode: String)

@Serializable
data class MediaSpeedBody(val rate: Float)

@Serializable
data class MediaQueueItemBody(val id: Long, val title: String, val artist: String = "")

@Serializable
data class MediaQueueResultBody(
    val ok: Boolean = true,
    val items: List<MediaQueueItemBody> = emptyList(),
)

@Serializable
data class MediaSkipToBody(val queueId: Long)

@Serializable
data class MediaSessionBody(
    val app: String,
    val appName: String,
    val title: String,
    val artist: String = "",
    val isPlaying: Boolean = false,
    val active: Boolean = false,
    val icon: String? = null,
)

@Serializable
data class MediaSessionsResultBody(
    val ok: Boolean = true,
    val items: List<MediaSessionBody> = emptyList(),
)

@Serializable
data class MediaUseBody(val app: String)

@Serializable
data class MediaLyricsResultBody(
    val ok: Boolean = true,
    val kind: String,
    val text: String? = null,
    val source: String? = null,
)

@Serializable
data class SeekBody(val positionMs: Long)

@Serializable
data class VolumeBody(val percent: Int)

class ProtocolException(message: String) : IOException(message)

// Convierte un cuerpo tipado en el objeto JSON del sobre.
inline fun <reified T> bodyOf(value: T): JsonObject =
    ProtocolJson.encodeToJsonElement(value).jsonObject

// Lee el cuerpo de un sobre; un cuerpo inválido es un error de protocolo.
inline fun <reified T> Envelope.bodyAs(): T =
    try {
        ProtocolJson.decodeFromJsonElement<T>(body)
    } catch (error: IllegalArgumentException) {
        throw ProtocolException("cuerpo inválido en $type: ${error.message}")
    }

// Marcos: 4 bytes big-endian con la longitud y luego JSON en UTF-8.
object Frames {
    private const val HEADER = 4
    private const val BYTE_MASK = 0xFF
    private const val SHIFT_3 = 24
    private const val SHIFT_2 = 16
    private const val SHIFT_1 = 8

    fun encode(envelope: Envelope): ByteArray {
        val json = ProtocolJson.encodeToString(Envelope.serializer(), envelope).toByteArray()
        if (json.size > Protocol.MAX_FRAME) throw ProtocolException("marco de ${json.size} bytes")
        val out = ByteArrayOutputStream(HEADER + json.size)
        val length = json.size
        out.write((length ushr SHIFT_3) and BYTE_MASK)
        out.write((length ushr SHIFT_2) and BYTE_MASK)
        out.write((length ushr SHIFT_1) and BYTE_MASK)
        out.write(length and BYTE_MASK)
        out.write(json)
        return out.toByteArray()
    }

    // Un solo write por marco: un solo registro TLS por mensaje.
    fun write(output: OutputStream, envelope: Envelope) {
        output.write(encode(envelope))
        output.flush()
    }

    // Siguiente marco; null si el otro lado cerró limpio entre marcos.
    fun read(input: InputStream): Envelope? {
        val data = DataInputStream(input)
        val length = try {
            data.readInt()
        } catch (_: EOFException) {
            return null
        }
        if (length <= 0 || length > Protocol.MAX_FRAME) {
            throw ProtocolException("marco de $length bytes fuera del rango permitido")
        }
        val payload = ByteArray(length)
        data.readFully(payload)
        return try {
            ProtocolJson.decodeFromString(Envelope.serializer(), payload.decodeToString())
        } catch (error: IllegalArgumentException) {
            throw ProtocolException("mensaje mal formado: ${error.message}")
        }
    }
}
