// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.data.link.protocol.Bye
import com.mexadev.kinlo.data.link.protocol.Hello
import com.mexadev.kinlo.data.link.protocol.ProofBody
import com.mexadev.kinlo.data.link.protocol.Reasons
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.Welcome
import com.mexadev.kinlo.data.link.protocol.bodyAs
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Admission
import com.mexadev.kinlo.data.link.server.LinkServer
import com.mexadev.kinlo.data.link.server.PhoneHost
import com.mexadev.kinlo.domain.link.PairingProofs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class LinkServerTest {
    private val phone = TestIdentity.load("phone")
    private val pc = TestIdentity.load("pc")
    private val stranger = TestIdentity.load("stranger")
    private val secret = ByteArray(16) { 5 }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val host = FakeHost()
    private lateinit var server: LinkServer
    private var port = 0

    @Before
    fun start() {
        server = LinkServer(phone, host, scope) { }
        port = server.start(InetAddress.getLoopbackAddress(), preferredPort = 0)
    }

    @After
    fun stop() {
        server.stop(Reasons.SHUTTING_DOWN)
        scope.cancel()
    }

    @Test
    fun pairsBindingBothFingerprints() {
        host.admission = Admission.Pair(secret)
        FakePc(pc, port).use { client ->
            client.hello()
            val first = client.expect(Types.WELCOME).bodyAs<Welcome>()
            assertFalse(first.paired)
            assertNull(first.presenceKey)

            val proof = PairingProofs.pc(secret, pc.fingerprint, client.phoneFingerprint)
            val request = client.send(Types.PAIR_REQUEST, bodyOf(ProofBody(proof)))
            val accept = client.expect(Types.PAIR_ACCEPT)
            assertEquals(request, accept.re)
            val expected = PairingProofs.phone(secret, client.phoneFingerprint, pc.fingerprint)
            assertEquals(expected, accept.bodyAs<ProofBody>().proof)

            val welcome = client.expect(Types.WELCOME).bodyAs<Welcome>()
            assertTrue(welcome.paired)
            assertEquals(host.presenceKey(), welcome.presenceKey)
            assertEquals("Escritorio", host.paired.single().name)
            // Recién vinculada, la PC ya recibe la batería.
            assertEquals(BatteryBody(80, false), client.battery())
        }
    }

    @Test
    fun aWrongProofEndsThePairing() {
        host.admission = Admission.Pair(secret)
        FakePc(pc, port).use { client ->
            client.hello()
            client.expect(Types.WELCOME)
            val wrong = ByteArray(16) { 6 }
            val proof = PairingProofs.pc(wrong, pc.fingerprint, client.phoneFingerprint)
            client.send(Types.PAIR_REQUEST, bodyOf(ProofBody(proof)))
            val result = client.expect(Types.RESULT).bodyAs<ResultBody>()
            assertFalse(result.ok)
            assertEquals(Reasons.PROTOCOL_ERROR, client.expect(Types.BYE).bodyAs<Bye>().reason)
        }
        assertTrue(host.failures.awaitOne())
        assertTrue(host.paired.isEmpty())
    }

    @Test
    fun aKnownPcGetsItsSessionAndHeartbeat() {
        FakePc(pc, port).use { client ->
            client.hello()
            val welcome = client.expect(Types.WELCOME).bodyAs<Welcome>()
            assertTrue(welcome.paired)
            client.expect(Types.BATTERY_STATE)
            val ping = client.send(Types.PING)
            assertEquals(ping, client.expect(Types.PONG).re)
            assertTrue(host.sessions.awaitValue { pc.fingerprint in it })

            server.broadcast(Types.BATTERY_STATE, bodyOf(BatteryBody(41, true)))
            assertEquals(BatteryBody(41, true), client.battery())

            val unknown = client.send("media.play")
            val result = client.expect(Types.RESULT)
            assertEquals(unknown, result.re)
            assertFalse(result.bodyAs<ResultBody>().ok)
        }
        assertTrue(host.sessions.awaitValue { it.isEmpty() })
    }

    @Test
    fun aPcThatNeedsItsCodeIsToldWhy() {
        host.admission = Admission.Refuse(Reasons.SCAN_REQUIRED)
        FakePc(pc, port).use { client ->
            client.hello()
            assertEquals(Reasons.SCAN_REQUIRED, client.expect(Types.BYE).bodyAs<Bye>().reason)
            assertNull(client.read())
        }
    }

    @Test
    fun anUnknownCertificateNeverGetsIn() {
        host.known = setOf(pc.fingerprint)
        val rejected = try {
            FakePc(stranger, port).use { client ->
                // En TLS 1.3 el rechazo llega al primer intercambio, no al saludo.
                client.hello()
                client.read()
            }
            false
        } catch (_: IOException) {
            true
        }
        assertTrue(rejected)
        assertTrue(host.sessions.values.isEmpty())
    }

    @Test
    fun aNewConnectionReplacesTheOldOne() {
        FakePc(pc, port).use { first ->
            first.hello()
            first.expect(Types.WELCOME)
            FakePc(pc, port).use { second ->
                second.hello()
                second.expect(Types.WELCOME)
                assertEquals(Reasons.REPLACED, first.expect(Types.BYE).bodyAs<Bye>().reason)
                val ping = second.send(Types.PING)
                assertEquals(ping, second.expect(Types.PONG).re)
            }
        }
    }

    @Test
    fun forgettingAPcTellsItBeforeClosing() {
        FakePc(pc, port).use { client ->
            client.hello()
            client.expect(Types.WELCOME)
            assertTrue(host.sessions.awaitValue { pc.fingerprint in it })
            server.revoke(pc.fingerprint)
            assertNotNull(client.expect(Types.PAIR_REVOKE))
            assertEquals(Reasons.UNPAIRED, client.expect(Types.BYE).bodyAs<Bye>().reason)
        }
    }

    @Test
    fun aPcForgettingThePhoneIsReported() {
        FakePc(pc, port).use { client ->
            client.hello()
            client.expect(Types.WELCOME)
            client.send(Types.PAIR_REVOKE)
            assertEquals(Reasons.UNPAIRED, client.expect(Types.BYE).bodyAs<Bye>().reason)
        }
        assertTrue(host.revoked.awaitOne())
    }

    @Test
    fun anOldProtocolIsTurnedAway() {
        FakePc(pc, port).use { client ->
            client.send(Types.HELLO, bodyOf(Hello(protocol = 99, name = "Futuro")))
            assertEquals(Reasons.UNSUPPORTED_VERSION, client.expect(Types.BYE).bodyAs<Bye>().reason)
        }
    }
}

// Lo mínimo de un coordinador, observable desde la prueba.
private class FakeHost : PhoneHost {
    @Volatile
    var admission: Admission = Admission.Session

    @Volatile
    var known: Set<String>? = null

    val paired = CopyOnWriteArrayList<Hello>()
    val failures = Signal()
    val revoked = Signal()
    val sessions = Watched<Set<String>>(emptySet())

    override val phoneName = "Pixel de prueba"
    override val appVersion = "0.0.2"

    override fun admits(pcFingerprint: String) = known?.contains(pcFingerprint) ?: true

    override fun admission(pcFingerprint: String) = admission

    override fun onPairingStarted(pcFingerprint: String, hello: Hello) = Unit

    override fun completePairing(pcFingerprint: String, hello: Hello): Boolean {
        paired += hello
        return true
    }

    override fun onPairingFailed(pcFingerprint: String) = failures.fire()

    override fun autoReconnect(pcFingerprint: String) = true

    override fun presenceKey() = "AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM="

    override fun beaconActive() = false

    override fun battery() = BatteryBody(80, false)

    override fun onActivity() = Unit

    override fun onSessionsChanged(connected: Set<String>) = sessions.set(connected)

    override fun onRevokedByPc(pcFingerprint: String) = revoked.fire()
}

private const val WAIT_SECONDS = 5L

class Signal {
    private val latch = java.util.concurrent.CountDownLatch(1)

    fun fire() = latch.countDown()

    fun awaitOne(): Boolean = latch.await(WAIT_SECONDS, TimeUnit.SECONDS)
}

class Watched<T>(initial: T) {
    @Volatile
    var values: T = initial
        private set

    fun set(value: T) {
        values = value
    }

    fun awaitValue(condition: (T) -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (!condition(values)) {
            if (System.nanoTime() > deadline) return false
            Thread.sleep(POLL_MILLIS)
        }
        return true
    }
}

private const val POLL_MILLIS = 10L
