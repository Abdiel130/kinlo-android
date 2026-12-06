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
            digest.update(withoutOwnVersion(File(module, it).readText()).toByteArray())
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        assertEquals(
            "Las dependencias cambiaron: corre python3 scripts/third-party.py",
            hex,
            listing.inputsSha256,
        )
    }

    @Test
    fun versionBumpKeepsTheListingValid() {
        val gradle = "android {\n    versionCode = 3\n    versionName = \"0.1.0\"\n}\n"
        val bumped = gradle.replace("3", "4").replace("0.1.0", "0.1.1")
        assertEquals(withoutOwnVersion(gradle), withoutOwnVersion(bumped))
        assertEquals(
            "android {\n    versionCode = \n    versionName = \n}\n",
            withoutOwnVersion(gradle),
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

    // La versión propia de la app no cambia a los terceros, igual que en scripts/third-party.py:
    // subirla con up-version.sh no debe romper esta prueba.
    private fun withoutOwnVersion(text: String): String =
        OWN_VERSION.replace(text) { it.groupValues[1] }

    private companion object {
        val OWN_VERSION = Regex("""(?m)^([ \t]*version(?:Code|Name)[ \t]*=[ \t]*).*$""")
    }
}
