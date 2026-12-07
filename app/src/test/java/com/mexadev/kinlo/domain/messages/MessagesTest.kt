// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.messages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagesTest {

    @Test
    fun numbersMatchChatIdsWithoutCaringAboutFormatOrCountryCode() {
        assertTrue(PhoneDigits.matches("5215512345678@s.whatsapp.net", "+52 55 1234 5678"))
        assertTrue(PhoneDigits.matches("5215512345678@s.whatsapp.net", "55-1234-5678"))
        assertFalse(PhoneDigits.matches("5215512345678@s.whatsapp.net", "55-1234-0000"))
        // Muy pocos dígitos no alcanzan para decir que es el mismo número.
        assertFalse(PhoneDigits.matches("123456@x", "3456"))
    }

    @Test
    fun namesIgnoreCaseAccentsAndSpaces() {
        assertTrue(Names.same("José  Pérez", "jose perez"))
        assertFalse(Names.same("José", "Josefina"))
        assertFalse(Names.same("", " "))
    }

    @Test
    fun replyBookFindsByNumberThenByNameAndOnlyInThatApp() {
        val book = ReplyBook<String>()
        book.remember(Conversation("com.whatsapp", "Ana", "5215512345678@s.whatsapp.net"), "ana")
        book.remember(Conversation("com.whatsapp", "Equipo"), "equipo")
        book.remember(Conversation("org.telegram.messenger", "Ana"), "ana-tg")

        assertEquals("ana", book.find("com.whatsapp", "+525512345678", null))
        assertEquals("equipo", book.find("com.whatsapp", "+520000000000", "equipo"))
        assertEquals("ana-tg", book.find("org.telegram.messenger", "+525512345678", "Ana"))
        assertNull(book.find("org.thoughtcrime.securesms", "+525512345678", "Ana"))
    }

    @Test
    fun replyBookKeepsTheNewestHandleAndForgetsTheOldest() {
        val book = ReplyBook<Int>(capacity = 2)
        book.remember(Conversation("app", "Ana"), 1)
        book.remember(Conversation("app", "Ana"), 2)
        assertEquals(2, book.find("app", null, "Ana"))
        book.remember(Conversation("app", "Beto"), 3)
        book.remember(Conversation("app", "Caro"), 4)
        assertNull(book.find("app", null, "Ana"))
        assertEquals(4, book.find("app", null, "Caro"))
    }

    @Test
    fun dominantTintIgnoresGreysAndTransparency() {
        val green = 0xFF25D366.toInt()
        val white = 0xFFFFFFFF.toInt()
        val clear = 0x0025D366
        val pixels = IntArray(64) { if (it % 2 == 0) green else white } + IntArray(16) { clear }
        assertEquals("#25D366", Tints.hex(Tints.dominant(pixels) ?: 0))
        assertNull(Tints.dominant(IntArray(64) { white }))
    }
}
