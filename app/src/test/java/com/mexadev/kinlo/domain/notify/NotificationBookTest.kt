// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationBookTest {
    private val book = NotificationBook(ownPackage = "com.mexadev.kinlo")

    private fun note(
        key: String,
        at: Long = 1_000,
        group: String? = null,
        summary: Boolean = false,
        alerting: Boolean = true,
        onlyOnce: Boolean = false,
        app: String = "com.whatsapp",
        clearable: Boolean = true,
    ) = PhoneNotification(
        key = key,
        app = app,
        title = "Ana",
        text = "Hola $key",
        postedAt = at,
        group = group,
        summary = summary,
        alerting = alerting,
        onlyAlertOnce = onlyOnce,
        clearable = clearable,
    )

    @Test
    fun newNotificationAlertsAndRepeatedPostDoesNot() {
        val first = book.posted(note("a"))
        assertEquals(listOf(FeedChange.Posted(note("a"), alert = true)), first)
        // Android vuelve a publicar exactamente lo mismo: nadie se entera.
        assertEquals(emptyList<FeedChange>(), book.posted(note("a")))
    }

    @Test
    fun updatedChatAlertsAgainUnlessOnlyOnce() {
        book.posted(note("a", at = 1_000))
        val again = book.posted(note("a", at = 2_000))
        assertEquals(listOf(FeedChange.Posted(note("a", at = 2_000), alert = true)), again)

        book.posted(note("b", at = 1_000, onlyOnce = true))
        val quiet = book.posted(note("b", at = 3_000, onlyOnce = true))
        assertEquals(listOf(FeedChange.Posted(note("b", at = 3_000, onlyOnce = true), false)), quiet)
    }

    @Test
    fun silentNotificationsAreSharedWithoutAlert() {
        val changes = book.posted(note("a", alerting = false))
        assertEquals(listOf(FeedChange.Posted(note("a", alerting = false), alert = false)), changes)
    }

    @Test
    fun ongoingOwnAndEmptyNotificationsAreNotShared() {
        assertTrue(book.posted(note("fija", clearable = false)).isEmpty())
        assertTrue(book.posted(note("propia", app = "com.mexadev.kinlo")).isEmpty())
        assertTrue(book.posted(note("vacia").copy(title = " ", text = "")).isEmpty())
        assertTrue(book.snapshot().isEmpty())
    }

    @Test
    fun summaryOnlyShowsWhileItIsAlone() {
        val summary = note("s", group = "g", summary = true)
        assertEquals(listOf(FeedChange.Posted(summary, alert = true)), book.posted(summary))

        // Llega una hija: el resumen se quita y la hija avisa.
        val child = note("c", group = "g")
        assertEquals(
            listOf(FeedChange.Removed(listOf("s")), FeedChange.Posted(child, alert = true)),
            book.posted(child),
        )
        // Se va la hija: el resumen vuelve sin avisar.
        assertEquals(
            listOf(FeedChange.Removed(listOf("c")), FeedChange.Posted(summary, alert = false)),
            book.removed("c"),
        )
    }

    @Test
    fun resetIsASnapshotNewestFirstAndHidesSummariesWithChildren() {
        book.reset(
            listOf(
                note("viejo", at = 1),
                note("nuevo", at = 9),
                note("s", at = 5, group = "g", summary = true),
                note("c", at = 4, group = "g"),
            ),
        )
        assertEquals(listOf("nuevo", "c", "viejo"), book.snapshot().map { it.key })
    }

    @Test
    fun removingUnknownKeysChangesNothing() {
        assertTrue(book.removed("nadie").isEmpty())
        book.posted(note("a"))
        assertEquals(listOf(FeedChange.Removed(listOf("a"))), book.removed("a"))
        assertTrue(book.snapshot().isEmpty())
    }

    @Test
    fun snapshotIsCapped() {
        book.reset((1..60).map { note("n$it", at = it.toLong()) })
        assertEquals(NotificationBook.SNAPSHOT_LIMIT, book.snapshot().size)
        assertEquals("n60", book.snapshot().first().key)
    }

    @Test
    fun mediaOnlyNotificationsAreSharedAndTrackedForCachePruning() {
        val sticker = MediaRef("st1", MediaKind.STICKER, 512, 512)
        val photo = MediaRef("ph1", MediaKind.IMAGE, 1600, 1200)
        val item = note("img").copy(
            title = "",
            text = "",
            media = photo,
            messages = listOf(ChatMessage("Ana", "", 1_000, me = false, media = sticker)),
        )
        assertEquals(1, book.posted(item).size)
        assertEquals(setOf("ph1", "st1"), book.activeMediaIds())
        book.removed("img")
        assertTrue(book.activeMediaIds().isEmpty())
    }
}
