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

    @Test
    fun onlyAllowedNetworksCount() {
        assertFalse(NetworkPolicy.allows(pc, home))
        val allowed = NetworkPolicy.withNetwork(pc, home)
        assertTrue(NetworkPolicy.allows(allowed, home))
        assertTrue(NetworkPolicy.allows(allowed, home.copy(bssid = "22:22:22:22:22:22")))
        assertFalse(NetworkPolicy.allows(allowed, WifiNetwork("Café", null)))
    }

    @Test
    fun anUnreadableNetworkIsNeverAllowed() {
        val allowed = NetworkPolicy.withNetwork(pc, home)
        assertFalse(NetworkPolicy.allows(allowed, WifiNetwork(null, null)))
        assertFalse(NetworkPolicy.allows(allowed, null))
        assertSame(pc, NetworkPolicy.withNetwork(pc, WifiNetwork(null, "11:11:11:11:11:11")))
    }

    @Test
    fun pinnedAccessPointsRestrictTheNetwork() {
        val pinned = pc.copy(
            allowedNetworks = listOf(AllowedNetwork("Casa", setOf("11:11:11:11:11:11"))),
        )
        assertTrue(NetworkPolicy.allows(pinned, home))
        assertFalse(NetworkPolicy.allows(pinned, home.copy(bssid = "22:22:22:22:22:22")))
    }

    @Test
    fun addingTheSameNetworkTwiceKeepsOne() {
        val twice = NetworkPolicy.withNetwork(NetworkPolicy.withNetwork(pc, home), home)
        assertEquals(1, twice.allowedNetworks.size)
    }
}
