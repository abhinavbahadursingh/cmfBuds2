package dev.buddeck.buds

import dev.buddeck.core.BassBoost
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.DebugLog
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.Ear
import dev.buddeck.core.EqBands
import dev.buddeck.core.EqPreset
import dev.buddeck.core.Gesture
import dev.buddeck.core.GestureAction
import dev.buddeck.core.GestureSlot
import dev.buddeck.protocol.Commands
import dev.buddeck.protocol.FakeBudsDevice
import dev.buddeck.protocol.Payloads
import dev.buddeck.protocol.hexBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M2 against the byte-level fake. */
class BudsM2Test {

    private fun repo(scope: CoroutineScope, device: FakeBudsDevice, backups: OriginalBackupStore = InMemoryBackupStore()) =
        BudsProtocolRepository(
            scope = scope,
            log = DebugLog(),
            backups = backups,
            openLink = { device.open(); Link(device, "Test CMF Buds 2a", "AA:BB:CC:DD:EE:FF") },
        )

    private suspend fun expectCode(code: BudDeckErrorCode, block: suspend () -> Unit) {
        try {
            block()
            fail("expected $code")
        } catch (e: BudDeckException) {
            assertEquals(code, e.code)
        }
    }

    private fun writes(device: FakeBudsDevice, command: Int) = device.received.count { it.command == command }

    @Test
    fun connectReadsSoundState() = runTest {
        val device = FakeBudsDevice()
        val state = repo(backgroundScope, device).connect()
        assertEquals(EqPreset.DIRAC, state.eqPreset)
        assertEquals(EqBands(6.0, 6.0, 6.0), state.customEq)
        assertEquals(BassBoost(false, 1), state.bassBoost)
        assertEquals(false, state.lowLag)
    }

    @Test
    fun eqPresetWrittenAndReadBack() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        assertEquals(EqPreset.ROCK, r.setEqPreset(EqPreset.ROCK))
        assertEquals(0x01, device.eqPresetCode)
        // Same value again: read only, no write.
        val before = writes(device, Commands.SET_EQ_PRESET)
        r.setEqPreset(EqPreset.ROCK)
        assertEquals(before, writes(device, Commands.SET_EQ_PRESET))
    }

    @Test
    fun eqPresetRejectedWhenNotApplied() = runTest {
        val device = FakeBudsDevice(ignoredWrites = mutableSetOf(Commands.SET_EQ_PRESET))
        val r = repo(backgroundScope, device)
        r.connect()
        expectCode(BudDeckErrorCode.WRITE_REJECTED) { r.setEqPreset(EqPreset.POP) }
        assertEquals(EqPreset.DIRAC, r.state.value.eqPreset)
    }

    @Test
    fun customEqKeepsBudsBytesAndSelectsCustom() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        val bands = EqBands(bass = 3.0, mid = -2.0, treble = 0.0)
        assertEquals(bands, r.setCustomEq(bands))
        assertEquals(44, device.customEqPayload.size)
        // preamp -3.0, bass id 00 +3, mid id 01 -2, treble id 02 0
        assertEquals(
            "03 000040c0 00 00004040 00000000 00000000 01 000000c0 00000000 00000000 02 00000000 00000000 00000000",
            device.customEqPayload.hexGroups(),
        )
        assertEquals(EqPreset.CUSTOM, r.state.value.eqPreset)
    }

    @Test
    fun customEqFlatPreampIsNegativeZero() {
        val raw = Payloads.encodeCustomEq(FakeBudsDevice().customEqPayload, EqBands.FLAT)
        assertEquals("00000080", raw.copyOfRange(1, 5).joinToString("") { "%02x".format(it) })
    }

    @Test
    fun customEqDecodesTheBriefTemplate() {
        val template = hexBytes(
            "03 00000000 01 00000000 00007544 c3f5283f 02 00000000 00c05a45 0000803f 00 00000000 00000c43 cdcc4c3f 000000000000000000",
        )
        assertEquals(EqBands.FLAT, Payloads.decodeCustomEq(template))
        val written = Payloads.encodeCustomEq(template, EqBands(bass = 6.0, mid = 1.0, treble = -6.0))
        assertEquals(EqBands(bass = 6.0, mid = 1.0, treble = -6.0), Payloads.decodeCustomEq(written))
        // Brief: gains at offsets 6 (mid), 19 (treble), 32 (bass); frequencies untouched.
        assertEquals(53, written.size)
        assertEquals(template.copyOfRange(10, 18).toList(), written.copyOfRange(10, 18).toList())
    }

    @Test
    fun bassAndLowLag() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        assertEquals(BassBoost(true, 3), r.setBassBoost(BassBoost(true, 3)))
        assertEquals("01 06", device.bassPayload.hexGroups())
        assertTrue(r.setLowLag(true))
        assertEquals("01 00", device.lowLagPayload.hexGroups())
        assertFalse(r.setLowLag(false))
        expectCode(BudDeckErrorCode.INVALID_ARGUMENT) { r.setBassBoost(BassBoost(true, 6)) }
    }

    @Test
    fun officialGestureWrittenAndReadBack() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        val slot = GestureSlot(Ear.LEFT, Gesture.DOUBLE_TAP, GestureAction.PLAY_PAUSE)
        assertEquals(slot, r.setGesture(slot))
        assertTrue(slot in r.state.value.gestures)
        // Brief vector layout: [01, ear, 01, gesture, action]
        assertEquals("01 02 01 02 02", device.received.last { it.command == Commands.SET_GESTURE }.payload.hexGroups())
    }

    @Test
    fun experimentalGestureNeedsSwitchAndRestoresOnReject() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        val slot = GestureSlot(Ear.RIGHT, Gesture.TRIPLE_TAP, GestureAction.VOLUME_UP)
        expectCode(BudDeckErrorCode.INVALID_ARGUMENT) { r.setGesture(slot) }
        assertEquals(0, writes(device, Commands.SET_GESTURE))

        r.setExperimentalGestures(true)
        assertEquals(slot, r.setGesture(slot))

        // Buds that ignore the write: the old value is written back.
        val stubborn = FakeBudsDevice(ignoredWrites = mutableSetOf(Commands.SET_GESTURE))
        val r2 = repo(backgroundScope, stubborn)
        r2.connect()
        r2.setExperimentalGestures(true)
        val old = r2.state.value.gestures.first { it.ear == Ear.RIGHT && it.gesture == Gesture.TRIPLE_TAP }
        expectCode(BudDeckErrorCode.WRITE_REJECTED) { r2.setGesture(slot) }
        assertEquals(2, writes(stubborn, Commands.SET_GESTURE))
        assertEquals(Payloads.encodeGesture(old).toList(), stubborn.received.last { it.command == Commands.SET_GESTURE }.payload.toList())
    }

    @Test
    fun copyAndResetGestures() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect() // saves the factory table as the original
        r.setGesture(GestureSlot(Ear.LEFT, Gesture.DOUBLE_TAP, GestureAction.PLAY_PAUSE))
        r.setGesture(GestureSlot(Ear.LEFT, Gesture.TAP_AND_HOLD, GestureAction.VOICE_ASSISTANT))

        val copied = r.copyGesturesToOtherEar(Ear.LEFT)
        assertTrue(GestureSlot(Ear.RIGHT, Gesture.DOUBLE_TAP, GestureAction.PLAY_PAUSE) in copied)
        assertTrue(GestureSlot(Ear.RIGHT, Gesture.TAP_AND_HOLD, GestureAction.VOICE_ASSISTANT) in copied)

        val before = writes(device, Commands.SET_GESTURE)
        assertEquals(DefaultModes.FACTORY_GESTURES.toSet(), r.resetGestures().toSet())
        assertEquals(before + 4, writes(device, Commands.SET_GESTURE)) // only the 4 changed slots
    }

    @Test
    fun restoreOriginalEq() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        r.setCustomEq(EqBands(1.0, 2.0, 3.0))
        val state = r.restoreOriginalEq()
        assertEquals(EqPreset.DIRAC, state.eqPreset)
        assertEquals(EqBands(6.0, 6.0, 6.0), state.customEq)
    }

    @Test
    fun dualConnectionReadWriteAndUnknownLayout() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        assertEquals(false, r.connect().dualConnection)
        assertTrue(r.setDualConnection(true))
        assertEquals(0x01, device.dualConnection)
        // Unknown reply: no write happens.
        device.dualConnection = 0x07
        val writes = writes(device, Commands.SET_DUAL_CONNECTION)
        expectCode(BudDeckErrorCode.PROTOCOL_ERROR) { r.setDualConnection(false) }
        assertEquals(writes, writes(device, Commands.SET_DUAL_CONNECTION))
    }

    @Test
    fun pairedDevicesAcrossPagesAndConnect() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        val state = r.connect()
        assertEquals(listOf("Phone", "Laptop", "Tablet"), state.pairedDevices.map { it.name })
        val after = r.setPairedDeviceConnected("AC:C0:48:A4:1E:DC", true)
        assertTrue(after.first { it.name == "Tablet" }.connected)
        assertEquals(0x11, device.paired[2].first)
        // The only connected device is the link itself: refused, nothing sent.
        val r2 = repo(backgroundScope, FakeBudsDevice())
        r2.connect()
        expectCode(BudDeckErrorCode.INVALID_ARGUMENT) { r2.setPairedDeviceConnected("B8:7E:39:38:7D:D2", false) }
        expectCode(BudDeckErrorCode.NOT_FOUND) { r2.setPairedDeviceConnected("00:00:00:00:00:00", true) }
    }

    @Test
    fun findBudsSendsRingFrames() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        r.findBuds(Ear.LEFT, true)
        r.findBuds(Ear.LEFT, false)
        assertEquals(listOf(0x02 to true, 0x02 to false), device.rings)
    }

    private fun ByteArray.hexGroups(): String {
        if (size != 44) return joinToString(" ") { "%02x".format(it) }
        val h = joinToString("") { "%02x".format(it) }
        // count | preamp | 3 x (id gain freq q)
        val parts = mutableListOf(h.substring(0, 2), h.substring(2, 10))
        var i = 10
        repeat(3) {
            parts += h.substring(i, i + 2); parts += h.substring(i + 2, i + 10)
            parts += h.substring(i + 10, i + 18); parts += h.substring(i + 18, i + 26); i += 26
        }
        return parts.joinToString(" ")
    }
}
