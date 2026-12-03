// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutTest {
    private fun component(id: Int, name: String, license: String) =
        ThirdPartyComponent(id, name, "1.0", license, ComponentKind.LIBRARY, "", "")

    private val all = listOf(
        component(0, "androidx.core:core", "Apache-2.0"),
        component(1, "org.checkerframework:checker-qual", "MIT"),
        component(2, "Geist", "OFL-1.1"),
    )

    @Test
    fun searchMatchesNameOrLicenseIgnoringCase() {
        assertEquals(listOf(1), searchComponents(all, " mit ").map { it.id })
        assertEquals(listOf(0), searchComponents(all, "ANDROIDX").map { it.id })
        assertEquals(all, searchComponents(all, "  "))
        assertTrue(searchComponents(all, "zzz").isEmpty())
    }

    @Test
    fun fingerprintIsGroupedInFours() {
        assertEquals("ABCD EF01 23", groupedFingerprint("abcdef0123"))
    }

    @Test
    fun reflowJoinsHardWrappedLinesButKeepsStructure() {
        val wrapped = "This license applies to the software and to everything that is\n" +
            "distributed with it, as long as nobody changes it.\n\n" +
            "TERMS\n" +
            "1. The first condition is long enough to be wrapped by hand here and\n" +
            "2. the second one starts its own item."
        val expected = "This license applies to the software and to everything that is " +
            "distributed with it, as long as nobody changes it.\n\n" +
            "TERMS\n" +
            "1. The first condition is long enough to be wrapped by hand here and\n" +
            "2. the second one starts its own item."
        assertEquals(expected, reflowLicense(wrapped))
    }

    @Test
    fun reflowOnlyChangesWhitespace() {
        val text = "  Copyright (c) someone\n\nPermission is hereby granted, free of charge, " +
            "to any\n   person obtaining a copy of this software and associated files.\n"
        val words = { s: String -> s.split(Regex("\\s+")).filter { it.isNotEmpty() } }
        assertEquals(words(text), words(reflowLicense(text)))
    }
}
