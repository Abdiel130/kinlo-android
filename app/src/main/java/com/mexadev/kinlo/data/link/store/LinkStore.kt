// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link.store

import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.domain.link.AllowedNetwork
import com.mexadev.kinlo.domain.link.PairedPc
import com.mexadev.kinlo.domain.pairing.Platform
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.io.IOException
import java.util.Base64

@Serializable
private data class StoredNetwork(val ssid: String, val bssids: List<String> = emptyList())

@Serializable
private data class StoredPc(
    val fingerprint: String,
    val name: String,
    val platform: String,
    val autoReconnect: Boolean = true,
    val allowedNetworks: List<StoredNetwork> = emptyList(),
)

// Lo que el celular recuerda: las PCs vinculadas y su llave de presencia. Vive en la carpeta sin
// respaldo de la app: ni las huellas ni la llave deben viajar a otro celular.
class LinkStore(private val dir: File, private val random: (Int) -> ByteArray) {
    private val pcsFile = File(dir, PCS_FILE)
    private val keyFile = File(dir, KEY_FILE)

    fun loadPcs(): List<PairedPc> {
        if (!pcsFile.exists()) return emptyList()
        return try {
            ProtocolJson.decodeFromString(ListSerializer(StoredPc.serializer()), pcsFile.readText())
                .map { it.toDomain() }
        } catch (error: SerializationException) {
            throw LinkStoreException("pcs.json dañado: ${error.message}", error)
        }
    }

    fun savePcs(pcs: List<PairedPc>) {
        val json = ProtocolJson.encodeToString(
            ListSerializer(StoredPc.serializer()),
            pcs.map { it.toStored() },
        )
        writeAtomically(pcsFile, json.toByteArray())
    }

    // Llave de presencia BLE del celular; se crea la primera vez.
    fun presenceKey(): ByteArray {
        val stored = if (keyFile.exists()) decodeKey(keyFile.readText()) else null
        // Una llave dañada se reemplaza: las PCs la vuelven a recibir al saludar.
        return stored ?: rotatePresenceKey()
    }

    // Llave nueva: la PC olvidada deja de poder reconocer al celular por Bluetooth.
    fun rotatePresenceKey(): ByteArray {
        val key = random(KEY_BYTES)
        writeAtomically(keyFile, Base64.getEncoder().encodeToString(key).toByteArray())
        return key
    }

    private fun decodeKey(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text.trim()).takeIf { it.size == KEY_BYTES }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        dir.mkdirs()
        val temp = File(dir, "${target.name}.tmp")
        temp.outputStream().use { stream ->
            stream.write(bytes)
            stream.fd.sync()
        }
        if (!temp.renameTo(target)) throw IOException("no se pudo reemplazar ${target.name}")
    }

    private companion object {
        const val PCS_FILE = "pcs.json"
        const val KEY_FILE = "presence.key"
        const val KEY_BYTES = 32
    }
}

class LinkStoreException(message: String, cause: Throwable) : IOException(message, cause)

private fun StoredPc.toDomain() = PairedPc(
    fingerprint = fingerprint,
    name = name,
    platform = Platform.entries.firstOrNull { it.name == platform } ?: Platform.LINUX,
    autoReconnect = autoReconnect,
    allowedNetworks = allowedNetworks.map { AllowedNetwork(it.ssid, it.bssids.toSet()) },
)

private fun PairedPc.toStored() = StoredPc(
    fingerprint = fingerprint,
    name = name,
    platform = platform.name,
    autoReconnect = autoReconnect,
    allowedNetworks = allowedNetworks.map { StoredNetwork(it.ssid, it.bssids.sorted()) },
)
