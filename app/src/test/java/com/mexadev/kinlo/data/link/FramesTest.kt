// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link

import com.mexadev.kinlo.data.link.protocol.Envelope
import com.mexadev.kinlo.data.link.protocol.Frames
import com.mexadev.kinlo.data.link.protocol.ProtocolException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class FramesTest {
    @Test
    fun encodesExactlyLikeTheDesktop() {
        val bytes = Frames.encode(Envelope(3, "sys.ping"))
        assertArrayEquals(byteArrayOf(0, 0, 0, 36), bytes.copyOfRange(0, 4))
        val json = bytes.copyOfRange(4, bytes.size).decodeToString()
        assertEquals("""{"id":3,"type":"sys.ping","body":{}}""", json)
    }

    @Test
    fun readsBackAndEndsCleanly() {
        val envelope = Envelope(9, "sys.pong", re = 3)
        val input = ByteArrayInputStream(Frames.encode(envelope))
        assertEquals(envelope, Frames.read(input))
        assertNull(Frames.read(input))
    }

    @Test(expected = ProtocolException::class)
    fun rejectsEmptyFrames() {
        Frames.read(ByteArrayInputStream(byteArrayOf(0, 0, 0, 0)))
    }

    @Test(expected = ProtocolException::class)
    fun rejectsHugeFrames() {
        Frames.read(ByteArrayInputStream(byteArrayOf(0, 0x20, 0, 0)))
    }

    @Test
    fun ignoresUnknownFields() {
        val json = """{"id":1,"type":"sys.ping","body":{},"extra":true}""".toByteArray()
        val frame = byteArrayOf(0, 0, 0, json.size.toByte()) + json
        assertEquals("sys.ping", Frames.read(ByteArrayInputStream(frame))?.type)
    }
}
