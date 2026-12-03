// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.data.link.protocol.Envelope
import com.mexadev.kinlo.data.link.protocol.Frames
import com.mexadev.kinlo.data.link.protocol.Hello
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.bodyAs
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.tls.TlsIdentity
import com.mexadev.kinlo.domain.link.Fingerprints
import kotlinx.serialization.json.JsonObject
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

private const val PASSWORD = "kinlo-test"
private const val ALIAS = "kinlo"
private const val READ_TIMEOUT_MILLIS = 5_000

// Identidades fijas de prueba (EC P-256, como la del celular).
class TestIdentity private constructor(private val store: KeyStore) : TlsIdentity {
    override val certificate = store.getCertificate(ALIAS) as X509Certificate
    override val privateKey = store.getKey(ALIAS, PASSWORD.toCharArray()) as PrivateKey

    fun keyStore(): KeyStore = store

    companion object {
        fun load(name: String): TestIdentity {
            val store = KeyStore.getInstance("PKCS12")
            val stream = TestIdentity::class.java.getResourceAsStream("/link/$name.p12")
                ?: error("falta la identidad de prueba $name")
            stream.use { store.load(it, PASSWORD.toCharArray()) }
            return TestIdentity(store)
        }
    }
}

// Una PC de mentira: cliente TLS 1.3 con su certificado, que anota la huella del celular.
class FakePc(identity: TestIdentity, port: Int) : AutoCloseable {
    private val socket: SSLSocket
    private var nextId = 0L
    var phoneFingerprint: String = ""
        private set

    init {
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(identity.keyStore(), PASSWORD.toCharArray())
        val context = SSLContext.getInstance("TLSv1.3")
        context.init(keys.keyManagers, arrayOf(AnyServer()), null)
        val plain = Socket(InetAddress.getLoopbackAddress(), port)
        socket = context.socketFactory.createSocket(plain, "kinlo", port, true) as SSLSocket
        socket.enabledProtocols = arrayOf("TLSv1.3")
        socket.soTimeout = READ_TIMEOUT_MILLIS
        socket.startHandshake()
        phoneFingerprint = Fingerprints.of(socket.session.peerCertificates.first().encoded)
    }

    fun send(type: String, body: JsonObject = JsonObject(emptyMap()), re: Long? = null): Long {
        nextId += 1
        Frames.write(socket.outputStream, Envelope(nextId, type, re, body))
        return nextId
    }

    fun hello(name: String = "Escritorio") =
        send("sys.hello", bodyOf(Hello(Protocol.VERSION, name, "linux", "0.0.1")))

    fun read(): Envelope? = Frames.read(socket.inputStream)

    fun battery(): BatteryBody = expect("battery.state").bodyAs()

    // Lee hasta encontrar ese tipo, saltando avisos que lleguen antes.
    fun expect(type: String): Envelope {
        while (true) {
            val envelope = read() ?: error("el celular cerró esperando $type")
            if (envelope.type == type) return envelope
        }
    }

    override fun close() = socket.close()
}

private class AnyServer : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
