// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Los vectores son los mismos que fijan las pruebas de escritorio: si uno cambia, el otro lado
// deja de entenderse.
class CryptoTest {
    private val pc = Fingerprints.of("pc".toByteArray())
    private val phone = Fingerprints.of("phone".toByteArray())
    private val secret = ByteArray(16) { 7 }

    @Test
    fun proofsMatchTheSharedVector() {
        assertEquals(
            "fbb7b780aa090aa28647784a9a84429882adb1dd537de8e6b1bac02f3dc8903d",
            PairingProofs.pc(secret, pc, phone),
        )
        assertEquals(
            "d793caf5ee27abbaf7022834a7fd3c77640923e1732e24ee835ece496ddcfdc4",
            PairingProofs.phone(secret, phone, pc),
        )
    }

    @Test
    fun verifiesOnlyThePcProofWithTheRightSecret() {
        val proof = PairingProofs.pc(secret, pc, phone)
        assertTrue(PairingProofs.verifyPc(secret, pc, phone, proof))
        assertFalse(PairingProofs.verifyPc(ByteArray(16) { 8 }, pc, phone, proof))
        val mirrored = PairingProofs.phone(secret, phone, pc)
        assertFalse(PairingProofs.verifyPc(secret, pc, phone, mirrored))
        assertFalse(PairingProofs.verifyPc(secret, pc, phone, "no-es-hex"))
    }

    @Test
    fun parsesTheCodeTheDesktopShows() {
        val secretText = "A4DQOBYHA4DQOBYHA4DQOBYHA4"
        val pcText = "3BDDXU52JMIOLELPMX5HWDA7T6I7M7FEBTBFWSEBB6ZPLIZUASEA"
        val code = PairingCode.parse("KINLO:1:$pcText:$secretText")
        assertNotNull(code)
        assertEquals(pc, code?.pcFingerprint)
        assertArrayEquals(secret, code?.secret)
    }

    @Test
    fun rejectsForeignCodes() {
        assertNull(PairingCode.parse("https://example.com"))
        assertNull(PairingCode.parse("KINLO:2:AAAA:BBBB"))
        assertNull(PairingCode.parse("KINLO:1:AAAA:A4DQOBYHA4DQOBYHA4DQOBYHA4"))
    }

    @Test
    fun presenceTokenMatchesTheSharedVector() {
        assertEquals(60_000_000L, PresenceToken.windowOf(1_800_000_015L))
        val key = ByteArray(32) { 3 }
        val token = PresenceToken.of(key, 60_000_000L)
        assertArrayEquals(
            byteArrayOf(0x1b, 0xdd.toByte(), 0x6d, 0xfa.toByte(), 0x3a, 0x64, 0x0a, 0xe6.toByte()),
            token,
        )
        assertFalse(token.contentEquals(PresenceToken.of(key, 60_000_001L)))
    }
}
