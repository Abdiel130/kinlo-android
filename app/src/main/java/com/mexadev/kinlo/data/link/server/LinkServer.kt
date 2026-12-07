// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link.server

import com.mexadev.kinlo.data.link.protocol.BatteryBody
import com.mexadev.kinlo.data.link.protocol.Bye
import com.mexadev.kinlo.data.link.protocol.Envelope
import com.mexadev.kinlo.data.link.protocol.Errors
import com.mexadev.kinlo.data.link.protocol.Frames
import com.mexadev.kinlo.data.link.protocol.Hello
import com.mexadev.kinlo.data.link.protocol.PresenceInfo
import com.mexadev.kinlo.data.link.protocol.ProofBody
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.ProtocolException
import com.mexadev.kinlo.data.link.protocol.Reasons
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.Welcome
import com.mexadev.kinlo.data.link.protocol.bodyAs
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.tls.TlsContexts
import com.mexadev.kinlo.data.link.tls.TlsIdentity
import com.mexadev.kinlo.domain.link.Fingerprints
import com.mexadev.kinlo.domain.link.PairingProofs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

// Qué hacer con una PC que ya saludó.
sealed interface Admission {
    // Viene por el QR recién escaneado: emparejar (o abrir sesión) con este secreto.
    class Pair(val secret: ByteArray) : Admission

    data object Session : Admission

    data class Refuse(val reason: String) : Admission
}

// Lo que el servidor necesita saber del celular. Lo implementa el coordinador.
interface PhoneHost {
    val phoneName: String
    val appVersion: String

    // Durante el saludo TLS: ¿se deja pasar este certificado?
    fun admits(pcFingerprint: String): Boolean

    fun admission(pcFingerprint: String): Admission

    // La PC del QR saludó; aún falta verificar su prueba.
    fun onPairingStarted(pcFingerprint: String, hello: Hello)

    // Pruebas verificadas: guardar la PC. Falso si el QR ya no está vigente.
    fun completePairing(pcFingerprint: String, hello: Hello): Boolean

    fun onPairingFailed(pcFingerprint: String)

    fun autoReconnect(pcFingerprint: String): Boolean

    fun presenceKey(): String

    fun beaconActive(): Boolean

    fun battery(): BatteryBody?

    // Temas que el celular sincroniza, para `sys.welcome`.
    fun topics(): List<String> = listOf(Protocol.TOPIC_BATTERY)

    // Lo que una sesión recién abierta recibe después de la batería: la foto de cada tema.
    // `memo` es de la sesión y sirve para no repetirle algo (por ejemplo, el ícono de una app).
    fun opening(memo: MutableSet<String>): List<Outgoing> = emptyList()

    // Atiende una orden de una PC sin bloquear su lectura. Falso si nadie la conoce; si no,
    // `respond` se llama una vez con el cuerpo de `sys.result`.
    fun order(pcFingerprint: String, envelope: Envelope, respond: (JsonObject) -> Unit): Boolean =
        false

    // Llegó algo de alguna PC: el celular está despierto, buen momento para renovar el token BLE.
    fun onActivity()

    fun onSessionsChanged(connected: Set<String>)

    fun onRevokedByPc(pcFingerprint: String)
}

// Un mensaje listo para salir hacia una PC.
class Outgoing(val type: String, val body: JsonObject)

fun interface LinkLog {
    fun log(message: String)
}

// Servidor TLS del celular. Bloqueante a propósito: un hilo por PC, sin temporizadores. Mientras
// nadie habla, ningún hilo corre y el celular puede dormir.
class LinkServer(
    private val identity: TlsIdentity,
    private val host: PhoneHost,
    private val scope: CoroutineScope,
    private val log: LinkLog,
) {
    private val sessions = ConcurrentHashMap<String, PcSession>()
    private val phoneFingerprint = identity.fingerprint

    // Los avisos a las PCs salen de aquí y no del hilo de quien llama (la UI no puede tocar la
    // red). Uno a la vez y en orden: el revoke a una PC sale antes que la llave nueva a las demás.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val outbox = Dispatchers.IO.limitedParallelism(1)

    @Volatile
    private var serverSocket: SSLServerSocket? = null

    val port: Int
        get() = serverSocket?.localPort ?: 0

    val connected: Set<String>
        get() = sessions.keys.toSet()

    // Abre el puerto en esa dirección. Si el preferido está ocupado, uno aleatorio.
    fun start(address: InetAddress, preferredPort: Int = Protocol.PORT): Int {
        val context = TlsContexts.server(identity, host::admits)
        val socket = context.serverSocketFactory.createServerSocket() as SSLServerSocket
        socket.reuseAddress = true
        socket.needClientAuth = true
        socket.enabledProtocols = arrayOf(TlsContexts.PROTOCOL)
        try {
            socket.bind(InetSocketAddress(address, preferredPort))
        } catch (_: BindException) {
            socket.bind(InetSocketAddress(address, 0))
        }
        serverSocket = socket
        scope.launch(Dispatchers.IO) { acceptLoop(socket) }
        return socket.localPort
    }

    // El puerto se libera en el acto (otro servidor puede abrirlo enseguida); las despedidas
    // salen por la cola.
    fun stop(reason: String) {
        closeQuietly(serverSocket)
        serverSocket = null
        later { sessions.values.forEach { it.close(reason) } }
    }

    fun broadcast(type: String, body: JsonObject) = later {
        sessions.values.forEach { it.send(type, body) }
    }

    // Como `broadcast`, pero cada sesión arma lo suyo con su `memo` (lo que ya se le contó).
    fun broadcastEach(build: (memo: MutableSet<String>) -> List<Outgoing>) = later {
        sessions.values.forEach { session ->
            build(session.memo).forEach { session.send(it.type, it.body) }
        }
    }

    // Vuelve a presentar al celular en cada sesión: así una llave de presencia renovada o un
    // ajuste cambiado llegan sin cortar la conexión.
    fun refreshWelcome() = later {
        sessions.values.forEach { it.send(Types.WELCOME, bodyOf(welcome(it.pc, paired = true))) }
    }

    fun close(pcFingerprint: String, reason: String) = later {
        sessions[pcFingerprint]?.close(reason)
    }

    // Avisa a la PC que el celular la olvidó.
    fun revoke(pcFingerprint: String) = later {
        sessions[pcFingerprint]?.run {
            send(Types.PAIR_REVOKE, JsonObject(emptyMap()))
            close(Reasons.UNPAIRED)
        }
    }

    private fun later(block: () -> Unit) {
        scope.launch(outbox) { block() }
    }

    private fun acceptLoop(server: SSLServerSocket) {
        while (!server.isClosed) {
            val socket = try {
                server.accept() as SSLSocket
            } catch (error: IOException) {
                if (!server.isClosed) log.log("aceptar falló: ${error.message}")
                continue
            }
            scope.launch(Dispatchers.IO) { serve(socket) }
        }
    }

    private fun serve(socket: SSLSocket) {
        val session = try {
            socket.tcpNoDelay = true
            socket.soTimeout = Protocol.HANDSHAKE_MILLIS
            socket.startHandshake()
            val leaf = socket.session.peerCertificates.first().encoded
            PcSession(socket, Fingerprints.of(leaf))
        } catch (error: IOException) {
            // PCs desconocidas caen aquí: el certificado no pasó.
            log.log("saludo TLS rechazado: ${error.message}")
            closeQuietly(socket)
            return
        }
        try {
            if (greet(session)) live(session)
        } catch (_: SocketTimeoutException) {
            session.close(Reasons.TIMEOUT)
        } catch (error: ProtocolException) {
            log.log("protocolo: ${error.message}")
            session.close(Reasons.PROTOCOL_ERROR)
        } catch (error: IOException) {
            log.log("sesión terminada: ${error.message}")
            session.close(Reasons.SHUTTING_DOWN)
        } finally {
            if (sessions.remove(session.pc, session)) host.onSessionsChanged(connected)
        }
    }

    // Saludo y, si viene por QR, emparejamiento. Devuelve si la sesión sigue.
    private fun greet(session: PcSession): Boolean {
        val hello = session.expect(Types.HELLO).bodyAs<Hello>()
        if (hello.protocol != Protocol.VERSION) {
            session.close(Reasons.UNSUPPORTED_VERSION)
            return false
        }
        when (val admission = host.admission(session.pc)) {
            is Admission.Refuse -> {
                session.close(admission.reason)
                return false
            }
            is Admission.Pair -> if (!pair(session, hello, admission.secret)) return false
            Admission.Session -> Unit
        }
        session.send(Types.WELCOME, bodyOf(welcome(session.pc, paired = true)))
        sessions.put(session.pc, session)?.close(Reasons.REPLACED)
        host.onSessionsChanged(connected)
        host.battery()?.let { session.send(Types.BATTERY_STATE, bodyOf(it)) }
        // Por la cola, igual que los avisos: así la foto y los cambios llegan en orden.
        later { host.opening(session.memo).forEach { session.send(it.type, it.body) } }
        return true
    }

    private fun pair(session: PcSession, hello: Hello, secret: ByteArray): Boolean {
        host.onPairingStarted(session.pc, hello)
        session.send(Types.WELCOME, bodyOf(welcome(session.pc, paired = false)))
        val request = session.expect(Types.PAIR_REQUEST)
        val proof = request.bodyAs<ProofBody>().proof
        if (!PairingProofs.verifyPc(secret, session.pc, phoneFingerprint, proof)) {
            session.send(Types.RESULT, bodyOf(ResultBody(false, Errors.BAD_PROOF)), request.id)
            session.close(Reasons.PROTOCOL_ERROR)
            host.onPairingFailed(session.pc)
            return false
        }
        val accept = ProofBody(PairingProofs.phone(secret, phoneFingerprint, session.pc))
        session.send(Types.PAIR_ACCEPT, bodyOf(accept), request.id)
        if (!host.completePairing(session.pc, hello)) {
            session.close(Reasons.TIMEOUT)
            return false
        }
        return true
    }

    private fun welcome(pc: String, paired: Boolean) = Welcome(
        protocol = Protocol.VERSION,
        name = host.phoneName,
        os = OS,
        appVersion = host.appVersion,
        paired = paired,
        autoReconnect = host.autoReconnect(pc),
        presenceKey = if (paired) host.presenceKey() else null,
        presence = PresenceInfo(host.beaconActive()),
        topics = host.topics(),
    )

    // La sesión: responder latidos y órdenes hasta que alguien cierre.
    private fun live(session: PcSession) {
        session.idle()
        while (true) {
            val envelope = session.read() ?: return
            host.onActivity()
            when (envelope.type) {
                Types.PING -> session.send(Types.PONG, JsonObject(emptyMap()), envelope.id)
                Types.BYE -> return session.close(null)
                Types.PAIR_REVOKE -> {
                    host.onRevokedByPc(session.pc)
                    return session.close(Reasons.UNPAIRED)
                }
                Types.PONG, Types.RESULT -> Unit
                else -> order(session, envelope)
            }
        }
    }

    private fun order(session: PcSession, envelope: Envelope) {
        val known = host.order(session.pc, envelope) { body ->
            session.send(Types.RESULT, body, envelope.id)
        }
        if (!known) {
            session.send(Types.RESULT, bodyOf(ResultBody(false, Errors.UNKNOWN_TYPE)), envelope.id)
        }
    }

    private companion object {
        const val OS = "android"
    }
}

// Una conexión con una PC. Se escribe desde varios hilos (sesión y avisos): con candado.
private class PcSession(private val socket: SSLSocket, val pc: String) {
    private val input = socket.inputStream
    private val output = socket.outputStream
    private val lock = Any()
    private var nextId = 0L

    // Lo que ya se le contó a esta PC en la sesión (por ejemplo, qué apps conoce).
    val memo: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun read(): Envelope? = Frames.read(input)

    fun expect(type: String): Envelope {
        val envelope = read() ?: throw ProtocolException("la PC cerró antes de $type")
        if (envelope.type != type) {
            throw ProtocolException("se esperaba $type y llegó ${envelope.type}")
        }
        return envelope
    }

    // Tras el saludo, la PC late cada 10 s: si calla más de 45 s, la conexión está muerta.
    fun idle() {
        socket.soTimeout = Protocol.IDLE_MILLIS
    }

    fun send(type: String, body: JsonObject, re: Long? = null) {
        synchronized(lock) {
            nextId += 1
            try {
                Frames.write(output, Envelope(nextId, type, re, body))
            } catch (_: IOException) {
                closeQuietly(socket)
            }
        }
    }

    // Despide con el motivo (si hay) y cierra. Cerrar el socket desbloquea la lectura.
    fun close(reason: String?) {
        if (socket.isClosed) return
        reason?.let { send(Types.BYE, bodyOf(Bye(it))) }
        closeQuietly(socket)
    }
}

private fun closeQuietly(closeable: AutoCloseable?) {
    try {
        closeable?.close()
    } catch (_: IOException) {
        // Cerrar algo que ya se cayó no tiene nada que avisar.
    }
}
