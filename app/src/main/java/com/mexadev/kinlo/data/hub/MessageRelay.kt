// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.protocol.ChannelBody
import com.mexadev.kinlo.data.link.protocol.ContactBody
import com.mexadev.kinlo.data.link.protocol.ContactsBody
import com.mexadev.kinlo.data.link.protocol.DeliveryBody
import com.mexadev.kinlo.data.link.protocol.Errors
import com.mexadev.kinlo.data.link.protocol.NumberBody
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.data.link.protocol.SendBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.messages.Channel
import com.mexadev.kinlo.domain.messages.Contact
import com.mexadev.kinlo.domain.messages.SendOutcome
import com.mexadev.kinlo.domain.messages.Tints
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.Base64

// Mensajes nuevos desde la PC: la libreta de contactos y el envío por SMS o por una app.
class MessageRelay(
    private val contacts: ContactsSource,
    private val sender: MessageSender,
    private val apps: AppCatalog,
) : Relay {
    // No es un tema de estado: solo responde órdenes.
    override val topic: String? = null

    override fun start(scope: CoroutineScope, out: Broadcaster) = Unit

    override fun setActive(active: Boolean) = Unit

    override fun opening(memo: MutableSet<String>): List<Outgoing> = emptyList()

    override fun handles(type: String) = type == Types.CONTACTS_LIST || type == Types.MSG_SEND

    override suspend fun handle(type: String, body: JsonObject): JsonObject = try {
        when (type) {
            Types.CONTACTS_LIST -> list()
            else -> send(ProtocolJson.decodeFromJsonElement<SendBody>(body))
        }
    } catch (_: SerializationException) {
        failure(Errors.BAD_REQUEST)
    } catch (_: IllegalArgumentException) {
        failure(Errors.BAD_REQUEST)
    }

    private fun list(): JsonObject {
        val channels = sender.channels().map(::channelBody)
        if (!contacts.hasAccess()) {
            return bodyOf(ContactsBody(access = false, channels = channels))
        }
        val items = contacts.contacts(MAX_CONTACTS).map(::contactBody)
        return bodyOf(ContactsBody(access = true, channels = channels, items = items))
    }

    private suspend fun send(body: SendBody): JsonObject {
        val channel = Channel.of(body.channel) ?: return failure(Errors.UNAVAILABLE)
        if (body.text.isBlank() || body.to.isBlank()) return failure(Errors.BAD_REQUEST)
        return when (val outcome = sender.send(channel, body.to, body.text, body.name)) {
            SendOutcome.Sent -> bodyOf(DeliveryBody(delivery = DELIVERY_SENT))
            SendOutcome.Opened -> bodyOf(DeliveryBody(delivery = DELIVERY_OPENED))
            is SendOutcome.Failed -> failure(errorOf(outcome.error))
        }
    }

    private fun channelBody(info: ChannelInfo): ChannelBody {
        val app = apps.app(info.app)
        return ChannelBody(
            id = info.channel.id,
            app = info.app,
            name = app?.name ?: info.channel.id,
            icon = app?.icon?.let { Base64.getEncoder().encodeToString(it) },
            tint = app?.tint?.let(Tints::hex),
            ready = info.ready,
        )
    }

    private fun contactBody(contact: Contact): ContactBody {
        return ContactBody(
            id = contact.id,
            name = contact.name,
            starred = contact.starred,
            numbers = contact.numbers.map { NumberBody(it.number, it.kind.id, it.label) },
            channels = contact.channels.map { it.id },
            direct = sender.direct(contact.numbers.map { it.number }, contact.name).map { it.id },
        )
    }

    private companion object {
        const val MAX_CONTACTS = 3_000
        const val DELIVERY_SENT = "sent"
        const val DELIVERY_OPENED = "opened"
    }
}
