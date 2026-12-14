// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.protocol.MediaCoverBody
import com.mexadev.kinlo.data.link.protocol.MediaStateBody
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.SeekBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.VolumeBody
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.media.Cover
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaError
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.NowPlaying
import com.mexadev.kinlo.domain.media.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRelayTest {
    private val source = FakeMedia()
    private val relay = MediaRelay(source, FakeApps())

    @Test
    fun aSessionGetsTheCoverOnceAndThenTheState() {
        source.playing = song("ab12")
        val memo = mutableSetOf<String>()

        val first = relay.opening(memo)
        assertEquals(listOf(Types.MEDIA_COVER, Types.MEDIA_STATE), first.map { it.type })
        assertEquals("ab12", first[0].bodyAs<MediaCoverBody>().id)
        val state = first[1].bodyAs<MediaStateBody>()
        assertTrue(state.active)
        assertEquals("Spotify", state.appName)
        assertEquals("ab12", state.track?.cover)
        assertEquals(listOf("Satélite Norte"), state.track?.artists)
        assertNull(state.isLiked)
        assertTrue(source.listening)

        // La misma portada no se repite en esa sesión.
        assertEquals(listOf(Types.MEDIA_STATE), relay.opening(memo).map { it.type })
    }

    @Test
    fun withoutMusicTheStateSaysSo() {
        val state = relay.opening(mutableSetOf()).single()
        assertEquals(Types.MEDIA_STATE, state.type)
        assertFalse(state.bodyAs<MediaStateBody>().active)
    }

    @Test
    fun ordersReachTheSourceAndFailuresTravelAsErrors() = runBlocking {
        relay.handle(Types.MEDIA_PAUSE, JsonObject(emptyMap()))
        relay.handle(Types.MEDIA_SEEK, bodyOf(SeekBody(-5)))
        relay.handle(Types.MEDIA_VOLUME, bodyOf(VolumeBody(140)))
        assertEquals(listOf("PAUSE", "seek 0", "volume 100"), source.log)

        val like = relay.handle(Types.MEDIA_LIKE, JsonObject(emptyMap()))
        assertEquals(ResultBody(false, "unavailable"), decode<ResultBody>(like))
        val bad = relay.handle(Types.MEDIA_SEEK, JsonObject(emptyMap()))
        assertEquals(ResultBody(false, "bad_request"), decode<ResultBody>(bad))
    }

    @Test
    fun goingIdleStopsListening() {
        relay.opening(mutableSetOf())
        relay.setActive(false)
        assertFalse(source.listening)
    }

    private fun song(cover: String) = NowPlaying(
        app = "com.spotify.music",
        track = Track("Luz de neón", listOf("Satélite Norte"), "Norte", 221_000, cover),
        positionMs = 83_000,
        measuredAt = 0,
        playing = true,
        speed = 1f,
        volume = 60,
        canSeek = true,
        canNext = true,
        canPrevious = true,
        canLike = false,
        liked = null,
    )

    private inline fun <reified T> Outgoing.bodyAs(): T = decode(body)

    private inline fun <reified T> decode(body: JsonObject): T =
        ProtocolJson.decodeFromJsonElement(body)

    private class FakeMedia : MediaSource {
        var playing: NowPlaying? = null
        var listening = false
        val log = mutableListOf<String>()

        override val changes: Flow<Unit> = emptyFlow()

        override fun setActive(active: Boolean) {
            listening = active
        }

        override fun current(): NowPlaying? = playing

        override fun cover(id: String): Cover? = Cover(id, byteArrayOf(1, 2, 3))

        override fun command(command: MediaCommand): MediaOutcome {
            log += command.name
            return MediaOutcome.Done
        }

        override fun seek(positionMs: Long): MediaOutcome {
            log += "seek $positionMs"
            return MediaOutcome.Done
        }

        override fun volume(percent: Int): MediaOutcome {
            log += "volume $percent"
            return MediaOutcome.Done
        }

        override fun like(liked: Boolean): MediaOutcome =
            MediaOutcome.Failed(MediaError.UNAVAILABLE)
    }

    private class FakeApps : AppCatalog {
        override fun app(packageName: String) = AppInfo(packageName, "Spotify", null, null)
    }
}
