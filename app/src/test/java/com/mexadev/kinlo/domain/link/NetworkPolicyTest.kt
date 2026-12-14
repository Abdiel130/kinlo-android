// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.link

import com.mexadev.kinlo.domain.pairing.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {
    private val pc = PairedPc("aa", "Escritorio", Platform.LINUX)
    private val home = WifiNetwork("Casa", "11:11:11:11:11:11")
    private val cafe = WifiNetwork("Café", "22:22:22:22:22:22")

    @Test
    fun everyNetworkCountsUntilItIsBlocked() {
        assertTrue(NetworkPolicy.allows(pc, home))
        assertTrue(NetworkPolicy.allows(pc, cafe))
        val blocked = NetworkPolicy.blocking(pc, cafe)
        assertTrue(NetworkPolicy.allows(blocked, home))
        assertFalse(NetworkPolicy.allows(blocked, cafe))
        // Bloquear es por nombre: otro punto de acceso de la misma red también queda fuera.
        assertFalse(NetworkPolicy.allows(blocked, cafe.copy(bssid = "33:33:33:33:33:33")))
    }

    @Test
    fun unblockingRestoresTheNetwork() {
        val blocked = NetworkPolicy.blocking(pc, cafe)
        val unblocked = NetworkPolicy.unblocking(blocked, "Café")
        assertTrue(NetworkPolicy.allows(unblocked, cafe))
        assertSame(unblocked, NetworkPolicy.unblocking(unblocked, "Café"))
    }

    @Test
    fun noWifiIsNeverAllowed() {
        assertFalse(NetworkPolicy.allows(pc, null))
    }

    @Test
    fun anUnreadableNetworkOnlyPassesWithoutBlocks() {
        val unknown = WifiNetwork(null, null)
        assertTrue(NetworkPolicy.allows(pc, unknown))
        assertFalse(NetworkPolicy.allows(NetworkPolicy.blocking(pc, cafe), unknown))
        assertSame(pc, NetworkPolicy.blocking(pc, unknown))
    }

    @Test
    fun blockingTheSameNetworkTwiceKeepsOne() {
        val twice = NetworkPolicy.blocking(NetworkPolicy.blocking(pc, home), home)
        assertEquals(setOf("Casa"), twice.blockedNetworks)
    }
}
