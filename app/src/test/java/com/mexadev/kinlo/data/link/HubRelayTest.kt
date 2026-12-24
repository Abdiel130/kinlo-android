// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.hub.AppCatalog
import com.mexadev.kinlo.data.hub.AppInfo
import com.mexadev.kinlo.data.hub.ChannelInfo
import com.mexadev.kinlo.data.hub.ContactsSource
import com.mexadev.kinlo.data.hub.MessageRelay
import com.mexadev.kinlo.data.hub.MessageSender
import com.mexadev.kinlo.data.hub.NotificationRelay
import com.mexadev.kinlo.data.hub.NotificationSource
import com.mexadev.kinlo.data.link.protocol.ContactsBody
import com.mexadev.kinlo.data.link.protocol.DeliveryBody
import com.mexadev.kinlo.data.link.protocol.KeysBody
import com.mexadev.kinlo.data.link.protocol.NotifAppBody
import com.mexadev.kinlo.data.link.protocol.NotifMediaRequestBody
import com.mexadev.kinlo.data.link.protocol.NotifMediaResultBody
import com.mexadev.kinlo.data.link.protocol.NotifPostedBody
import com.mexadev.kinlo.data.link.protocol.NotifStateBody
import com.mexadev.kinlo.data.link.protocol.ReplyBody
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.SendBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.Welcome
import com.mexadev.kinlo.data.link.protocol.bodyAs
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.store.LinkStore
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.link.PairedPc
import com.mexadev.kinlo.domain.link.ServerState
import com.mexadev.kinlo.domain.link.WifiNetwork
import com.mexadev.kinlo.domain.messages.Channel
import com.mexadev.kinlo.domain.messages.Contact
import com.mexadev.kinlo.domain.messages.ContactNumber
import com.mexadev.kinlo.domain.messages.NumberKind
import com.mexadev.kinlo.domain.messages.SendError
import com.mexadev.kinlo.domain.messages.SendOutcome
import com.mexadev.kinlo.domain.notify.ChatMessage
import com.mexadev.kinlo.domain.notify.FeedChange
import com.mexadev.kinlo.domain.notify.MediaFormat
import com.mexadev.kinlo.domain.notify.MediaKind
import com.mexadev.kinlo.domain.notify.MediaRef
import com.mexadev.kinlo.domain.notify.NotificationMedia
import com.mexadev.kinlo.domain.notify.PhoneNotification
import com.mexadev.kinlo.domain.pairing.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// Notificaciones y mensajes de punta a punta: una PC de mentira habla con el coordinador real.
class HubRelayTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val phone = TestIdentity.load("phone")
    private val pc = TestIdentity.load("pc")
    private val home = WifiNetwork("Casa", "11:11:11:11:11:11")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wifi = FakeWifi()
    private val notifications = FakeNotifications()
    private val sender = FakeSender()
    private val now = 50_000L

    @After
    fun stop() = scope.cancel()

    private fun coordinator(): LinkCoordinator {
        val store = LinkStore(folder.root) { size -> ByteArray(size) { 3 } }
        store.savePcs(
            listOf(
                PairedPc(pc.fingerprint, "Escritorio", Platform.LINUX),
            ),
        )
        val apps = FakeApps()
        return LinkCoordinator(
            identity = phone,
            store = store,
            wifi = wifi,
            battery = FakeBattery(),
            beacon = FakeBeacon(),
            multicast = FakeMulticast(),
            clock = Clock { now },
            scope = scope,
            profile = PhoneProfile("Pixel de prueba", "0.0.2"),
            log = { },
            relays = listOf(
                NotificationRelay(notifications, apps, Clock { now }),
                MessageRelay(FakeContacts(), sender, apps),
            ),
        ).also { it.start() }
    }

    private suspend fun connect(): FakePc {
        val link = coordinator()
        wifi.join(home)
        await { link.overview.value.server is ServerState.Listening }
        val address = link.overview.value.server as ServerState.Listening
        val client = FakePc(pc, address.address.substringAfterLast(':').toInt())
        client.hello()
        val welcome = client.expect(Types.WELCOME).bodyAs<Welcome>()
        assertTrue("notif" in welcome.topics)
        return client
    }

    @Test
    fun aSessionStartsWithTheFullPictureAndThenOnlyChanges() = runBlocking {
        notifications.items = listOf(note("a", at = now - 3_000))
        connect().use { client ->
            val state = client.expect(Types.NOTIF_STATE).bodyAs<NotifStateBody>()
            assertTrue(state.access)
            assertEquals(listOf("a"), state.items.map { it.key })
            assertEquals(3_000, state.items.single().ageMs)
            assertEquals(listOf("WhatsApp"), state.apps.map { it.name })
            assertTrue(notifications.shared)

            // Una app que la PC ya conoce no se vuelve a presentar.
            notifications.emit(FeedChange.Posted(note("b", at = now), alert = true))
            val posted = client.expect(Types.NOTIF_POSTED).bodyAs<NotifPostedBody>()
            assertEquals("b", posted.item.key)
            assertTrue(posted.alert)

            // Una app nueva se presenta antes de su primera notificación.
            notifications.emit(FeedChange.Posted(note("c", app = "org.telegram.messenger"), false))
            val app = client.read()
            assertEquals(Types.NOTIF_APP, app?.type)
            assertEquals("Telegram", app?.bodyAs<NotifAppBody>()?.name)
            assertEquals(Types.NOTIF_POSTED, client.read()?.type)

            notifications.emit(FeedChange.Removed(listOf("a")))
            assertEquals(listOf("a"), client.expect(Types.NOTIF_REMOVED).bodyAs<KeysBody>().keys)
        }
    }

    @Test
    fun withoutAccessThePcIsToldSo() = runBlocking {
        notifications.access.value = false
        connect().use { client ->
            val state = client.expect(Types.NOTIF_STATE).bodyAs<NotifStateBody>()
            assertFalse(state.access)
            // Conceder el permiso con la PC conectada le manda la foto nueva.
            notifications.items = listOf(note("a"))
            notifications.access.value = true
            assertTrue(client.expect(Types.NOTIF_STATE).bodyAs<NotifStateBody>().access)
        }
    }

    @Test
    fun ordersAreAnsweredToTheirRequest() = runBlocking {
        connect().use { client ->
            client.expect(Types.NOTIF_STATE)
            val dismiss = client.send(Types.NOTIF_DISMISS, bodyOf(KeysBody(listOf("a", "b"))))
            assertEquals(dismiss, client.expect(Types.RESULT).re)
            assertEquals(listOf("a", "b"), notifications.dismissed)

            val reply = client.send(Types.NOTIF_REPLY, bodyOf(ReplyBody("x", "Voy")))
            val replied = client.expect(Types.RESULT)
            assertEquals(reply, replied.re)
            assertEquals(ResultBody(false, "not_found"), replied.bodyAs<ResultBody>())

            client.send(Types.CONTACTS_LIST)
            val contacts = client.expect(Types.RESULT).bodyAs<ContactsBody>()
            assertTrue(contacts.access)
            assertEquals(listOf("sms", "whatsapp"), contacts.channels.map { it.id })
            val ana = contacts.items.single()
            assertEquals(listOf("whatsapp"), ana.channels)
            assertEquals(listOf("whatsapp"), ana.direct)

            val send = SendBody("whatsapp", "+525512345678", "Hola", "Ana")
            client.send(Types.MSG_SEND, bodyOf(send))
            assertEquals("opened", client.expect(Types.RESULT).bodyAs<DeliveryBody>().delivery)
            assertEquals(send.text, sender.sent.single())

            client.send(Types.MSG_SEND, bodyOf(SendBody("fax", "1", "Hola")))
            assertEquals("unavailable", client.expect(Types.RESULT).bodyAs<ResultBody>().error)

            notifications.mediaItems["st1"] =
                NotificationMedia("st1", MediaFormat.PNG, byteArrayOf(1, 2, 3))
            client.send(Types.NOTIF_MEDIA, bodyOf(NotifMediaRequestBody("st1", "full")))
            val media = client.expect(Types.RESULT).bodyAs<NotifMediaResultBody>()
            assertEquals("st1", media.id)
            assertEquals("png", media.format)
            assertEquals("AQID", media.image)
            assertEquals(listOf("st1" to true), notifications.mediaRequests)

            client.send(Types.NOTIF_MEDIA, bodyOf(NotifMediaRequestBody("missing")))
            assertEquals("not_found", client.expect(Types.RESULT).bodyAs<ResultBody>().error)
        }
    }

    @Test
    fun notificationMediaMetadataTravelsInMessages() = runBlocking {
        val photo = MediaRef("ph1", MediaKind.IMAGE, 1600, 1200)
        val sticker = MediaRef("st1", MediaKind.STICKER, 512, 512)
        notifications.items = listOf(
            note("a", at = now).copy(
                messages = listOf(
                    ChatMessage("Ana", "Foto", now - 2_000, me = false, media = photo),
                    ChatMessage("Ana", "Sticker", now, me = false, media = sticker),
                ),
            ),
        )
        connect().use { client ->
            val state = client.expect(Types.NOTIF_STATE).bodyAs<NotifStateBody>()
            val msgs = state.items.single().messages
            assertEquals("ph1", msgs[0].media?.id)
            assertEquals("image", msgs[0].media?.kind)
            assertEquals(1600, msgs[0].media?.width)
            assertEquals("st1", msgs[1].media?.id)
            assertEquals("sticker", msgs[1].media?.kind)
        }
    }

    private fun note(key: String, at: Long = now, app: String = "com.whatsapp") =
        PhoneNotification(key, app, "Ana", "Hola", at, conversation = true, canReply = true)
}

private class FakeNotifications : NotificationSource {
    override val access = MutableStateFlow(true)
    override val changes = MutableSharedFlow<FeedChange>(extraBufferCapacity = 16)

    @Volatile
    var items: List<PhoneNotification> = emptyList()

    @Volatile
    var shared = false
    val dismissed = mutableListOf<String>()
    val mediaItems = mutableMapOf<String, NotificationMedia>()
    val mediaRequests = mutableListOf<Pair<String, Boolean>>()

    suspend fun emit(change: FeedChange) = changes.emit(change)

    override fun setSharing(active: Boolean) {
        shared = active
    }

    override fun snapshot() = items

    override fun dismiss(keys: List<String>) {
        dismissed += keys
    }

    override fun reply(key: String, text: String) = SendOutcome.Failed(SendError.NOT_FOUND)

    override fun media(id: String, full: Boolean): NotificationMedia? {
        mediaRequests += id to full
        return mediaItems[id]
    }
}

private class FakeApps : AppCatalog {
    override fun app(packageName: String) = when (packageName) {
        "com.whatsapp" -> AppInfo(packageName, "WhatsApp", byteArrayOf(1), 0xFF25D366.toInt())
        "org.telegram.messenger" -> AppInfo(packageName, "Telegram", null, null)
        else -> null
    }
}

private class FakeContacts : ContactsSource {
    override fun hasAccess() = true

    override fun contacts(limit: Int) = listOf(
        Contact(
            "1",
            "Ana",
            starred = true,
            numbers = listOf(ContactNumber("+525512345678", NumberKind.MOBILE)),
            channels = setOf(Channel.WHATSAPP),
        ),
    )
}

private class FakeSender : MessageSender {
    val sent = mutableListOf<String>()

    override fun channels() = listOf(
        ChannelInfo(Channel.SMS, "com.google.android.apps.messaging", ready = false),
        ChannelInfo(Channel.WHATSAPP, "com.whatsapp", ready = true),
    )

    override fun direct(numbers: List<String>, name: String?) = setOf(Channel.WHATSAPP)

    override suspend fun send(
        channel: Channel,
        to: String,
        text: String,
        name: String?,
    ): SendOutcome {
        sent += text
        return SendOutcome.Opened
    }
}

