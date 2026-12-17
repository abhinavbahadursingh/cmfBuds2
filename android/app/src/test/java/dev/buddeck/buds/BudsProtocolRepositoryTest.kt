package dev.buddeck.buds

import dev.buddeck.core.AncLevel
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.DebugLog
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.NoiseMode
import dev.buddeck.protocol.Commands
import dev.buddeck.protocol.FakeBudsDevice
import dev.buddeck.protocol.hexBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BudsProtocolRepositoryTest {

    private fun repo(scope: CoroutineScope, device: FakeBudsDevice, backups: OriginalBackupStore = InMemoryBackupStore()) =
        BudsProtocolRepository(
            scope = scope,
            log = DebugLog(),
            backups = backups,
            openLink = { device.open(); Link(device, "Test CMF Buds 2a", "AA:BB:CC:DD:EE:FF") },
        )

    @Test
    fun connectHandshakesAndReadsState() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        val state = r.connect()
        assertEquals(ConnectionStatus.CONNECTED, state.connection)
        assertEquals("B185", state.modelId)
        assertEquals(80, state.battery.left?.percent)
        assertEquals(true, state.battery.right?.charging)
        assertEquals(NoiseMode.OFF, state.noiseMode)
        assertEquals(DefaultModes.FACTORY_GESTURES, state.gestures)
        assertEquals("1.0.1.42", state.firmwareVersion)
        // Session start order from the brief, every frame with CRC.
        assertEquals(listOf(Commands.GET_PROTOCOL, Commands.ACTIVATE, Commands.GET_MODEL), device.received.take(3).map { it.command })
        assertTrue(device.received.all { it.hasCrc })
    }

    @Test
    fun noModelReplyFallsBackToName() = runTest {
        val device = FakeBudsDevice(answersModel = false)
        val state = repo(backgroundScope, device).connect()
        assertEquals(ConnectionStatus.CONNECTED, state.connection)
        assertNull(state.modelId)
    }

    @Test
    fun setNoiseModeReturnsReadBack() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        assertEquals(NoiseMode.ANC, r.setNoiseMode(NoiseMode.ANC))
        assertEquals(NoiseMode.ANC, r.state.value.noiseMode)
        val last = device.received.takeLast(2)
        assertEquals(listOf(Commands.SET_NOISE, Commands.GET_NOISE), last.map { it.command })
    }

    @Test
    fun onlyStrongAncIsSupported() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        assertEquals(AncLevel.STRONG, r.setAncLevel(AncLevel.STRONG))
        assertEquals(0x01, device.noiseCode)
        val writes = device.received.size
        try {
            r.setAncLevel(AncLevel.LIGHT)
            fail("expected UNSUPPORTED")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.UNSUPPORTED, e.code)
        }
        assertEquals(writes, device.received.size) // nothing sent
        // Buds left at 04 by another app: plain ANC still writes the real ANC code.
        device.noiseCode = 0x04
        r.setNoiseMode(NoiseMode.ANC)
        assertEquals(0x01, device.noiseCode)
    }

    @Test
    fun writeRejectedWhenReadBackDiffers() = runTest {
        val device = FakeBudsDevice(ignoredWrites = mutableSetOf(Commands.SET_NOISE))
        val r = repo(backgroundScope, device)
        r.connect()
        try {
            r.setNoiseMode(NoiseMode.ANC)
            fail("expected WRITE_REJECTED")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.WRITE_REJECTED, e.code)
        }
        assertEquals(NoiseMode.OFF, r.state.value.noiseMode)
    }

    @Test
    fun repliesSplitIntoChunksStillWork() = runTest {
        val device = FakeBudsDevice(chunkSize = 3)
        val r = repo(backgroundScope, device)
        assertEquals(ConnectionStatus.CONNECTED, r.connect().connection)
        assertEquals(NoiseMode.TRANSPARENCY, r.setNoiseMode(NoiseMode.TRANSPARENCY))
    }

    @Test
    fun batteryEventUpdatesState() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        device.sendEvent(Commands.EVT_BATTERY, hexBytes("02 02 14 03 15"))
        testScheduler.runCurrent()
        assertEquals(20, r.state.value.battery.left?.percent)
        assertEquals(21, r.state.value.battery.right?.percent)
    }

    @Test
    fun originalBackupSavedOnlyOnFirstConnect() = runTest {
        val backups = InMemoryBackupStore()
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device, backups)
        r.connect()
        val first = backups.load("AA:BB:CC:DD:EE:FF")!!
        assertEquals("08 02 01 02 09 02 01 03 08 02 01 07 16 02 01 09 01 03 01 02 09 03 01 03 08 03 01 07 16 03 01 09 01", first.gestures)
        assertTrue(r.state.value.hasOriginalBackup)
        r.disconnect()

        val device2 = FakeBudsDevice().apply { gestureTable = hexBytes("01 02 01 02 02") }
        val r2 = repo(backgroundScope, device2, backups)
        r2.connect()
        assertEquals(first, backups.load("AA:BB:CC:DD:EE:FF"))
        assertTrue(device2.received.none { it.command == Commands.GET_CUSTOM_EQ })
    }

    @Test
    fun timeoutWhenNoReply() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        device.silent += Commands.GET_BATTERY
        try {
            r.refreshBattery()
            fail("expected timeout")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.TIMEOUT, e.code)
        }
    }

    @Test
    fun notConnectedBeforeConnect() = runTest {
        val r = repo(backgroundScope, FakeBudsDevice())
        try {
            r.setNoiseMode(NoiseMode.ANC)
            fail("expected NOT_CONNECTED")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.NOT_CONNECTED, e.code)
        }
    }

    @Test
    fun connectFailureSetsStatus() = runTest {
        val r = BudsProtocolRepository(
            scope = backgroundScope,
            log = DebugLog(),
            backups = InMemoryBackupStore(),
            openLink = { throw BudDeckException(BudDeckErrorCode.SOCKET_BUSY, "busy") },
        )
        try {
            r.connect()
            fail("expected SOCKET_BUSY")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.SOCKET_BUSY, e.code)
        }
        assertEquals(ConnectionStatus.SOCKET_BUSY, r.state.value.connection)
    }

    @Test
    fun disconnectFromDeviceSideUpdatesState() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        device.close()
        testScheduler.runCurrent()
        assertEquals(ConnectionStatus.DISCONNECTED, r.state.value.connection)
    }

    @Test
    fun sequenceWrapsAfter250() = runTest {
        val device = FakeBudsDevice()
        val r = repo(backgroundScope, device)
        r.connect()
        repeat(260) { r.refreshBattery() }
        val seqs = device.received.map { it.sequence }
        assertTrue(seqs.all { it in 1..250 })
        assertTrue(seqs.contains(250))
    }
}
