package dev.buddeck.buds

import dev.buddeck.core.AncLevel
import dev.buddeck.core.BassBoost
import dev.buddeck.core.Battery
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.BudState
import dev.buddeck.core.BudsRepository
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.DebugLog
import dev.buddeck.core.Ear
import dev.buddeck.core.EqBands
import dev.buddeck.core.EqPreset
import dev.buddeck.core.GestureSlot
import dev.buddeck.core.NoiseMode
import dev.buddeck.core.PairedDevice
import dev.buddeck.core.TransportMode
import dev.buddeck.core.notImplemented
import dev.buddeck.protocol.Commands
import dev.buddeck.protocol.Frame
import dev.buddeck.protocol.Payloads
import dev.buddeck.protocol.Session
import dev.buddeck.protocol.Transport
import dev.buddeck.protocol.hex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An opened byte pipe plus what we know about the device behind it. */
class Link(val transport: Transport, val deviceName: String, val deviceAddress: String)

/**
 * The real buds, over any [Transport]. Pure Kotlin so it runs in unit tests against
 * [dev.buddeck.protocol.FakeBudsDevice]. The Android side only supplies [openLink].
 *
 * Owner: buds features. M1 is built; M2 methods throw NOT_IMPLEMENTED.
 */
class BudsProtocolRepository(
    private val scope: CoroutineScope,
    private val log: DebugLog,
    private val backups: OriginalBackupStore,
    /** Finds the buds and opens the socket. Throws BudDeckException with a specific code. */
    private val openLink: suspend () -> Link,
    private val timeoutMs: Long = Session.DEFAULT_TIMEOUT_MS,
) : BudsRepository {

    private val _state = MutableStateFlow(BudState(transport = TransportMode.REAL))
    override val state: StateFlow<BudState> = _state.asStateFlow()

    private val connectMutex = Mutex()
    private var session: Session? = null

    // ------------------------------------------------------------ connection (M1)

    override suspend fun connect(): BudState = connectMutex.withLock {
        session?.takeIf { it.isOpen }?.let { return state.value }
        _state.update { it.copy(connection = ConnectionStatus.CONNECTING) }
        log.info("Connecting")
        try {
            val link = openLink()
            val s = Session(
                transport = link.transport,
                scope = scope,
                log = log,
                timeoutMs = timeoutMs,
                onUnsolicited = ::onUnsolicited,
                onClosed = ::onClosed,
            )
            session = s
            s.start()
            _state.update { it.copy(deviceName = link.deviceName, deviceAddress = link.deviceAddress) }
            handshake(s)
            readInitialState(s, link.deviceAddress)
            _state.update { it.copy(connection = ConnectionStatus.CONNECTED) }
            log.info("Connected to ${link.deviceName}")
            state.value
        } catch (e: CancellationException) {
            session?.close()
            session = null
            _state.update { disconnected(it) }
            throw e
        } catch (e: Exception) {
            val error = e as? BudDeckException
                ?: BudDeckException(BudDeckErrorCode.IO_ERROR, "Connect failed: ${e.message ?: e}", e)
            session?.close()
            session = null
            log.error("Connect failed: ${error.code} ${error.message}")
            _state.update { it.copy(connection = statusFor(error.code)) }
            throw error
        }
    }

    override suspend fun disconnect() {
        session?.close()
        session = null
        _state.update { disconnected(it) }
    }

    private suspend fun handshake(s: Session) {
        // Some firmware sends no reply to these two; the reference clients don't wait for one.
        optional("protocol reply (C001)") { s.request(Commands.GET_PROTOCOL) }
        optional("activate reply (F001)") { s.request(Commands.ACTIVATE) }
        val modelId = try {
            Payloads.decodeModelId(s.request(Commands.GET_MODEL, timeout = MODEL_TIMEOUT_MS).payload)
        } catch (e: BudDeckException) {
            log.info("No model reply (${e.code}); going by device name")
            null
        }
        if (modelId != null && modelId != Payloads.MODEL_ID_2A) {
            log.info("Model $modelId is not B185 (CMF Buds 2a); continuing carefully")
        }
        _state.update { it.copy(modelId = modelId) }
    }

    private suspend fun readInitialState(s: Session, address: String) {
        val battery = Payloads.decodeBattery(s.request(Commands.GET_BATTERY).payload)
        // Don't fail the connection over a noise layout we can't read yet; show it as unknown.
        val noiseRaw = s.request(Commands.GET_NOISE).payload
        val noise = runCatching { Payloads.decodeNoiseReading(noiseRaw) }.getOrNull()
        if (noise == null) log.error("Unknown noise reply layout [${noiseRaw.hex()}]")
        noise?.ancLevel?.let { lastAncLevel = it }
        _state.update { it.copy(battery = battery, noiseMode = noise?.mode, ancLevel = noise?.ancLevel) }

        val firmware = optional("firmware") { Payloads.decodeFirmware(s.request(Commands.GET_FIRMWARE).payload) }
        val gesturesRaw = optional("gestures") { s.request(Commands.GET_GESTURES).payload }
        val gestures = gesturesRaw?.let { optional("gesture table") { Payloads.decodeGestures(it) } }.orEmpty()
        _state.update { it.copy(firmwareVersion = firmware, gestures = gestures) }

        saveOriginalBackupOnce(s, address, gesturesRaw)
    }

    /** Brief: save the original gesture table and EQ on first connect so Reset can restore them. */
    private suspend fun saveOriginalBackupOnce(s: Session, address: String, gesturesRaw: ByteArray?) {
        if (backups.load(address) != null) {
            _state.update { it.copy(hasOriginalBackup = true) }
            return
        }
        if (gesturesRaw == null) {
            log.error("Original gestures not read; backup postponed to next connect")
            return
        }
        // EQ read: the reference requests C01F but handles 4050. Try C050 first, log both.
        val eqPreset = optional("EQ preset C050") { s.request(Commands.GET_EQ_PRESET).payload }
            ?: optional("EQ preset C01F") { s.request(Commands.GET_EQ_PRESET_ALT).payload }
        val customEq = optional("custom EQ C044") { s.request(Commands.GET_CUSTOM_EQ).payload }
        backups.save(
            address,
            OriginalBackup(gestures = gesturesRaw.hex(), eqPreset = eqPreset?.hex(), customEq = customEq?.hex()),
        )
        log.info("Saved original gestures and EQ for $address")
        _state.update { it.copy(hasOriginalBackup = true) }
    }

    private suspend fun <T> optional(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: BudDeckException) {
        if (e.code == BudDeckErrorCode.NOT_CONNECTED) throw e
        log.error("Could not read $what: ${e.code} ${e.message}")
        null
    }

    private fun onUnsolicited(frame: Frame) {
        when (frame.command) {
            Commands.EVT_BATTERY -> {
                val battery = runCatching { Payloads.decodeBattery(frame.payload) }.getOrNull()
                if (battery != null) _state.update { it.copy(battery = battery) } else refreshLater { refreshBattery() }
            }
            // Event layout is not documented: read the value instead of guessing.
            Commands.EVT_NOISE -> refreshLater { readNoise() }
            else -> log.info("Unhandled frame %04X".format(frame.command))
        }
    }

    private fun refreshLater(block: suspend () -> Unit) {
        scope.launch { runCatching { block() } }
    }

    private fun onClosed(cause: Throwable?) {
        log.info("Disconnected" + (cause?.message?.let { ": $it" } ?: ""))
        session = null
        _state.update { disconnected(it) }
    }

    private fun disconnected(s: BudState) = BudState(
        connection = ConnectionStatus.DISCONNECTED,
        transport = TransportMode.REAL,
        deviceName = s.deviceName,
        deviceAddress = s.deviceAddress,
        hasOriginalBackup = s.hasOriginalBackup,
        experimentalGestures = s.experimentalGestures,
    )

    private fun requireSession(): Session =
        session?.takeIf { it.isOpen }
            ?: throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Not connected to the buds")

    // ------------------------------------------------------------ M1 controls

    /** ANC strength used when switching to ANC without naming one. */
    private var lastAncLevel = AncLevel.STRONG

    override suspend fun setNoiseMode(mode: NoiseMode): NoiseMode {
        val s = requireSession()
        val payload = if (mode == NoiseMode.ANC) Payloads.encodeAncLevel(lastAncLevel) else Payloads.encodeNoise(mode)
        s.request(Commands.SET_NOISE, payload)
        val actual = readNoise().mode
        if (actual != mode) {
            throw BudDeckException(BudDeckErrorCode.WRITE_REJECTED, "Asked for ${mode.wire}, buds report ${actual.wire}")
        }
        return actual
    }

    override suspend fun setAncLevel(level: AncLevel): AncLevel {
        requireSession().request(Commands.SET_NOISE, Payloads.encodeAncLevel(level))
        val actual = readNoise()
        if (actual.ancLevel != level) {
            throw BudDeckException(
                BudDeckErrorCode.WRITE_REJECTED,
                "Asked for ANC ${level.wire}, buds report ${actual.ancLevel?.wire ?: actual.mode.wire}",
            )
        }
        return level
    }

    private suspend fun readNoise(): Payloads.NoiseReading {
        val reading = Payloads.decodeNoiseReading(requireSession().request(Commands.GET_NOISE).payload)
        reading.ancLevel?.let { lastAncLevel = it }
        _state.update { it.copy(noiseMode = reading.mode, ancLevel = reading.ancLevel) }
        return reading
    }

    override suspend fun refreshBattery(): Battery {
        val battery = Payloads.decodeBattery(requireSession().request(Commands.GET_BATTERY).payload)
        _state.update { it.copy(battery = battery) }
        return battery
    }

    // ------------------------------------------------------------ M2 (buds features)

    override suspend fun setEqPreset(preset: EqPreset): EqPreset = notImplemented("M2", "EQ presets")
    override suspend fun setCustomEq(bands: EqBands): EqBands = notImplemented("M2", "Custom EQ")
    override suspend fun setBassBoost(bassBoost: BassBoost): BassBoost = notImplemented("M2", "Bass boost")
    override suspend fun setLowLag(enabled: Boolean): Boolean = notImplemented("M2", "Low lag")
    override suspend fun restoreOriginalEq(): BudState = notImplemented("M2", "Restore EQ")
    override suspend fun setGesture(slot: GestureSlot): GestureSlot = notImplemented("M2", "Gestures")
    override suspend fun copyGesturesToOtherEar(from: Ear): List<GestureSlot> = notImplemented("M2", "Copy gestures")
    override suspend fun resetGestures(): List<GestureSlot> = notImplemented("M2", "Reset gestures")
    override suspend fun setExperimentalGestures(enabled: Boolean): Boolean =
        notImplemented("M2", "Experimental gestures")
    override suspend fun setDualConnection(enabled: Boolean): Boolean = notImplemented("M2", "Dual connection")
    override suspend fun refreshPairedDevices(): List<PairedDevice> = notImplemented("M2", "Paired devices")
    override suspend fun setPairedDeviceConnected(address: String, connected: Boolean): List<PairedDevice> =
        notImplemented("M2", "Paired devices")
    override suspend fun findBuds(ear: Ear, ring: Boolean) = notImplemented("M2", "Find my buds")
    override suspend fun refreshFirmwareVersion(): String {
        val fw = Payloads.decodeFirmware(requireSession().request(Commands.GET_FIRMWARE).payload)
        _state.update { it.copy(firmwareVersion = fw) }
        return fw
    }

    companion object {
        const val MODEL_TIMEOUT_MS = 2000L

        fun statusFor(code: BudDeckErrorCode): ConnectionStatus = when (code) {
            BudDeckErrorCode.BLUETOOTH_OFF -> ConnectionStatus.BLUETOOTH_OFF
            BudDeckErrorCode.DEVICE_NOT_BONDED -> ConnectionStatus.NOT_BONDED
            BudDeckErrorCode.PERMISSION_DENIED -> ConnectionStatus.PERMISSION_MISSING
            BudDeckErrorCode.SOCKET_BUSY -> ConnectionStatus.SOCKET_BUSY
            else -> ConnectionStatus.DISCONNECTED
        }
    }
}

/** Raw first-connect values, hex encoded. Decoded by whoever restores them (M2). */
data class OriginalBackup(val gestures: String, val eqPreset: String?, val customEq: String?)

interface OriginalBackupStore {
    fun load(address: String): OriginalBackup?
    fun save(address: String, backup: OriginalBackup)
}

class InMemoryBackupStore : OriginalBackupStore {
    private val map = mutableMapOf<String, OriginalBackup>()
    override fun load(address: String) = map[address]
    override fun save(address: String, backup: OriginalBackup) {
        map[address] = backup
    }
}
