// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.link.store.LinkStore
import com.mexadev.kinlo.data.link.store.LinkStoreException
import com.mexadev.kinlo.domain.link.PairedPc
import com.mexadev.kinlo.domain.pairing.Platform
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LinkStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var counter: Byte = 0
    private fun store(dir: File = folder.root) =
        LinkStore(dir) { size -> ByteArray(size) { counter }.also { counter++ } }

    @Test
    fun keepsEachPcWithItsOwnSettings() {
        val pcs = listOf(
            PairedPc(
                "aa",
                "Escritorio",
                Platform.WINDOWS,
                autoReconnect = false,
                blockedNetworks = setOf("Casa", "Café"),
            ),
            PairedPc("bb", "Laptop", Platform.LINUX),
        )
        store().savePcs(pcs)
        assertEquals(pcs, store().loadPcs())
    }

    @Test
    fun theOldAllowListIsIgnored() {
        File(folder.root, "pcs.json").writeText(
            """[{"fingerprint":"aa","name":"Escritorio","platform":"LINUX",""" +
                """"allowedNetworks":[{"ssid":"Casa","bssids":["11:11:11:11:11:11"]}]}]""",
        )
        val pc = store().loadPcs().single()
        assertTrue(pc.blockedNetworks.isEmpty())
        assertTrue(pc.autoReconnect)
    }

    @Test
    fun startsEmptyAndReportsADamagedFile() {
        assertTrue(store().loadPcs().isEmpty())
        File(folder.root, "pcs.json").writeText("{no es json")
        val failed = try {
            store().loadPcs()
            false
        } catch (_: LinkStoreException) {
            true
        }
        assertTrue(failed)
    }

    @Test
    fun thePresenceKeyLastsUntilRotated() {
        val first = store().presenceKey()
        assertArrayEquals(first, store().presenceKey())
        val rotated = store().rotatePresenceKey()
        assertFalse(first.contentEquals(rotated))
        assertArrayEquals(rotated, store().presenceKey())
    }

    @Test
    fun aDamagedKeyIsReplaced() {
        File(folder.root, "presence.key").writeText("%%%")
        assertEquals(32, store().presenceKey().size)
    }
}
