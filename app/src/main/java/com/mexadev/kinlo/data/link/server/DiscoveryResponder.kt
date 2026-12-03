// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link.server

import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket

@Serializable
private data class Probe(val kinlo: Int, val probe: String)

@Serializable
private data class Reply(val kinlo: Int, val id: String, val port: Int)

// Responde los sondeos UDP de las PCs, siempre por unicast al puerto de origen: así la PC no
// tiene que escuchar en ningún puerto fijo. Nunca responde sondeos que no sean por este celular
// o por la PC cuyo QR se acaba de escanear.
class DiscoveryResponder(
    private val phoneShortId: String,
    // Identificador corto de la PC del QR en curso, si hay.
    private val pendingPc: () -> String?,
    private val tcpPort: () -> Int,
    private val scope: CoroutineScope,
    private val log: LinkLog,
) {
    @Volatile
    private var socket: DatagramSocket? = null

    fun start(socket: DatagramSocket) {
        this.socket = socket
        scope.launch(Dispatchers.IO) { loop(socket) }
    }

    fun stop() {
        socket?.close()
        socket = null
    }

    private fun loop(socket: DatagramSocket) {
        val buffer = ByteArray(Protocol.MAX_DATAGRAM)
        while (!socket.isClosed) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
                answer(socket, packet)
            } catch (error: IOException) {
                if (!socket.isClosed) log.log("descubrimiento: ${error.message}")
            }
        }
    }

    private fun answer(socket: DatagramSocket, packet: DatagramPacket) {
        val probe = parse(packet) ?: return
        val pending = pendingPc()
        val wanted = probe.probe == phoneShortId ||
            (pending != null && probe.probe == "$PAIR_PREFIX$pending")
        val port = tcpPort()
        if (!wanted || port == 0) return
        val reply = ProtocolJson.encodeToString(Reply.serializer(), Reply(1, phoneShortId, port))
        val bytes = reply.toByteArray()
        socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
    }

    private fun parse(packet: DatagramPacket): Probe? {
        val text = String(packet.data, packet.offset, packet.length)
        return try {
            ProtocolJson.decodeFromString(Probe.serializer(), text).takeIf { it.kinlo == 1 }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val PAIR_PREFIX = "pair:"
    }
}
