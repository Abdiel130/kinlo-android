// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTest {
    private val song = NowPlaying(
        app = "com.spotify.music",
        track = Track("Luz de neón", listOf("Satélite Norte"), "Norte", 200_000, "ab12"),
        positionMs = 10_000,
        measuredAt = 1_000,
        playing = true,
        speed = 1f,
        volume = 60,
        canSeek = true,
        canNext = true,
        canPrevious = true,
        canLike = false,
        liked = null,
    )

    @Test
    fun theSongMovesOnlyWhilePlayingAndStopsAtTheEnd() {
        assertEquals(15_000, song.positionAt(6_000))
        assertEquals(10_000, song.copy(playing = false).positionAt(6_000))
        assertEquals(200_000, song.positionAt(10_000_000))
        // Un reloj que va para atrás no regresa la canción.
        assertEquals(10_000, song.positionAt(0))
    }

    @Test
    fun theSameSongReportedAgainIsNotSent() {
        val later = song.copy(positionMs = 14_900, measuredAt = 6_000)
        assertFalse(MediaDiff.worthSending(song, later))
        assertFalse(MediaDiff.worthSending(null, null))
    }

    @Test
    fun realChangesAreSent() {
        assertTrue(MediaDiff.worthSending(song, song.copy(playing = false)))
        assertTrue(MediaDiff.worthSending(song, song.copy(volume = 61)))
        assertTrue(MediaDiff.worthSending(song, song.copy(positionMs = 90_000, measuredAt = 6_000)))
        assertTrue(MediaDiff.worthSending(song, null))
        assertTrue(MediaDiff.worthSending(null, song))
    }
}
