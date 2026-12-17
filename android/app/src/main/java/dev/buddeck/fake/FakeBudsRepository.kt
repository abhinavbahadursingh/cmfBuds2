package dev.buddeck.fake

import dev.buddeck.core.AncLevel
import dev.buddeck.core.BassBoost
import dev.buddeck.core.Battery
import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.BudState
import dev.buddeck.core.BudsRepository
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.DebugLog
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.Ear
import dev.buddeck.core.EqBands
import dev.buddeck.core.EqPreset
import dev.buddeck.core.GestureSlot
import dev.buddeck.core.NoiseMode
import dev.buddeck.core.PairedDevice
import dev.buddeck.core.TransportMode
import dev.buddeck.protocol.Payloads
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Complete in-memory buds for the emulator and for tests of everything above the protocol.
 * Implements every milestone so screens can be built before the real feature exists.
 * Behaves like the real contract: validates input, needs a connection, enforces the official
 * gesture table unless experimental is on, and returns the read-back value.
 */
class FakeBudsRepository(
    private val log: DebugLog? = null,
    /** Simulated round trip per write. 0 in unit tests. */
    private val latencyMs: Long = 120,
) : BudsRepository {

    private val originalGestures = DefaultModes.FACTORY_GESTURES
    private val originalPreset = EqPreset.DIRAC
    private val originalCurve = EqBands.FLAT

    private val connectedState = BudState(
        connection = ConnectionStatus.CONNECTED,
        transport = TransportMode.FAKE,
        deviceName = "Fake CMF Buds 2a",
        deviceAddress = "00:11:22:33:44:55",
        modelId = Payloads.MODEL_ID_2A,
        firmwareVersion = "1.0.1.42-fake",
        battery = Battery(BatteryLevel(80, false), BatteryLevel(82, false), BatteryLevel(60, true)),
        noiseMode = NoiseMode.ANC,
        ancLevel = AncLevel.STRONG,
        eqPreset = originalPreset,
        customEq = originalCurve,
        bassBoost = BassBoost(enabled = false, level = 1),
        lowLag = false,
        gestures = originalGestures,
        dualConnection = true,
        pairedDevices = listOf(
            PairedDevice("00:11:22:33:44:66", "This phone", connected = true),
            PairedDevice("00:11:22:33:44:77", "Laptop", connected = false),
        ),
        hasOriginalBackup = true,
    )

    private val _state = MutableStateFlow(BudState(transport = TransportMode.FAKE))
    override val state: StateFlow<BudState> = _state.asStateFlow()

    /** Test hook: next write fails with this code. */
    var failNextWrite: BudDeckErrorCode? = null

    private suspend fun roundTrip(what: String) {
        if (latencyMs > 0) delay(latencyMs)
        if (!_state.value.isConnected) throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Not connected (fake)")
        failNextWrite?.let {
            failNextWrite = null
            throw BudDeckException(it, "Simulated failure: $what")
        }
        log?.info("fake: $what")
    }

    private inline fun <T> write(what: String, crossinline change: (BudState) -> BudState, read: (BudState) -> T): T {
        _state.update(change)
        return read(_state.value)
    }

    override suspend fun connect(): BudState {
        if (_state.value.isConnected) return _state.value
        _state.update { it.copy(connection = ConnectionStatus.CONNECTING) }
        if (latencyMs > 0) delay(latencyMs * 3)
        val keep = _state.value
        _state.value = connectedState.copy(
            noiseMode = keep.noiseMode ?: connectedState.noiseMode,
            ancLevel = if (keep.noiseMode == null) connectedState.ancLevel else keep.ancLevel,
            eqPreset = keep.eqPreset ?: connectedState.eqPreset,
            customEq = keep.customEq ?: connectedState.customEq,
            bassBoost = keep.bassBoost ?: connectedState.bassBoost,
            lowLag = keep.lowLag ?: connectedState.lowLag,
            gestures = keep.gestures.ifEmpty { connectedState.gestures },
            experimentalGestures = keep.experimentalGestures,
        )
        log?.info("fake: connected")
        return _state.value
    }

    override suspend fun disconnect() {
        // Keep settings like real buds do; only the link goes away.
        _state.update { it.copy(connection = ConnectionStatus.DISCONNECTED) }
        log?.info("fake: disconnected")
    }

    private var lastAncLevel = AncLevel.STRONG

    override suspend fun setNoiseMode(mode: NoiseMode): NoiseMode {
        roundTrip("noise ${mode.wire}")
        val level = if (mode == NoiseMode.ANC) lastAncLevel else null
        return write("noise", { it.copy(noiseMode = mode, ancLevel = level) }) { it.noiseMode!! }
    }

    override suspend fun setAncLevel(level: AncLevel): AncLevel {
        roundTrip("ANC ${level.wire}")
        lastAncLevel = level
        return write("anc", { it.copy(noiseMode = NoiseMode.ANC, ancLevel = level) }) { it.ancLevel!! }
    }

    override suspend fun refreshBattery(): Battery {
        roundTrip("battery")
        return _state.value.battery
    }

    override suspend fun setEqPreset(preset: EqPreset): EqPreset {
        roundTrip("EQ preset ${preset.wire}")
        return write("eq", { it.copy(eqPreset = preset) }) { it.eqPreset!! }
    }

    override suspend fun setCustomEq(bands: EqBands): EqBands {
        bands.validate()
        roundTrip("custom EQ $bands")
        return write("curve", { it.copy(customEq = bands, eqPreset = EqPreset.CUSTOM) }) { it.customEq!! }
    }

    override suspend fun setBassBoost(bassBoost: BassBoost): BassBoost {
        bassBoost.validate()
        roundTrip("bass $bassBoost")
        return write("bass", { it.copy(bassBoost = bassBoost) }) { it.bassBoost!! }
    }

    override suspend fun setLowLag(enabled: Boolean): Boolean {
        roundTrip("low lag $enabled")
        return write("lowLag", { it.copy(lowLag = enabled) }) { it.lowLag!! }
    }

    override suspend fun restoreOriginalEq(): BudState {
        roundTrip("restore EQ")
        _state.update { it.copy(eqPreset = originalPreset, customEq = originalCurve) }
        return _state.value
    }

    override suspend fun setGesture(slot: GestureSlot): GestureSlot {
        val official = Payloads.OFFICIAL_ACTIONS.getValue(slot.gesture)
        if (slot.action !in official && !_state.value.experimentalGestures) {
            throw BudDeckException(
                BudDeckErrorCode.INVALID_ARGUMENT,
                "${slot.action.wire} is not offered on ${slot.gesture.wire}; turn on Experimental",
            )
        }
        roundTrip("gesture $slot")
        _state.update { s -> s.copy(gestures = s.gestures.replace(slot)) }
        return slot
    }

    override suspend fun copyGesturesToOtherEar(from: Ear): List<GestureSlot> {
        roundTrip("copy gestures from ${from.wire}")
        _state.update { s ->
            val copies = s.gestures.filter { it.ear == from }.map { it.copy(ear = from.other) }
            s.copy(gestures = copies.fold(s.gestures) { acc, slot -> acc.replace(slot) })
        }
        return _state.value.gestures
    }

    override suspend fun resetGestures(): List<GestureSlot> {
        roundTrip("reset gestures")
        _state.update { it.copy(gestures = originalGestures) }
        return _state.value.gestures
    }

    override suspend fun setExperimentalGestures(enabled: Boolean): Boolean {
        _state.update { it.copy(experimentalGestures = enabled) }
        return enabled
    }

    override suspend fun setDualConnection(enabled: Boolean): Boolean {
        roundTrip("dual connection $enabled")
        return write("dual", { it.copy(dualConnection = enabled) }) { it.dualConnection!! }
    }

    override suspend fun refreshPairedDevices(): List<PairedDevice> {
        roundTrip("paired devices")
        return _state.value.pairedDevices
    }

    override suspend fun setPairedDeviceConnected(address: String, connected: Boolean): List<PairedDevice> {
        if (_state.value.pairedDevices.none { it.address == address }) {
            throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "No paired device $address")
        }
        roundTrip("paired device $address -> $connected")
        _state.update { s ->
            s.copy(pairedDevices = s.pairedDevices.map { if (it.address == address) it.copy(connected = connected) else it })
        }
        return _state.value.pairedDevices
    }

    override suspend fun findBuds(ear: Ear, ring: Boolean) {
        roundTrip("find ${ear.wire} ring=$ring")
    }

    override suspend fun refreshFirmwareVersion(): String {
        roundTrip("firmware")
        return _state.value.firmwareVersion!!
    }

    /** Test/demo hook: simulate a battery event from the buds. */
    fun simulateBattery(battery: Battery) = _state.update { it.copy(battery = battery) }

    private fun List<GestureSlot>.replace(slot: GestureSlot): List<GestureSlot> =
        map { if (it.ear == slot.ear && it.gesture == slot.gesture) slot else it }
}
