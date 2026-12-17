package dev.buddeck.system

import dev.buddeck.core.Battery
import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.BudState
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.NoiseMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlsPresenterTest {

    private val connected = BudState(
        connection = ConnectionStatus.CONNECTED,
        deviceName = "My Buds",
        battery = Battery(BatteryLevel(80, false), BatteryLevel(82, true), BatteryLevel(60, false)),
        noiseMode = NoiseMode.ANC,
        lowLag = false,
    )

    @Test
    fun batteryLineMarksChargingAndSkipsMissing() {
        assertEquals("L 80% · R 82%+ · Case 60%", ControlsPresenter.batteryLine(connected.battery))
        assertEquals("R 5%", ControlsPresenter.batteryLine(Battery(right = BatteryLevel(5, false))))
        assertEquals("Battery unknown", ControlsPresenter.batteryLine(Battery()))
    }

    @Test
    fun tapActionPerConnectionStatus() {
        val expected = mapOf(
            ConnectionStatus.CONNECTED to TapAction.CONTROL,
            ConnectionStatus.DISCONNECTED to TapAction.CONNECT,
            ConnectionStatus.SOCKET_BUSY to TapAction.CONNECT,
            ConnectionStatus.CONNECTING to TapAction.NONE,
            ConnectionStatus.BLUETOOTH_OFF to TapAction.OPEN_APP,
            ConnectionStatus.NOT_BONDED to TapAction.OPEN_APP,
            ConnectionStatus.PERMISSION_MISSING to TapAction.OPEN_APP,
        )
        assertEquals(ConnectionStatus.entries.toSet(), expected.keys)
        expected.forEach { (status, action) ->
            assertEquals(status.name, action, ControlsPresenter.tapAction(BudState(connection = status)))
        }
    }

    @Test
    fun noiseTile() {
        assertEquals(
            TileModel("Noise mode", "Noise cancelling", TileStatus.ACTIVE),
            ControlsPresenter.noiseTile(connected),
        )
        assertEquals(TileStatus.ACTIVE, ControlsPresenter.noiseTile(connected.copy(noiseMode = NoiseMode.TRANSPARENCY)).status)
        assertEquals(TileStatus.INACTIVE, ControlsPresenter.noiseTile(connected.copy(noiseMode = NoiseMode.OFF)).status)
        assertEquals(TileStatus.UNAVAILABLE, ControlsPresenter.noiseTile(connected.copy(noiseMode = null)).status)
        // Disconnected tiles stay tappable (tap connects), except while connecting.
        assertEquals(
            TileModel("Noise mode", "Disconnected", TileStatus.INACTIVE),
            ControlsPresenter.noiseTile(BudState()),
        )
        assertEquals(
            TileStatus.UNAVAILABLE,
            ControlsPresenter.noiseTile(BudState(connection = ConnectionStatus.CONNECTING)).status,
        )
    }

    @Test
    fun lowLagTile() {
        assertEquals(TileModel("Low lag", "Off", TileStatus.INACTIVE), ControlsPresenter.lowLagTile(connected))
        assertEquals(TileModel("Low lag", "On", TileStatus.ACTIVE), ControlsPresenter.lowLagTile(connected.copy(lowLag = true)))
        assertEquals(TileStatus.UNAVAILABLE, ControlsPresenter.lowLagTile(connected.copy(lowLag = null)).status)
    }

    @Test
    fun modeTile() {
        val modes = DefaultModes.exampleModes()
        assertEquals(
            TileModel("Buds mode", "Modes not available yet", TileStatus.UNAVAILABLE),
            ControlsPresenter.modeTile(connected, null),
        )
        assertEquals(TileStatus.UNAVAILABLE, ControlsPresenter.modeTile(connected, emptyList()).status)
        assertEquals(
            TileModel("Buds mode", "Choose a mode", TileStatus.INACTIVE),
            ControlsPresenter.modeTile(connected, modes),
        )
        val gaming = modes.first { it.id == "example-gaming" }
        assertEquals(
            TileModel(gaming.name, "Buds mode", TileStatus.ACTIVE),
            ControlsPresenter.modeTile(connected.copy(activeModeId = gaming.id), modes),
        )
        val choices = ControlsPresenter.modeChoices(connected.copy(activeModeId = gaming.id), modes)
        assertEquals(modes.size, choices.size)
        assertEquals(1, choices.count { it.startsWith("✓ ") })
        assertTrue(choices.contains("✓ ${gaming.name}"))
    }

    @Test
    fun widgetConnectedShowsBatteryAndThreeNoiseButtons() {
        val w = ControlsPresenter.widget(connected)
        assertEquals("My Buds", w.title)
        assertEquals("L 80% · R 82%+ · Case 60%", w.battery)
        assertEquals(listOf(NoiseMode.OFF, NoiseMode.ANC, NoiseMode.TRANSPARENCY), w.noiseButtons.map { it.mode })
        assertEquals(listOf(NoiseMode.ANC), w.noiseButtons.filter { it.selected }.map { it.mode })
        assertEquals("", w.hint)
        assertEquals(TapAction.CONTROL, w.tapAction)
    }

    @Test
    fun widgetDisconnectedShowsHintAndNoButtons() {
        val w = ControlsPresenter.widget(BudState())
        assertEquals("Disconnected", w.title)
        assertEquals("", w.battery)
        assertTrue(w.noiseButtons.isEmpty())
        assertEquals("Tap to connect", w.hint)
        assertEquals(TapAction.CONNECT, w.tapAction)
        assertEquals("Tap to open the app", ControlsPresenter.widget(BudState(connection = ConnectionStatus.BLUETOOTH_OFF)).hint)
    }

    @Test
    fun notificationMarksSelectedButton() {
        val labels = ControlsPresenter.noiseButtons(connected).map { ControlsPresenter.notificationLabel(it) }
        assertEquals(listOf("Off", "● ANC", "Transparency"), labels)
        assertTrue(ControlsPresenter.noiseButtons(connected.copy(noiseMode = null)).isEmpty())
    }
}
