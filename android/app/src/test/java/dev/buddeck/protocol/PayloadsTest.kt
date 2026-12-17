package dev.buddeck.protocol

import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.NoiseMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PayloadsTest {

    @Test
    fun factoryGestureTableRoundTrips() {
        val factory = hexBytes("08 02010209 02010308 02010716 02010901 03010209 03010308 03010716 03010901")
        assertEquals(DefaultModes.FACTORY_GESTURES, Payloads.decodeGestures(factory))
        assertArrayEquals(factory, Payloads.encodeGestureTable(DefaultModes.FACTORY_GESTURES))
    }

    @Test
    fun batteryDecodesChargingBit() {
        val b = Payloads.decodeBattery(hexBytes("03 02 50 03 d2 04 3c"))
        assertEquals(BatteryLevel(80, false), b.left)
        assertEquals(BatteryLevel(82, true), b.right)
        assertEquals(BatteryLevel(60, false), b.case)
        assertEquals(80, b.lowestBud)
    }

    @Test
    fun batteryWithoutCase() {
        val b = Payloads.decodeBattery(hexBytes("02 02 32 03 33"))
        assertEquals(50, b.left?.percent)
        assertNull(b.case)
    }

    @Test
    fun noiseReadUsesByteOne() {
        assertEquals(NoiseMode.ANC, Payloads.decodeNoise(hexBytes("01 04 00")))
        assertEquals(NoiseMode.TRANSPARENCY, Payloads.decodeNoise(hexBytes("01 07 00")))
        assertEquals(NoiseMode.OFF, Payloads.decodeNoise(hexBytes("01 05 00")))
    }

    /** Captured from real buds after writing each mode. */
    @Test
    fun noiseReadOnRealBudsUsesByteFour() {
        assertEquals(NoiseMode.ANC, Payloads.decodeNoise(hexBytes("02 01 00 01 04 00")))
        assertEquals(NoiseMode.TRANSPARENCY, Payloads.decodeNoise(hexBytes("02 01 00 01 07 00")))
        assertEquals(NoiseMode.OFF, Payloads.decodeNoise(hexBytes("02 01 00 01 05 00")))
        assertEquals(NoiseMode.ANC, Payloads.decodeNoise(hexBytes("02 01 00 01 01 00")))
    }

    @Test
    fun ancLevelsRoundTrip() {
        val codes = mapOf(
            dev.buddeck.core.AncLevel.STRONG to "01 01 00", dev.buddeck.core.AncLevel.MEDIUM to "01 02 00",
            dev.buddeck.core.AncLevel.LIGHT to "01 03 00", dev.buddeck.core.AncLevel.ADAPTIVE to "01 04 00",
        )
        codes.forEach { (level, hex) ->
            assertArrayEquals(hexBytes(hex), Payloads.encodeAncLevel(level))
            val code = hexBytes(hex)[1].toInt()
            val reading = Payloads.decodeNoiseReading(byteArrayOf(2, 1, 0, 1, code.toByte(), 0))
            assertEquals(NoiseMode.ANC, reading.mode)
            assertEquals(level, reading.ancLevel)
        }
        assertNull(Payloads.decodeNoiseReading(hexBytes("02 01 00 01 07 00")).ancLevel)
    }

    @Test
    fun ancIsWrittenAsTheBudsOwnCode() {
        assertArrayEquals(hexBytes("01 01 00"), Payloads.encodeNoise(NoiseMode.ANC))
    }

    @Test
    fun modelIdIsLittleEndian() {
        assertEquals("B185", Payloads.decodeModelId(hexBytes("85 b1 00 00")))
    }

    @Test
    fun firmwareTrimsNulls() {
        assertEquals("1.0.1.42", Payloads.decodeFirmware("1.0.1.42\u0000\u0000".toByteArray()))
    }
}
