package dev.buddeck.protocol

import dev.buddeck.core.PairedDevice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pages captured from real CMF Buds 2a, 2026-12-17. */
class PairedDevicesTest {
    private val page0 = hexBytes(
        "04 00 02 01 c8 80 6d 41 02 af 10 52 47 4c e2 80 99 73 20 4d 61 63 20 4d 69 6e 69 " +
            "11 b8 7e 39 38 7d d2 07 41 62 68 69 6e 61 76",
    )
    private val page2 = hexBytes(
        "04 02 02 00 ac c0 48 a4 1e dc 13 4f 6e 65 50 6c 75 73 20 4e 6f 72 64 20 43 45 33 20 35 47 " +
            "00 dc b7 2e c5 fe 4b 14 52 65 64 6d 69 20 4e 6f 74 65 20 39 20 50 72 6f 20 4d 61 78",
    )

    @Test
    fun decodesRealPages() {
        val p0 = Payloads.decodePairedPage(page0)
        assertEquals(4, p0.total)
        assertEquals(0, p0.offset)
        assertEquals(
            listOf(
                PairedDevice("C8:80:6D:41:02:AF", "RGL\u2019s Mac Mini", connected = false),
                // The phone BudDeck was running on (its Bluetooth address and name match).
                PairedDevice("B8:7E:39:38:7D:D2", "Abhinav", connected = true),
            ),
            p0.devices,
        )
        val p2 = Payloads.decodePairedPage(page2)
        assertEquals(2, p2.offset)
        assertEquals(listOf("OnePlus Nord CE3 5G", "Redmi Note 9 Pro Max"), p2.devices.map { it.name })
        assertEquals("DC:B7:2E:C5:FE:4B", p2.devices[1].address)
    }

    @Test
    fun encodesConnectWrite() {
        assertArrayEquals(
            hexBytes("01 ac c0 48 a4 1e dc"),
            Payloads.encodePairedDevice("AC:C0:48:A4:1E:DC", connect = true),
        )
    }

    @Test(expected = dev.buddeck.core.BudDeckException::class)
    fun truncatedNameIsAProtocolError() {
        Payloads.decodePairedPage(page0.copyOf(page0.size - 3))
    }
}
