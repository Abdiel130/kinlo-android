// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.protocol.Errors
import com.mexadev.kinlo.data.link.protocol.KeysBody
import com.mexadev.kinlo.data.link.protocol.NotifAppBody
import com.mexadev.kinlo.data.link.protocol.NotifItemBody
import com.mexadev.kinlo.data.link.protocol.NotifMediaBody
import com.mexadev.kinlo.data.link.protocol.NotifMediaRequestBody
import com.mexadev.kinlo.data.link.protocol.NotifMediaResultBody
import com.mexadev.kinlo.data.link.protocol.NotifMessageBody
import com.mexadev.kinlo.data.link.protocol.NotifPostedBody
import com.mexadev.kinlo.data.link.protocol.NotifStateBody
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.data.link.protocol.ReplyBody
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.messages.SendError
import com.mexadev.kinlo.domain.messages.SendOutcome
import com.mexadev.kinlo.domain.messages.Tints
import com.mexadev.kinlo.domain.notify.FeedChange
import com.mexadev.kinlo.domain.notify.MediaFormat
import com.mexadev.kinlo.domain.notify.MediaKind
import com.mexadev.kinlo.domain.notify.MediaRef
import com.mexadev.kinlo.domain.notify.PhoneNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.Base64

// Comparte las notificaciones del celular con sus PCs (tema `notif` del protocolo).
class NotificationRelay(
    private val source: NotificationSource,
    private val apps: AppCatalog,
    private val clock: Clock,
) : Relay {
    override val topic: String = Protocol.TOPIC_NOTIF

    override fun start(scope: CoroutineScope, out: Broadcaster) {
        scope.launch {
            source.changes.collect { change -> out.send(outgoingOf(change)) }
        }
        scope.launch {
            // Conceder o quitar el permiso con PCs conectadas: les llega la foto nueva.
            source.access.drop(1).distinctUntilChanged().collect {
                out.send { memo -> listOf(state(memo)) }
            }
        }
    }

    override fun setActive(active: Boolean) = source.setSharing(active)

    override fun opening(memo: MutableSet<String>): List<Outgoing> {
        source.setSharing(true)
        return listOf(state(memo))
    }

    override fun handles(type: String) =
        type == Types.NOTIF_DISMISS || type == Types.NOTIF_REPLY || type == Types.NOTIF_MEDIA

    override suspend fun handle(type: String, body: JsonObject): JsonObject = try {
        when (type) {
            Types.NOTIF_DISMISS -> dismiss(ProtocolJson.decodeFromJsonElement<KeysBody>(body))
            Types.NOTIF_MEDIA -> media(ProtocolJson.decodeFromJsonElement<NotifMediaRequestBody>(body))
            else -> reply(ProtocolJson.decodeFromJsonElement<ReplyBody>(body))
        }
    } catch (_: SerializationException) {
        failure(Errors.BAD_REQUEST)
    } catch (_: IllegalArgumentException) {
        failure(Errors.BAD_REQUEST)
    }

    private fun dismiss(body: KeysBody): JsonObject {
        source.dismiss(body.keys)
        return bodyOf(ResultBody(true))
    }

    private fun reply(body: ReplyBody): JsonObject {
        if (body.text.isBlank()) return failure(Errors.BAD_REQUEST)
        return resultOf(source.reply(body.key, body.text))
    }

    private fun media(body: NotifMediaRequestBody): JsonObject {
        if (body.id.isBlank()) return failure(Errors.BAD_REQUEST)
        val found = source.media(body.id, full = body.size == SIZE_FULL)
            ?: return failure(Errors.NOT_FOUND)
        val format = when (found.format) {
            MediaFormat.JPEG -> FORMAT_JPEG
            MediaFormat.PNG -> FORMAT_PNG
        }
        return bodyOf(
            NotifMediaResultBody(id = found.id, format = format, image = base64(found.bytes)),
        )
    }

    private fun state(memo: MutableSet<String>): Outgoing {
        if (!source.access.value) {
            return Outgoing(Types.NOTIF_STATE, bodyOf(NotifStateBody(access = false)))
        }
        val items = source.snapshot()
        val now = clock.nowMillis()
        val known = items.map { it.app }.distinct().mapNotNull { app ->
            memo += app
            apps.app(app)?.let(::appBody)
        }
        // Las fotos son lo que pesa: las de las más viejas se omiten si no caben en el marco.
        var budget = AVATAR_BUDGET
        val bodies = items.map { item ->
            val size = item.avatar?.size ?: 0
            val keep = size <= budget
            if (keep) budget -= size
            itemBody(if (keep) item else item.copy(avatar = null), now)
        }
        val body = NotifStateBody(access = true, bodies, known)
        return Outgoing(Types.NOTIF_STATE, bodyOf(body))
    }

    // Lo que cada PC recibe por un cambio. El cuerpo se arma una sola vez para todas.
    private fun outgoingOf(change: FeedChange): (MutableSet<String>) -> List<Outgoing> =
        when (change) {
            is FeedChange.Removed -> {
                val removed = Outgoing(Types.NOTIF_REMOVED, bodyOf(KeysBody(change.keys)))
                ({ listOf(removed) })
            }
            is FeedChange.Posted -> {
                val app = change.item.app
                val body = NotifPostedBody(itemBody(change.item, clock.nowMillis()), change.alert)
                val posted = Outgoing(Types.NOTIF_POSTED, bodyOf(body))
                val intro by lazy {
                    apps.app(app)?.let { Outgoing(Types.NOTIF_APP, bodyOf(appBody(it))) }
                }
                ({ memo -> listOfNotNull(if (memo.add(app)) intro else null, posted) })
            }
        }

    private fun itemBody(item: PhoneNotification, now: Long) = NotifItemBody(
        key = item.key,
        app = item.app,
        title = item.title.take(MAX_TITLE),
        text = item.text.take(MAX_TEXT),
        ageMs = (now - item.postedAt).coerceAtLeast(0),
        conversation = item.conversation,
        canReply = item.canReply,
        avatar = item.avatar?.let(::base64),
        media = item.media?.let(::mediaBody),
        messages = item.messages.takeLast(MAX_MESSAGES).map {
            val age = (now - it.atMillis).coerceAtLeast(0)
            NotifMessageBody(it.sender, it.text.take(MAX_TEXT), age, it.me, it.media?.let(::mediaBody))
        },
    )

    private fun mediaBody(ref: MediaRef) = NotifMediaBody(
        id = ref.id,
        kind = when (ref.kind) {
            MediaKind.IMAGE -> KIND_IMAGE
            MediaKind.STICKER -> KIND_STICKER
        },
        width = ref.width,
        height = ref.height,
    )

    private fun appBody(info: AppInfo) = NotifAppBody(
        app = info.app,
        name = info.name,
        icon = info.icon?.let(::base64),
        tint = info.tint?.let(Tints::hex),
    )

    private fun base64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    private companion object {
        const val MAX_TITLE = 200
        const val MAX_TEXT = 2_000
        const val MAX_MESSAGES = 8
        const val AVATAR_BUDGET = 400_000
        const val SIZE_FULL = "full"
        const val FORMAT_JPEG = "jpeg"
        const val FORMAT_PNG = "png"
        const val KIND_IMAGE = "image"
        const val KIND_STICKER = "sticker"
    }
}

fun failure(error: String): JsonObject = bodyOf(ResultBody(false, error))

fun resultOf(outcome: SendOutcome): JsonObject = when (outcome) {
    SendOutcome.Sent, SendOutcome.Opened -> bodyOf(ResultBody(true))
    is SendOutcome.Failed -> failure(errorOf(outcome.error))
}

fun errorOf(error: SendError): String = when (error) {
    SendError.NO_ACCESS -> Errors.NO_ACCESS
    SendError.NOT_FOUND -> Errors.NOT_FOUND
    SendError.CANNOT_REPLY -> Errors.CANNOT_REPLY
    SendError.UNAVAILABLE -> Errors.UNAVAILABLE
    SendError.FAILED -> Errors.FAILED
}
