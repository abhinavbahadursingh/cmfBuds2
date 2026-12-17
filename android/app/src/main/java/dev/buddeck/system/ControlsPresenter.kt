package dev.buddeck.system

import dev.buddeck.core.Battery
import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.BudState
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.Mode
import dev.buddeck.core.NoiseMode

// Pure Kotlin (no android.* imports): what the tiles, widget and notification show for a
// given BudState. The Android classes in this folder only copy these models onto the screen.
// Owner: system controls.

enum class TileStatus { ACTIVE, INACTIVE, UNAVAILABLE }

data class TileModel(val label: String, val subtitle: String, val status: TileStatus)

/** What tapping a tile or the disconnected widget does. */
enum class TapAction {
    /** Buds connected: run the control. */
    CONTROL,

    /** Link is down but could come back: try to connect. */
    CONNECT,

    /** Something only the app can fix (Bluetooth off, not paired, permission). */
    OPEN_APP,

    /** Busy connecting: ignore taps. */
    NONE,
}

data class NoiseButton(val mode: NoiseMode, val label: String, val selected: Boolean)

data class WidgetModel(
    val title: String,
    val battery: String,
    /** Empty when the buds are not connected or the noise mode is not read yet. */
    val noiseButtons: List<NoiseButton>,
    /** Shown instead of the buttons when not connected; empty when connected. */
    val hint: String,
    val tapAction: TapAction,
)

object ControlsPresenter {

    const val NOISE_TILE_LABEL = "Noise mode"
    const val LOW_LAG_TILE_LABEL = "Low lag"
    const val MODE_TILE_LABEL = "Buds mode"

    fun noiseLabel(mode: NoiseMode?): String = when (mode) {
        NoiseMode.OFF -> "Off"
        NoiseMode.ANC -> "Noise cancelling"
        NoiseMode.TRANSPARENCY -> "Transparency"
        null -> "Unknown"
    }

    /** Fits a narrow widget or notification button. */
    fun shortNoiseLabel(mode: NoiseMode): String = when (mode) {
        NoiseMode.OFF -> "Off"
        NoiseMode.ANC -> "ANC"
        NoiseMode.TRANSPARENCY -> "Transparency"
    }

    fun connectionLabel(state: BudState): String = when (state.connection) {
        ConnectionStatus.CONNECTED -> "Connected"
        ConnectionStatus.CONNECTING -> "Connecting…"
        ConnectionStatus.DISCONNECTED -> "Disconnected"
        ConnectionStatus.SOCKET_BUSY -> "Busy: close Nothing X"
        ConnectionStatus.BLUETOOTH_OFF -> "Bluetooth is off"
        ConnectionStatus.NOT_BONDED -> "Buds not paired"
        ConnectionStatus.PERMISSION_MISSING -> "Permission needed"
    }

    fun tapAction(state: BudState): TapAction = when (state.connection) {
        ConnectionStatus.CONNECTED -> TapAction.CONTROL
        ConnectionStatus.DISCONNECTED, ConnectionStatus.SOCKET_BUSY -> TapAction.CONNECT
        ConnectionStatus.BLUETOOTH_OFF, ConnectionStatus.NOT_BONDED, ConnectionStatus.PERMISSION_MISSING ->
            TapAction.OPEN_APP
        ConnectionStatus.CONNECTING -> TapAction.NONE
    }

    /** "L 80% · R 82%+ · Case 60%". A "+" marks charging. Missing values are left out. */
    fun batteryLine(battery: Battery): String {
        val parts = listOfNotNull(
            battery.left?.let { "L ${level(it)}" },
            battery.right?.let { "R ${level(it)}" },
            battery.case?.let { "Case ${level(it)}" },
        )
        return if (parts.isEmpty()) "Battery unknown" else parts.joinToString(" · ")
    }

    private fun level(level: BatteryLevel) = "${level.percent}%" + if (level.charging) "+" else ""

    // ------------------------------------------------------------------ tiles

    /** Taps are only delivered to non-UNAVAILABLE tiles, so states that can connect stay INACTIVE. */
    private fun disconnectedTile(label: String, state: BudState) = TileModel(
        label = label,
        subtitle = connectionLabel(state),
        status = if (tapAction(state) == TapAction.NONE) TileStatus.UNAVAILABLE else TileStatus.INACTIVE,
    )

    fun noiseTile(state: BudState): TileModel {
        if (!state.isConnected) return disconnectedTile(NOISE_TILE_LABEL, state)
        val mode = state.noiseMode
            ?: return TileModel(NOISE_TILE_LABEL, "Reading…", TileStatus.UNAVAILABLE)
        val status = if (mode == NoiseMode.OFF) TileStatus.INACTIVE else TileStatus.ACTIVE
        return TileModel(NOISE_TILE_LABEL, noiseLabel(mode), status)
    }

    fun lowLagTile(state: BudState): TileModel {
        if (!state.isConnected) return disconnectedTile(LOW_LAG_TILE_LABEL, state)
        return when (state.lowLag) {
            true -> TileModel(LOW_LAG_TILE_LABEL, "On", TileStatus.ACTIVE)
            false -> TileModel(LOW_LAG_TILE_LABEL, "Off", TileStatus.INACTIVE)
            null -> TileModel(LOW_LAG_TILE_LABEL, "Reading…", TileStatus.UNAVAILABLE)
        }
    }

    /** [modes] is null when saved modes are not available (M4 store not built yet). */
    fun modeTile(state: BudState, modes: List<Mode>?): TileModel {
        if (modes == null) return TileModel(MODE_TILE_LABEL, "Modes not available yet", TileStatus.UNAVAILABLE)
        if (!state.isConnected) return disconnectedTile(MODE_TILE_LABEL, state)
        if (modes.isEmpty()) return TileModel(MODE_TILE_LABEL, "No saved modes", TileStatus.UNAVAILABLE)
        val active = modes.firstOrNull { it.id == state.activeModeId }
            ?: return TileModel(MODE_TILE_LABEL, "Choose a mode", TileStatus.INACTIVE)
        return TileModel(active.name, "Buds mode", TileStatus.ACTIVE)
    }

    /** Lines for the mode picker, the active one marked. */
    fun modeChoices(state: BudState, modes: List<Mode>): List<String> =
        modes.map { if (it.id == state.activeModeId) "✓ ${it.name}" else it.name }

    // ------------------------------------------------------------------ widget and notification

    fun noiseButtons(state: BudState): List<NoiseButton> {
        if (!state.isConnected) return emptyList()
        val current = state.noiseMode ?: return emptyList()
        return NoiseMode.entries.map { NoiseButton(it, shortNoiseLabel(it), selected = it == current) }
    }

    fun widget(state: BudState): WidgetModel {
        val action = tapAction(state)
        val connected = state.isConnected
        return WidgetModel(
            title = if (connected) state.deviceName ?: "Buds" else connectionLabel(state),
            battery = if (connected) batteryLine(state.battery) else "",
            noiseButtons = noiseButtons(state),
            hint = when {
                connected -> ""
                action == TapAction.CONNECT -> "Tap to connect"
                action == TapAction.OPEN_APP -> "Tap to open the app"
                else -> ""
            },
            tapAction = action,
        )
    }

    /** Notification action label: the selected mode is marked because actions have no toggle state. */
    fun notificationLabel(button: NoiseButton): String =
        if (button.selected) "● ${button.label}" else button.label
}
