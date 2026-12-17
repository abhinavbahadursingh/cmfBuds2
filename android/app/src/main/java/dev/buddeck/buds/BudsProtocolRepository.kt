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
import dev.buddeck.core.DefaultModes
import dev.buddeck.protocol.Commands
import dev.buddeck.protocol.Frame
import dev.buddeck.protocol.Payloads
import dev.buddeck.protocol.Session
import dev.buddeck.protocol.Transport
import dev.buddeck.protocol.hex
import dev.buddeck.protocol.hexBytes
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
 * Owner: buds features. M1 and most of M2 are built; dual connection and paired devices throw
 * NOT_IMPLEMENTED until their layouts are checked on real buds.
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
        _state.update { it.copy(battery = battery, noiseMode = noise?.mode, ancLevel = noise?.ancLevel) }

        val firmware = optional("firmware") { Payloads.decodeFirmware(s.request(Commands.GET_FIRMWARE).payload) }
        val gesturesRaw = optional("gestures") { s.request(Commands.GET_GESTURES).payload }
        val gestures = gesturesRaw?.let { optional("gesture table") { Payloads.decodeGestures(it) } }.orEmpty()
        _state.update { it.copy(firmwareVersion = firmware, gestures = gestures) }
        readSoundState()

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
            // 7051/7040 outside a pending write: the buds changed it themselves.
            Commands.EVT_BASS -> refreshLater { readBass() }
            Commands.EVT_LOW_LAG -> refreshLater { readLowLag() }
            Commands.EVT_DUAL_CONNECTION -> refreshLater { readDualConnection() }
            Commands.EVT_PAIRED_DEVICES -> refreshLater { refreshPairedDevices() }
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

    override suspend fun setNoiseMode(mode: NoiseMode): NoiseMode {
        val s = requireSession()
        s.request(Commands.SET_NOISE, Payloads.encodeNoise(mode))
        val actual = readNoise().mode
        if (actual != mode) {
            throw BudDeckException(BudDeckErrorCode.WRITE_REJECTED, "Asked for ${mode.wire}, buds report ${actual.wire}")
        }
        return actual
    }

    override suspend fun setAncLevel(level: AncLevel): AncLevel {
        Payloads.requireSupported(level)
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
        _state.update { it.copy(noiseMode = reading.mode, ancLevel = reading.ancLevel) }
        return reading
    }

    override suspend fun refreshBattery(): Battery {
        val battery = Payloads.decodeBattery(requireSession().request(Commands.GET_BATTERY).payload)
        _state.update { it.copy(battery = battery) }
        return battery
    }

    // ------------------------------------------------------------ M2 (buds features)

    /** Last C044 reply. Custom EQ writes are built from these bytes, not from the brief's template. */
    private var customEqRaw: ByteArray? = null

    /** Each read is optional so one unknown layout doesn't fail the connection. */
    private suspend fun readSoundState() {
        optional("EQ preset") { readEqPreset() }
        optional("custom EQ") { readCustomEq() }
        optional("bass boost") { readBass() }
        optional("low lag") { readLowLag() }
        optional("dual connection") { readDualConnection() }
        optional("paired devices") { refreshPairedDevices() }
    }

    private suspend fun readEqPreset(): EqPreset {
        val preset = Payloads.decodeEqPreset(requireSession().request(Commands.GET_EQ_PRESET).payload)
        _state.update { it.copy(eqPreset = preset) }
        return preset
    }

    private suspend fun readCustomEq(): EqBands {
        val raw = requireSession().request(Commands.GET_CUSTOM_EQ).payload
        val bands = Payloads.decodeCustomEq(raw)
        customEqRaw = raw
        _state.update { it.copy(customEq = bands) }
        return bands
    }

    private suspend fun readBass(): BassBoost {
        val bass = Payloads.decodeBass(requireSession().request(Commands.GET_BASS).payload)
        _state.update { it.copy(bassBoost = bass) }
        return bass
    }

    private suspend fun readLowLag(): Boolean {
        val on = Payloads.decodeLowLag(requireSession().request(Commands.GET_LOW_LAG).payload)
        _state.update { it.copy(lowLag = on) }
        return on
    }

    private suspend fun readGestures(): List<GestureSlot> {
        val slots = Payloads.decodeGestures(requireSession().request(Commands.GET_GESTURES).payload)
        _state.update { it.copy(gestures = slots) }
        return slots
    }

    private fun rejected(what: String, asked: Any, got: Any?): Nothing =
        throw BudDeckException(BudDeckErrorCode.WRITE_REJECTED, "Asked for $what $asked, buds report $got")

    override suspend fun setEqPreset(preset: EqPreset): EqPreset {
        val s = requireSession()
        val before = readEqPreset()
        if (before != preset) s.request(Commands.SET_EQ_PRESET, Payloads.encodeEqPreset(preset))
        val actual = readEqPreset()
        if (actual != preset) rejected("EQ preset", preset.wire, actual.wire)
        return actual
    }

    /** Unconfirmed on 2a (F041). Writes the curve, reads it back, then selects the Custom preset so it is heard. */
    override suspend fun setCustomEq(bands: EqBands): EqBands {
        bands.validate()
        val s = requireSession()
        readCustomEq()
        val current = customEqRaw ?: throw BudDeckException(BudDeckErrorCode.PROTOCOL_ERROR, "Custom EQ not read")
        s.request(Commands.SET_CUSTOM_EQ, Payloads.encodeCustomEq(current, bands))
        val actual = readCustomEq()
        if (actual != bands) rejected("custom EQ", bands, actual)
        setEqPreset(EqPreset.CUSTOM)
        return actual
    }

    override suspend fun setBassBoost(bassBoost: BassBoost): BassBoost {
        bassBoost.validate()
        val s = requireSession()
        readBass()
        s.request(Commands.SET_BASS, Payloads.encodeBass(bassBoost))
        val actual = readBass()
        // When off, the level the buds keep doesn't matter.
        if (actual.enabled != bassBoost.enabled || (bassBoost.enabled && actual.level != bassBoost.level)) {
            rejected("bass boost", bassBoost, actual)
        }
        return actual
    }

    override suspend fun setLowLag(enabled: Boolean): Boolean {
        val s = requireSession()
        readLowLag()
        s.request(Commands.SET_LOW_LAG, Payloads.encodeLowLag(enabled))
        val actual = readLowLag()
        if (actual != enabled) rejected("low lag", enabled, actual)
        return actual
    }

    override suspend fun restoreOriginalEq(): BudState {
        val backup = requireBackup()
        val s = requireSession()
        val originalCurve = backup.customEq?.let { hexBytes(it) }
        if (originalCurve != null) {
            val current = s.request(Commands.GET_CUSTOM_EQ).payload
            if (!current.contentEquals(originalCurve)) {
                s.request(Commands.SET_CUSTOM_EQ, originalCurve)
                if (readCustomEq() != Payloads.decodeCustomEq(originalCurve)) {
                    rejected("custom EQ", Payloads.decodeCustomEq(originalCurve), state.value.customEq)
                }
            } else {
                readCustomEq()
            }
        }
        backup.eqPreset?.let { setEqPreset(Payloads.decodeEqPreset(hexBytes(it))) }
        return state.value
    }

    private fun requireBackup(): OriginalBackup {
        val address = state.value.deviceAddress
            ?: throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Not connected to the buds")
        return backups.load(address)
            ?: throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "No original settings saved for these buds yet")
    }

    /**
     * Official combos: write, read back. Experimental combos (switch on): write, read back, and
     * write the old action back if the buds didn't take the new one.
     */
    override suspend fun setGesture(slot: GestureSlot): GestureSlot {
        val official = slot.action in Payloads.OFFICIAL_ACTIONS.getValue(slot.gesture)
        if (!official && !state.value.experimentalGestures) {
            throw BudDeckException(
                BudDeckErrorCode.INVALID_ARGUMENT,
                "${slot.action.wire} is not offered on ${slot.gesture.wire}; turn on Experimental",
            )
        }
        val s = requireSession()
        val old = readGestures().firstOrNull { it.ear == slot.ear && it.gesture == slot.gesture }
        if (old == slot) return slot
        s.request(Commands.SET_GESTURE, Payloads.encodeGesture(slot))
        val actual = readGestures().firstOrNull { it.ear == slot.ear && it.gesture == slot.gesture }
        if (actual != slot) {
            if (!official && old != null) {
                log.info("Buds did not take ${slot.action.wire} on ${slot.gesture.wire}; restoring ${old.action.wire}")
                s.request(Commands.SET_GESTURE, Payloads.encodeGesture(old))
                readGestures()
            }
            rejected("gesture", "${slot.ear.wire} ${slot.gesture.wire} = ${slot.action.wire}", actual?.action?.wire)
        }
        return slot
    }

    /** Writes only the slots that differ, then checks the whole table. */
    private suspend fun writeGestures(target: List<GestureSlot>): List<GestureSlot> {
        val s = requireSession()
        val current = readGestures()
        target.filter { it !in current }.forEach { s.request(Commands.SET_GESTURE, Payloads.encodeGesture(it)) }
        val actual = readGestures()
        val missing = target.filter { it !in actual }
        if (missing.isNotEmpty()) rejected("gestures", "${target.size} slots", "${missing.size} unchanged")
        return actual
    }

    override suspend fun copyGesturesToOtherEar(from: Ear): List<GestureSlot> {
        val source = readGestures().filter { it.ear == from }
        return writeGestures(source.map { it.copy(ear = from.other) })
    }

    /** Restores the table saved on first connect (factory table if none was saved). */
    override suspend fun resetGestures(): List<GestureSlot> {
        val address = state.value.deviceAddress
        val original = address?.let { backups.load(it) }?.let { Payloads.decodeGestures(hexBytes(it.gestures)) }
        return writeGestures(original ?: DefaultModes.FACTORY_GESTURES)
    }

    override suspend fun setExperimentalGestures(enabled: Boolean): Boolean {
        _state.update { it.copy(experimentalGestures = enabled) }
        return enabled
    }

    private suspend fun readDualConnection(): Boolean {
        val on = Payloads.decodeDualConnection(requireSession().request(Commands.GET_DUAL_CONNECTION).payload)
        _state.update { it.copy(dualConnection = on) }
        return on
    }

    /** Unconfirmed on 2a: refuses to write unless the current value can be read first. */
    override suspend fun setDualConnection(enabled: Boolean): Boolean {
        val s = requireSession()
        if (readDualConnection() == enabled) return enabled
        s.request(Commands.SET_DUAL_CONNECTION, Payloads.encodeDualConnection(enabled))
        val actual = readDualConnection()
        if (actual != enabled) rejected("dual connection", enabled, actual)
        return actual
    }
    /** Reads every C028 page (the buds send a few devices per page). */
    override suspend fun refreshPairedDevices(): List<PairedDevice> {
        val s = requireSession()
        val all = mutableListOf<PairedDevice>()
        var offset = 0
        repeat(MAX_PAIRED_PAGES) {
            val page = Payloads.decodePairedPage(s.request(Commands.GET_PAIRED_DEVICES, byteArrayOf(offset.toByte())).payload)
            all += page.devices
            offset += page.devices.size
            if (page.devices.isEmpty() || offset >= page.total) {
                _state.update { it.copy(pairedDevices = all.toList()) }
                return all
            }
        }
        _state.update { it.copy(pairedDevices = all.toList()) }
        return all
    }

    /**
     * Unconfirmed on 2a (F01B). Won't disconnect the only connected device: that is the phone
     * BudDeck talks through, and it would cut this link.
     */
    override suspend fun setPairedDeviceConnected(address: String, connected: Boolean): List<PairedDevice> {
        val s = requireSession()
        val before = refreshPairedDevices()
        val target = before.firstOrNull { it.address.equals(address, ignoreCase = true) }
            ?: throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "No paired device $address")
        if (target.connected == connected) return before
        if (!connected && before.count { it.connected } <= 1) {
            throw BudDeckException(
                BudDeckErrorCode.INVALID_ARGUMENT,
                "${target.name} is the device BudDeck is connected through; disconnect it from its own Bluetooth settings",
            )
        }
        s.request(Commands.SET_PAIRED_DEVICE, Payloads.encodePairedDevice(target.address, connected))
        // Connecting takes a moment; give the buds up to ~3 s to report it.
        var after = refreshPairedDevices()
        var tries = 0
        while (after.firstOrNull { it.address == target.address }?.connected != connected && tries < 6) {
            kotlinx.coroutines.delay(500)
            after = refreshPairedDevices()
            tries++
        }
        if (after.firstOrNull { it.address == target.address }?.connected != connected) {
            rejected("${target.name} connected", connected, !connected)
        }
        return after
    }

    /** No read exists; the buds acknowledge the write. The screen warns before ringing. */
    override suspend fun findBuds(ear: Ear, ring: Boolean) {
        requireSession().request(Commands.FIND_BUDS, Payloads.encodeFindBuds(ear, ring))
    }

    override suspend fun refreshFirmwareVersion(): String {
        val fw = Payloads.decodeFirmware(requireSession().request(Commands.GET_FIRMWARE).payload)
        _state.update { it.copy(firmwareVersion = fw) }
        return fw
    }

    companion object {
        const val MODEL_TIMEOUT_MS = 2000L
        const val MAX_PAIRED_PAGES = 8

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
