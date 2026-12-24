// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub

import com.mexadev.kinlo.data.link.protocol.DeliveryBody
import com.mexadev.kinlo.data.link.protocol.MediaActionInvokeBody
import com.mexadev.kinlo.data.link.protocol.MediaCoverBody
import com.mexadev.kinlo.data.link.protocol.MediaCoverRequestBody
import com.mexadev.kinlo.data.link.protocol.MediaCoverResultBody
import com.mexadev.kinlo.data.link.protocol.MediaLyricsResultBody
import com.mexadev.kinlo.data.link.protocol.MediaQueueResultBody
import com.mexadev.kinlo.data.link.protocol.MediaRepeatBody
import com.mexadev.kinlo.data.link.protocol.MediaSessionsResultBody
import com.mexadev.kinlo.data.link.protocol.MediaShuffleBody
import com.mexadev.kinlo.data.link.protocol.MediaSkipToBody
import com.mexadev.kinlo.data.link.protocol.MediaSpeedBody
import com.mexadev.kinlo.data.link.protocol.MediaStateBody
import com.mexadev.kinlo.data.link.protocol.MediaUseBody
import com.mexadev.kinlo.data.link.protocol.ProtocolJson
import com.mexadev.kinlo.data.link.protocol.ResultBody
import com.mexadev.kinlo.data.link.protocol.SeekBody
import com.mexadev.kinlo.data.link.protocol.Types
import com.mexadev.kinlo.data.link.protocol.VolumeBody
import com.mexadev.kinlo.data.link.protocol.bodyOf
import com.mexadev.kinlo.data.link.server.Outgoing
import com.mexadev.kinlo.domain.media.AudioOutput
import com.mexadev.kinlo.domain.media.AudioOutputKind
import com.mexadev.kinlo.domain.media.Cover
import com.mexadev.kinlo.domain.media.CustomMediaAction
import com.mexadev.kinlo.domain.media.LyricsCache
import com.mexadev.kinlo.domain.media.LyricsKind
import com.mexadev.kinlo.domain.media.LyricsLookup
import com.mexadev.kinlo.domain.media.LyricsProvider
import com.mexadev.kinlo.domain.media.LyricsQuery
import com.mexadev.kinlo.domain.media.LyricsResolver
import com.mexadev.kinlo.domain.media.LyricsResult
import com.mexadev.kinlo.domain.media.MediaCommand
import com.mexadev.kinlo.domain.media.MediaError
import com.mexadev.kinlo.domain.media.MediaOutcome
import com.mexadev.kinlo.domain.media.MediaSessionInfo
import com.mexadev.kinlo.domain.media.NowPlaying
import com.mexadev.kinlo.domain.media.OpenDelivery
import com.mexadev.kinlo.domain.media.OpenOutcome
import com.mexadev.kinlo.domain.media.QueueEntry
import com.mexadev.kinlo.domain.media.RepeatMode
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
    private val lyricsProvider = FakeLyricsProvider()
    private val relay = MediaRelay(
        source = source,
        apps = FakeApps(),
        lyrics = LyricsResolver(listOf(lyricsProvider), NoCache()),
    )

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
        assertEquals("bluetooth", state.output?.kind)
        assertEquals("WH-1000XM5", state.output?.name)
        assertTrue(source.listening)

        // La misma portada no se repite en esa sesión.
        assertEquals(listOf(Types.MEDIA_STATE), relay.opening(memo).map { it.type })
        // Abrir no dispara búsqueda de letra.
        assertEquals(0, lyricsProvider.calls)
    }

    @Test
    fun actionIconsTravelOncePerSessionBeforeState() {
        source.playing = song("ab12").copy(
            actions = listOf(CustomMediaAction("save", "Guardar", "act:save")),
        )
        val memo = mutableSetOf<String>()

        val first = relay.opening(memo)
        assertEquals(
            listOf(Types.MEDIA_COVER, Types.MEDIA_ACTION_ICON, Types.MEDIA_STATE),
            first.map { it.type },
        )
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
        relay.handle(Types.MEDIA_ACTION, bodyOf(MediaActionInvokeBody("save")))
        relay.handle(Types.MEDIA_SHUFFLE, bodyOf(MediaShuffleBody(true)))
        relay.handle(Types.MEDIA_REPEAT, bodyOf(MediaRepeatBody("one")))
        relay.handle(Types.MEDIA_SPEED, bodyOf(MediaSpeedBody(1.5f)))
        relay.handle(Types.MEDIA_SKIP_TO, bodyOf(MediaSkipToBody(7)))
        relay.handle(Types.MEDIA_USE, bodyOf(MediaUseBody("com.spotify.music")))
        assertEquals(
            listOf(
                "PAUSE",
                "seek 0",
                "volume 100",
                "action save",
                "shuffle true",
                "repeat ONE",
                "speed 1.5",
                "skipTo 7",
                "use com.spotify.music",
            ),
            source.log,
        )

        val like = relay.handle(Types.MEDIA_LIKE, JsonObject(emptyMap()))
        assertEquals(ResultBody(false, "unavailable"), decode<ResultBody>(like))
        val bad = relay.handle(Types.MEDIA_SEEK, JsonObject(emptyMap()))
        assertEquals(ResultBody(false, "bad_request"), decode<ResultBody>(bad))
    }

    @Test
    fun onDemandOrdersReturnLargeCoverQueueSessionsOpenAndLyrics() = runBlocking {
        source.playing = song("ab12")

        val cover = decode<MediaCoverResultBody>(
            relay.handle(Types.MEDIA_COVER, bodyOf(MediaCoverRequestBody("ab12", "large"))),
        )
        assertTrue(cover.ok)
        assertEquals("ab12", cover.id)

        val queue = decode<MediaQueueResultBody>(
            relay.handle(Types.MEDIA_QUEUE, JsonObject(emptyMap())),
        )
        assertEquals(1, queue.items.size)
        assertEquals("Siguiente", queue.items[0].title)

        val sessions = decode<MediaSessionsResultBody>(
            relay.handle(Types.MEDIA_SESSIONS, JsonObject(emptyMap())),
        )
        assertEquals(1, sessions.items.size)
        assertEquals("Spotify", sessions.items[0].appName)

        val opened = decode<DeliveryBody>(
            relay.handle(Types.MEDIA_OPEN, JsonObject(emptyMap())),
        )
        assertEquals("opened", opened.delivery)

        val lyrics = decode<MediaLyricsResultBody>(
            relay.handle(Types.MEDIA_LYRICS, JsonObject(emptyMap())),
        )
        assertEquals("synced", lyrics.kind)
        assertEquals("LRCLIB", lyrics.source)
        assertEquals(1, lyricsProvider.calls)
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
        output = AudioOutput(AudioOutputKind.BLUETOOTH, "WH-1000XM5"),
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

        override fun largeCover(id: String): Cover? = Cover(id, byteArrayOf(1, 2, 3, 4))

        override fun actionIcon(id: String): ByteArray? = byteArrayOf(9, 8, 7)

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

        override fun customAction(id: String): MediaOutcome {
            log += "action $id"
            return MediaOutcome.Done
        }

        override fun shuffle(on: Boolean): MediaOutcome {
            log += "shuffle $on"
            return MediaOutcome.Done
        }

        override fun repeat(mode: RepeatMode): MediaOutcome {
            log += "repeat ${mode.name}"
            return MediaOutcome.Done
        }

        override fun speed(rate: Float): MediaOutcome {
            log += "speed $rate"
            return MediaOutcome.Done
        }

        override fun queue(): List<QueueEntry> = listOf(QueueEntry(7, "Siguiente", "Artista"))

        override fun skipTo(queueId: Long): MediaOutcome {
            log += "skipTo $queueId"
            return MediaOutcome.Done
        }

        override fun sessions(): List<MediaSessionInfo> = listOf(
            MediaSessionInfo("com.spotify.music", "Luz de neón", "Satélite Norte", true, true),
        )

        override fun useSession(app: String): MediaOutcome {
            log += "use $app"
            return MediaOutcome.Done
        }

        override fun openApp(): OpenOutcome = OpenOutcome.Done(OpenDelivery.OPENED)
    }

    private class FakeApps : AppCatalog {
        override fun app(packageName: String) = AppInfo(packageName, "Spotify", null, null)
    }

    private class FakeLyricsProvider : LyricsProvider {
        override val source: String = "LRCLIB"
        var calls = 0

        override suspend fun find(query: LyricsQuery): LyricsLookup {
            calls += 1
            return LyricsLookup.Found(LyricsResult(LyricsKind.SYNCED, "[00:01.00] Hola", source))
        }
    }

    private class NoCache : LyricsCache {
        override fun get(key: String): LyricsResult? = null

        override fun put(key: String, result: LyricsResult) = Unit
    }
}
