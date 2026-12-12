// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.data.link.protocol.Bye
import com.mexadev.kinlo.data.link.protocol.ProofBody
import com.mexadev.kinlo.data.link.protocol.Reasons
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.Welcome
import com.mexadev.kinlo.data.link.protocol.bodyAs
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Admission
import com.mexadev.kinlo.data.link.store.LinkStore
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.link.BeaconState
import com.mexadev.kinlo.domain.link.Hex
import com.mexadev.kinlo.domain.link.PairedPc
import com.mexadev.kinlo.domain.link.PairingProofs
import com.mexadev.kinlo.domain.link.PcConnection
import com.mexadev.kinlo.domain.link.ServerState
import com.mexadev.kinlo.domain.link.WifiNetwork
import com.mexadev.kinlo.domain.pairing.MissReason
import com.mexadev.kinlo.domain.pairing.PairingState
import com.mexadev.kinlo.domain.pairing.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

class LinkCoordinatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val phone = TestIdentity.load("phone")
    private val pc = TestIdentity.load("pc")
    private val home = WifiNetwork("Casa", "11:11:11:11:11:11")
    private val cafe = WifiNetwork("Café", "22:22:22:22:22:22")
    private val secret = ByteArray(16) { 9 }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wifi = FakeWifi()
    private val battery = FakeBattery()
    private val beacon = FakeBeacon()
    private var now = 1_000_000L
    private var counter: Byte = 1
    private val store by lazy {
        LinkStore(folder.root) { size -> ByteArray(size) { counter }.also { counter++ } }
    }

    @After
    fun stop() = scope.cancel()

    private fun coordinator(vararg pcs: PairedPc): LinkCoordinator {
        store.savePcs(pcs.toList())
        return LinkCoordinator(
            identity = phone,
            store = store,
            wifi = wifi,
            battery = battery,
            beacon = beacon,
            multicast = FakeMulticast(),
            clock = Clock { now },
            scope = scope,
            profile = PhoneProfile("Pixel de prueba", "0.0.2"),
            log = { },
        ).also { it.start() }
    }

    private fun known(autoReconnect: Boolean = true, vararg blocked: String) = PairedPc(
        fingerprint = pc.fingerprint,
        name = "Escritorio",
        platform = Platform.LINUX,
        autoReconnect = autoReconnect,
        blockedNetworks = blocked.toSet(),
    )

    private fun code() = "KINLO:1:${base32(Hex.decode(pc.fingerprint) ?: ByteArray(0))}:" +
        base32(secret)

    @Test
    fun theServerListensEverywhereExceptBlockedNetworks() = runBlocking {
        val link = coordinator(known(blocked = arrayOf("Café")))
        await { link.serverState() == ServerState.NoWifi }
        wifi.join(cafe)
        await { link.serverState() == ServerState.NetworkBlocked }
        assertEquals(BeaconState.IDLE, beacon.state.value)
        wifi.join(home)
        await { link.serverState() is ServerState.Listening }
        assertEquals(BeaconState.ADVERTISING, beacon.state.value)
        wifi.leave()
        await { link.serverState() == ServerState.NoWifi }
    }

    @Test
    fun eachPcIsAdmittedByItsOwnSettings() = runBlocking {
        val link = coordinator(known(blocked = arrayOf("Café")))
        wifi.join(home)
        assertEquals(Admission.Session, link.admission(pc.fingerprint))
        wifi.join(cafe)
        assertEquals(Admission.Refuse(Reasons.NETWORK_NOT_ALLOWED), link.admission(pc.fingerprint))
        link.setAutoReconnect(pc.fingerprint, false)
        assertEquals(Admission.Refuse(Reasons.SCAN_REQUIRED), link.admission(pc.fingerprint))
        assertEquals(Admission.Refuse(Reasons.UNPAIRED), link.admission("ff".repeat(32)))
        assertFalse(link.admits("ff".repeat(32)))
    }

    @Test
    fun scanningPairsWithoutBlockingAnyNetwork() = runBlocking {
        val link = coordinator()
        wifi.join(home)
        await { link.serverState() == ServerState.NoPcs }
        link.pair(code())
        await { link.serverState() is ServerState.Listening }

        FakePc(pc, link.port()).use { client ->
            client.hello()
            client.expect(Types.WELCOME)
            val proof = PairingProofs.pc(secret, pc.fingerprint, client.phoneFingerprint)
            client.send(Types.PAIR_REQUEST, bodyOf(ProofBody(proof)))
            client.expect(Types.PAIR_ACCEPT)
            val welcome = client.expect(Types.WELCOME).bodyAs<Welcome>()
            assertTrue(welcome.paired)
            assertTrue(welcome.autoReconnect)
            await { link.state.value is PairingState.Linked }
            await { link.overview.value.pcs.singleOrNull()?.connection == PcConnection.CONNECTED }

            // La batería llega al saludar y, después, en cuanto cambia.
            assertEquals(BatteryBody(80, false), client.battery())
            await { battery.watching }
            battery.state.value = BatteryBody(55, true)
            assertEquals(BatteryBody(55, true), client.battery())
        }
        val saved = store.loadPcs().single()
        assertEquals("Escritorio", saved.name)
        assertTrue(saved.blockedNetworks.isEmpty())
        await { !battery.watching }
    }

    @Test
    fun aCodeThatIsNotKinloIsReported() = runBlocking {
        val link = coordinator()
        link.pair("https://example.com")
        assertEquals(PairingState.Missed(MissReason.INVALID_CODE), link.state.value)
        link.reset()
        assertEquals(PairingState.Scanning, link.state.value)
    }

    @Test
    fun anExpiredCodeNoLongerPairs() = runBlocking {
        val link = coordinator()
        wifi.join(home)
        link.pair(code())
        now += 61_000
        assertEquals(Admission.Refuse(Reasons.UNPAIRED), link.admission(pc.fingerprint))
    }

    @Test
    fun forgettingTellsThePcAndRotatesTheKey() = runBlocking {
        val link = coordinator(known())
        wifi.join(home)
        await { link.serverState() is ServerState.Listening }
        val before = link.presenceKey()
        FakePc(pc, link.port()).use { client ->
            client.hello()
            client.expect(Types.WELCOME)
            await { link.overview.value.pcs.single().connection == PcConnection.CONNECTED }
            link.forget(pc.fingerprint)
            client.expect(Types.PAIR_REVOKE)
            assertEquals(Reasons.UNPAIRED, client.expect(Types.BYE).bodyAs<Bye>().reason)
        }
        assertTrue(store.loadPcs().isEmpty())
        assertFalse(before == link.presenceKey())
        await { link.serverState() == ServerState.NoPcs }
    }

    @Test
    fun blockingTheNetworkClosesTheSession() = runBlocking {
        val link = coordinator(known())
        wifi.join(home)
        await { link.serverState() is ServerState.Listening }
        FakePc(pc, link.port()).use { client ->
            client.hello()
            client.expect(Types.WELCOME)
            await { link.overview.value.pcs.single().connection == PcConnection.CONNECTED }
            link.blockCurrentNetwork(pc.fingerprint)
            assertEquals(
                Reasons.NETWORK_NOT_ALLOWED,
                client.expect(Types.BYE).bodyAs<Bye>().reason,
            )
        }
    }

    @Test
    fun blockingSavesTheCurrentNetworkAndUnblockingReopens() = runBlocking {
        val link = coordinator(known())
        wifi.join(home)
        await { link.serverState() is ServerState.Listening }
        link.blockCurrentNetwork(pc.fingerprint)
        await { link.serverState() == ServerState.NetworkBlocked }
        assertEquals(PcConnection.NETWORK_BLOCKED, link.overview.value.pcs.single().connection)
        assertEquals(setOf("Casa"), store.loadPcs().single().blockedNetworks)
        assertEquals(Admission.Refuse(Reasons.NETWORK_NOT_ALLOWED), link.admission(pc.fingerprint))
        wifi.join(cafe)
        await { link.serverState() is ServerState.Listening }
        link.unblockNetwork(pc.fingerprint, "Casa")
        assertTrue(store.loadPcs().single().blockedNetworks.isEmpty())
        wifi.join(home)
        await { link.serverState() is ServerState.Listening }
        assertEquals(Admission.Session, link.admission(pc.fingerprint))
    }

    @Test
    fun anUnreadableNetworkOnlyServesPcsWithoutBlocks() = runBlocking {
        val link = coordinator(known(blocked = arrayOf("Café")))
        wifi.join(WifiNetwork(null, null))
        await { link.serverState() == ServerState.NetworkBlocked }
        link.unblockNetwork(pc.fingerprint, "Café")
        await { link.serverState() is ServerState.Listening }
        assertEquals(Admission.Session, link.admission(pc.fingerprint))
    }

    private fun LinkCoordinator.serverState() = overview.value.server

    private fun LinkCoordinator.port(): Int {
        val listening = overview.value.server as ServerState.Listening
        return listening.address.substringAfterLast(':').toInt()
    }
}

private const val WAIT_MILLIS = 5_000L
private const val POLL_MILLIS = 10L

internal suspend fun await(condition: () -> Boolean) {
    withTimeout(WAIT_MILLIS) {
        while (!condition()) kotlinx.coroutines.delay(POLL_MILLIS)
    }
}

internal class FakeWifi : WifiSource {
    private val link = MutableStateFlow<WifiLink?>(null)
    override val current: StateFlow<WifiLink?> = link

    fun join(network: WifiNetwork) {
        val loopback = InetAddress.getLoopbackAddress()
        link.value = WifiLink(network, loopback) { DatagramSocket(InetSocketAddress(loopback, 0)) }
    }

    fun leave() {
        link.value = null
    }

    override fun refresh() = Unit
}

internal class FakeBattery : BatterySource {
    override val state = MutableStateFlow<BatteryBody?>(BatteryBody(80, false))

    @Volatile
    var watching = false

    override fun setActive(active: Boolean) {
        watching = active
    }
}

internal class FakeBeacon : PresenceBeacon {
    override val state = MutableStateFlow(BeaconState.IDLE)

    override fun start(key: ByteArray) {
        state.value = BeaconState.ADVERTISING
    }

    override fun stop() {
        state.value = BeaconState.IDLE
    }

    override fun refresh() = Unit
}

internal class FakeMulticast : MulticastGuard {
    override fun acquire() = Unit

    override fun release() = Unit
}

private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
private const val BITS = 5
private const val BYTE_BITS = 8
private const val MASK = 0x1F

private fun base32(bytes: ByteArray): String = buildString {
    var buffer = 0
    var bits = 0
    for (byte in bytes) {
        buffer = (buffer shl BYTE_BITS) or (byte.toInt() and 0xFF)
        bits += BYTE_BITS
        while (bits >= BITS) {
            append(BASE32[(buffer shr (bits - BITS)) and MASK])
            bits -= BITS
        }
    }
    if (bits > 0) append(BASE32[(buffer shl (BITS - bits)) and MASK])
}
