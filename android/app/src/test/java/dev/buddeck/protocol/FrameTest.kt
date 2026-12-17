package dev.buddeck.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTest {

    /** All unit-test vectors from the brief, sequence 1. */
    private val vectors = listOf(
        Triple("get protocol", Frame(0xC001, 1), "55 60 01 01 c0 00 00 01 24 df"),
        Triple("activate", Frame(0xF001, 1), "55 60 01 01 f0 00 00 01 2b df"),
        Triple("get battery", Frame(0xC007, 1), "55 60 01 07 c0 00 00 01 ac df"),
        Triple("get gestures", Frame(0xC018, 1), "55 60 01 18 c0 00 00 01 39 1d"),
        Triple("ANC on", Frame(0xF00F, 1, hexBytes("01 04 00")), "55 60 01 0f f0 03 00 01 01 04 00 fa 87"),
        Triple("transparency", Frame(0xF00F, 1, hexBytes("01 07 00")), "55 60 01 0f f0 03 00 01 01 07 00 fa 77"),
        Triple("ANC off", Frame(0xF00F, 1, hexBytes("01 05 00")), "55 60 01 0f f0 03 00 01 01 05 00 fb 17"),
        Triple("EQ rock", Frame(0xF01D, 1, hexBytes("01 00")), "55 60 01 1d f0 02 00 01 01 00 fa f9"),
        Triple("bass on 3", Frame(0xF051, 1, hexBytes("01 06")), "55 60 01 51 f0 02 00 01 01 06 f7 3f"),
        Triple("low lag on", Frame(0xF040, 1, hexBytes("01 00")), "55 60 01 40 f0 02 00 01 01 00 76 3c"),
        Triple(
            "left double tap play/pause", Frame(0xF003, 1, hexBytes("01 02 01 02 02")),
            "55 60 01 03 f0 05 00 01 01 02 01 02 02 93 3e",
        ),
        Triple(
            "right hold assistant", Frame(0xF003, 1, hexBytes("01 03 01 07 0b")),
            "55 60 01 03 f0 05 00 01 01 03 01 07 0b 51 94",
        ),
        Triple("ring left", Frame(0xF002, 1, hexBytes("02 01")), "55 60 01 02 f0 02 00 01 02 01 d5 08"),
    )

    @Test
    fun crcCheckValue() {
        assertEquals(0x4B37, Crc16.compute("123456789".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun encodesEveryVector() {
        vectors.forEach { (name, frame, hex) ->
            assertArrayEquals(name, hexBytes(hex), frame.encode())
        }
    }

    @Test
    fun parsesEveryVector() {
        vectors.forEach { (name, frame, hex) ->
            val parsed = FrameParser().feed(hexBytes(hex)).single()
            assertEquals(name, frame.command, parsed.command)
            assertEquals(name, 1, parsed.sequence)
            assertArrayEquals(name, frame.payload, parsed.payload)
        }
    }

    @Test
    fun payloadEncodersMatchVectors() {
        val p = Payloads
        // The brief's "ANC on" vector writes 04; real buds use 01 for ANC (see Payloads.NOISE_CODE).
        assertArrayEquals(hexBytes("01 01 00"), p.encodeNoise(dev.buddeck.core.NoiseMode.ANC))
        assertArrayEquals(hexBytes("01 07 00"), p.encodeNoise(dev.buddeck.core.NoiseMode.TRANSPARENCY))
        assertArrayEquals(hexBytes("01 05 00"), p.encodeNoise(dev.buddeck.core.NoiseMode.OFF))
        assertArrayEquals(hexBytes("01 00"), p.encodeEqPreset(dev.buddeck.core.EqPreset.ROCK))
        assertArrayEquals(hexBytes("01 06"), p.encodeBass(dev.buddeck.core.BassBoost(true, 3)))
        assertArrayEquals(hexBytes("01 00"), p.encodeLowLag(true))
        assertArrayEquals(
            hexBytes("01 02 01 02 02"),
            p.encodeGesture(
                dev.buddeck.core.GestureSlot(
                    dev.buddeck.core.Ear.LEFT, dev.buddeck.core.Gesture.DOUBLE_TAP, dev.buddeck.core.GestureAction.PLAY_PAUSE,
                ),
            ),
        )
        assertArrayEquals(
            hexBytes("01 03 01 07 0b"),
            p.encodeGesture(
                dev.buddeck.core.GestureSlot(
                    dev.buddeck.core.Ear.RIGHT, dev.buddeck.core.Gesture.TAP_AND_HOLD,
                    dev.buddeck.core.GestureAction.VOICE_ASSISTANT,
                ),
            ),
        )
        assertArrayEquals(hexBytes("02 01"), p.encodeFindBuds(dev.buddeck.core.Ear.LEFT, true))
    }

    @Test
    fun splitFrameIsReassembled() {
        val bytes = hexBytes("55 60 01 0f f0 03 00 01 01 04 00 fa 87")
        val parser = FrameParser()
        for (cut in 1 until bytes.size) {
            assertTrue(parser.feed(bytes.copyOfRange(0, cut)).isEmpty())
            val frames = parser.feed(bytes.copyOfRange(cut, bytes.size))
            assertEquals("cut at $cut", 1, frames.size)
            assertEquals(0xF00F, frames[0].command)
            assertEquals(0, parser.pendingBytes)
        }
    }

    @Test
    fun byteByByteIsReassembled() {
        val bytes = hexBytes("55 60 01 03 f0 05 00 01 01 02 01 02 02 93 3e")
        val parser = FrameParser()
        val frames = bytes.flatMap { parser.feed(byteArrayOf(it)) }
        assertEquals(1, frames.size)
        assertArrayEquals(hexBytes("01 02 01 02 02"), frames[0].payload)
    }

    @Test
    fun joinedFramesAreSplit() {
        val joined = hexBytes("55 60 01 01 c0 00 00 01 24 df") +
            hexBytes("55 60 01 07 c0 00 00 01 ac df") +
            hexBytes("55 60 01 02 f0 02 00 01 02 01 d5 08")
        val frames = FrameParser().feed(joined)
        assertEquals(listOf(0xC001, 0xC007, 0xF002), frames.map { it.command })
    }

    @Test
    fun joinedWithPartialTailKeepsTail() {
        val a = hexBytes("55 60 01 07 c0 00 00 01 ac df")
        val b = hexBytes("55 60 01 18 c0 00 00 01 39 1d")
        val parser = FrameParser()
        assertEquals(1, parser.feed(a + b.copyOfRange(0, 4)).size)
        val rest = parser.feed(b.copyOfRange(4, b.size))
        assertEquals(0xC018, rest.single().command)
    }

    @Test
    fun badCrcIsDroppedAndNextFrameStillParses() {
        val bad = hexBytes("55 60 01 0f f0 03 00 01 01 04 00 fa 88") // last byte wrong
        val good = hexBytes("55 60 01 07 c0 00 00 01 ac df")
        val discarded = mutableListOf<String>()
        val frames = FrameParser { reason, _ -> discarded += reason }.feed(bad + good)
        assertEquals(listOf(0xC007), frames.map { it.command })
        assertTrue(discarded.contains("bad CRC"))
    }

    @Test
    fun junkBeforeStartIsSkipped() {
        val frames = FrameParser().feed(hexBytes("00 ff 12") + hexBytes("55 60 01 07 c0 00 00 01 ac df"))
        assertEquals(0xC007, frames.single().command)
    }

    @Test
    fun replyCommandClearsTopBit() {
        assertEquals(0x4007, Frame.replyCommandFor(0xC007))
        assertEquals(0x700F, Frame.replyCommandFor(0xF00F))
        assertTrue(Frame(0xE001, 1).isEvent)
    }

    /** Replies captured from real CMF Buds 2a: CRC covers the payload only. */
    @Test
    fun acceptsRealBudsRepliesWithPayloadOnlyCrc() {
        val captured = hexBytes("55 60 01 01 40 06 00 01 31 2e 30 2e 31 0a 16 a2") + // protocol "1.0.1\n"
            hexBytes("55 60 01 01 70 00 00 02 ff ff") + // activate, empty payload
            hexBytes("55 60 01 1c 40 02 00 03 85 b1 a3 54") + // model B185
            hexBytes("55 60 01 07 40 07 00 04 03 02 64 03 41 04 64 0b 51") // battery
        val frames = FrameParser().feed(captured)
        assertEquals(listOf(0x4001, 0x7001, 0x401C, 0x4007), frames.map { it.command })
        assertEquals(listOf(1, 2, 3, 4), frames.map { it.sequence })
        assertEquals("B185", Payloads.decodeModelId(frames[2].payload))
        val battery = Payloads.decodeBattery(frames[3].payload)
        assertEquals(100, battery.left?.percent)
        assertEquals(65, battery.right?.percent)
        assertEquals(100, battery.case?.percent)
    }
}
