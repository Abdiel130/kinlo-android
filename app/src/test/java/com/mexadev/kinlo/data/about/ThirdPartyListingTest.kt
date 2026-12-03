// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.about

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// El listado de licencias se genera a mano con scripts/third-party.py. Estas pruebas avisan si
// las dependencias cambiaron y nadie lo regeneró, o si a algo le falta su texto.
class ThirdPartyListingTest {
    private val module = File(".").absoluteFile
    private val listing = parseThirdParty(
        File(module, "src/main/assets/$THIRD_PARTY_ASSET").readText(),
    )

    @Test
    fun listingMatchesTheDeclaredDependencies() {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf("../gradle/libs.versions.toml", "build.gradle.kts").forEach {
            digest.update(File(module, it).readBytes())
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        assertEquals(
            "Las dependencias cambiaron: corre python3 scripts/third-party.py",
            hex,
            listing.inputsSha256,
        )
    }

    @Test
    fun everyComponentCarriesItsLicenseText() {
        listing.components.forEach { component ->
            assertTrue(component.name, component.texts.isNotEmpty())
            component.texts.forEach { assertTrue(component.name, it in listing.texts.indices) }
        }
    }

    @Test
    fun fontsAndOwnLicenseAreThere() {
        val names = listing.components.map { it.name }
        assertTrue(names.containsAll(listOf("Geist", "Geist Mono", "Instrument Serif")))
        assertTrue(names.any { it.startsWith("androidx.compose") })
        assertTrue(listing.ownLicense.contains("GNU GENERAL PUBLIC LICENSE"))
    }
}
