package dev.buddeck.core

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

// SHARED CONTRACT. Kotlin interfaces behind the native module.
// Every interface has a working in-memory fake in dev.buddeck.fake.
// Real implementations: buds/ (BudsRepository), modes/ (stores + rules engine).
// Every suspend function throws only BudDeckException.

/**
 * The buds. Holds the only copy of their state.
 * Every setter writes, reads the value back, updates [state] and returns the read-back value.
 * If the read-back differs from what was written, throw WRITE_REJECTED (after restoring the old
 * value where the spec says so, e.g. experimental gestures).
 */
interface BudsRepository {
    val state: StateFlow<BudState>

    // M1
    suspend fun connect(): BudState
    suspend fun disconnect()
    /** ANC uses the last ANC level chosen (strong by default). */
    suspend fun setNoiseMode(mode: NoiseMode): NoiseMode
    /** Switches to ANC at [level]; returns the level read back. */
    suspend fun setAncLevel(level: AncLevel): AncLevel
    suspend fun refreshBattery(): Battery

    // M2: sound
    suspend fun setEqPreset(preset: EqPreset): EqPreset
    /** Writes the curve and selects [EqPreset.CUSTOM]. */
    suspend fun setCustomEq(bands: EqBands): EqBands
    suspend fun setBassBoost(bassBoost: BassBoost): BassBoost
    suspend fun setLowLag(enabled: Boolean): Boolean
    suspend fun restoreOriginalEq(): BudState

    // M2: gestures
    suspend fun setGesture(slot: GestureSlot): GestureSlot
    suspend fun copyGesturesToOtherEar(from: Ear): List<GestureSlot>
    suspend fun resetGestures(): List<GestureSlot>
    suspend fun setExperimentalGestures(enabled: Boolean): Boolean

    // M2: device
    suspend fun setDualConnection(enabled: Boolean): Boolean
    suspend fun refreshPairedDevices(): List<PairedDevice>
    suspend fun setPairedDeviceConnected(address: String, connected: Boolean): List<PairedDevice>
    suspend fun findBuds(ear: Ear, ring: Boolean)
    suspend fun refreshFirmwareVersion(): String
}

/** Named custom EQ curves stored on the phone (the buds hold only one). */
interface CustomEqStore {
    val eqs: StateFlow<List<CustomEq>>
    suspend fun list(): List<CustomEq>
    suspend fun get(id: String): CustomEq
    suspend fun create(input: CustomEqInput): CustomEq
    suspend fun update(id: String, input: CustomEqInput): CustomEq
    suspend fun delete(id: String)
}

/** Saved modes. Seeded with [DefaultModes] on first run. */
interface ModeStore {
    val modes: StateFlow<List<Mode>>
    /** Mode last applied; cleared by any manual change. */
    val activeModeId: StateFlow<String?>
    suspend fun list(): List<Mode>
    suspend fun get(id: String): Mode
    suspend fun create(input: ModeInput): Mode
    suspend fun update(id: String, input: ModeInput): Mode
    suspend fun delete(id: String)
    suspend fun setActive(id: String?)
}

/** Snapshot of everything rules can match on. Built by the Android side, matched in pure Kotlin. */
data class RuleContext(
    val foregroundPackage: String?,
    /** Minutes after local midnight. */
    val minuteOfDay: Int,
    /** 0 = Sunday .. 6 = Saturday. */
    val dayOfWeek: Int,
    val budsConnected: Boolean,
    val battery: Battery,
)

/**
 * "When X, apply mode Y". Rules run top to bottom, first enabled match wins.
 * A manual change pauses rules until the next reconnect.
 */
interface RulesEngine {
    val rules: StateFlow<List<Rule>>
    val paused: StateFlow<Boolean>
    suspend fun list(): List<Rule>
    suspend fun create(input: RuleInput): Rule
    suspend fun update(id: String, input: RuleInput): Rule
    suspend fun delete(id: String)
    /** [ids] must contain every rule id exactly once. */
    suspend fun reorder(ids: List<String>): List<Rule>
    suspend fun setPaused(paused: Boolean): Boolean

    /** First matching rule, or null. Returns null while paused. Pure: applies nothing. */
    fun firstMatch(context: RuleContext): Rule?

    /** A user change (app, tile, widget, notification) happened: pause until reconnect. */
    suspend fun onManualChange()

    /** Buds (re)connected: lift the manual pause. */
    suspend fun onReconnect()
}

/** Android-only lookups the controller needs. Real impl in system/, fake in fake/. */
interface Platform {
    suspend fun listInstalledApps(): List<InstalledApp>
    fun permissions(): PermissionStatus
    fun openUsageAccessSettings()
    fun openNothingXAppInfo()
    fun openBluetoothSettings()
}

/** One set of implementations: either all real or all fake. */
data class Backend(
    val transport: TransportMode,
    val buds: BudsRepository,
    val eqs: CustomEqStore,
    val modes: ModeStore,
    val rules: RulesEngine,
)

/** Events the bridge forwards to JS. */
interface DataEvents {
    val dataChanged: SharedFlow<DataKind>
}
