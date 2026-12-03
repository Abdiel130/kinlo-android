// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.link

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val HMAC = "HmacSHA256"
private const val PROOF_LABEL = "kinlo-pair-v1"
private const val FINGERPRINT_BYTES = 32
private const val SECRET_BYTES = 16
private const val SHORT_ID_CHARS = 16
private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
private const val BITS_PER_CHAR = 5
private const val BITS_PER_BYTE = 8
private const val BYTE_MASK = 0xFF
private const val HEX_RADIX = 16

object Hex {
    fun encode(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun decode(text: String): ByteArray? {
        if (text.length % 2 != 0) return null
        return ByteArray(text.length / 2) { index ->
            val pair = text.substring(index * 2, index * 2 + 2)
            pair.toIntOrNull(HEX_RADIX)?.toByte() ?: return null
        }
    }
}

// Base32 de RFC 4648 sin relleno: la forma compacta del QR.
object Base32 {
    fun decode(text: String): ByteArray? {
        var buffer = 0
        var bits = 0
        val out = ArrayList<Byte>(text.length * BITS_PER_CHAR / BITS_PER_BYTE)
        for (char in text) {
            val value = BASE32_ALPHABET.indexOf(char)
            if (value < 0) return null
            buffer = (buffer shl BITS_PER_CHAR) or value
            bits += BITS_PER_CHAR
            if (bits >= BITS_PER_BYTE) {
                bits -= BITS_PER_BYTE
                out.add(((buffer shr bits) and BYTE_MASK).toByte())
            }
        }
        return out.toByteArray()
    }
}

object Fingerprints {
    // Huella de un certificado: SHA-256 de su forma DER, en hex minúsculas.
    fun of(der: ByteArray): String = Hex.encode(MessageDigest.getInstance("SHA-256").digest(der))

    // Primeros 16 hex: lo que viaja en los sondeos UDP.
    fun shortId(fingerprint: String): String = fingerprint.take(SHORT_ID_CHARS)
}

// Lo que trae el QR de la PC: su huella y el secreto de un solo uso.
class PairingCode(val pcFingerprint: String, val secret: ByteArray) {
    companion object {
        private const val PREFIX = "KINLO"
        private const val VERSION = "1"
        private const val PARTS = 4

        fun parse(text: String): PairingCode? {
            val parts = text.trim().split(':')
            if (parts.size != PARTS || parts[0] != PREFIX || parts[1] != VERSION) return null
            val fingerprint = Base32.decode(parts[2])?.takeIf { it.size == FINGERPRINT_BYTES }
            val secret = Base32.decode(parts[3])?.takeIf { it.size == SECRET_BYTES }
            if (fingerprint == null || secret == null) return null
            return PairingCode(Hex.encode(fingerprint), secret)
        }
    }
}

// Pruebas del emparejamiento: atan el secreto a las dos huellas que cada lado vio en TLS.
object PairingProofs {
    fun pc(secret: ByteArray, pc: String, phone: String): String = proof(secret, "pc", pc, phone)

    fun phone(secret: ByteArray, phone: String, pc: String): String =
        proof(secret, "phone", phone, pc)

    // Compara en tiempo constante la prueba que mandó la PC.
    fun verifyPc(secret: ByteArray, pc: String, phone: String, received: String): Boolean {
        val expected = pc(secret, pc, phone).toByteArray()
        return MessageDigest.isEqual(expected, received.toByteArray())
    }

    private fun proof(secret: ByteArray, role: String, own: String, other: String): String =
        Hex.encode(hmac(secret, "$PROOF_LABEL|$role|$own|$other".toByteArray()))
}

// Token de presencia BLE: HMAC-SHA256(llave, ventana de 30 s en u64 big-endian), 8 bytes.
object PresenceToken {
    const val WINDOW_SECONDS = 30L
    const val BYTES = 8

    fun windowOf(epochSeconds: Long): Long = epochSeconds / WINDOW_SECONDS

    fun of(key: ByteArray, window: Long): ByteArray {
        val message = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(window).array()
        return hmac(key, message).copyOf(BYTES)
    }
}

private fun hmac(key: ByteArray, message: ByteArray): ByteArray =
    Mac.getInstance(HMAC).run {
        init(SecretKeySpec(key, HMAC))
        doFinal(message)
    }
