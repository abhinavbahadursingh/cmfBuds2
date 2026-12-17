package dev.buddeck.bridge

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import dev.buddeck.bridge.spec.NativeBudDeckSpec
import dev.buddeck.core.AncLevel
import dev.buddeck.core.BassBoost
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.GestureSlot
import dev.buddeck.core.parseWire
import dev.buddeck.service.BudDeckGraph
import dev.buddeck.system.VoiceGestureRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * TurboModule implementation of src/native/NativeBudDeck.ts. SHARED.
 * Every method is a one-line delegation to [dev.buddeck.core.BudDeckController]:
 * put logic in the controller, repositories and stores, never here.
 */
class BudDeckModule(context: ReactApplicationContext) : NativeBudDeckSpec(context) {

    private val graph = BudDeckGraph.get(context)
    private val controller get() = graph.controller
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        scope.launch { controller.state.collect { emitOnStateChanged(it.toMap()) } }
        scope.launch { controller.debugLog.frames.collect { emitOnDebugFrame(it.toMap()) } }
        scope.launch {
            controller.dataChanged.collect { kind ->
                emitOnDataChanged(Arguments.createMap().apply { putString("kind", kind.wire) })
            }
        }
    }

    override fun invalidate() {
        scope.cancel()
        super.invalidate()
    }

    /** Runs [block] off the JS thread and settles the promise. Unit resolves as null. */
    private fun run(promise: Promise, block: suspend () -> Any?) {
        scope.launch {
            try {
                when (val result = block()) {
                    Unit, null -> promise.resolve(null)
                    else -> promise.resolve(result)
                }
            } catch (e: BudDeckException) {
                promise.reject(e.code.name, e.message, e)
            } catch (e: Exception) {
                promise.reject(BudDeckErrorCode.UNKNOWN.name, e.message ?: e.toString(), e)
            }
        }
    }

    // --- connection
    override fun getState(promise: Promise) = run(promise) { controller.snapshot().toMap() }
    override fun connect(promise: Promise) = run(promise) { graph.connect().toMap() }
    override fun disconnect(promise: Promise) = run(promise) { graph.disconnect() }
    override fun setTransportMode(mode: String, promise: Promise) =
        run(promise) { graph.setTransportMode(parseWire(mode)).toMap() }

    // --- core controls
    override fun setNoiseMode(mode: String, promise: Promise) =
        run(promise) { controller.setNoiseMode(parseWire(mode)).wire }
    override fun setAncLevel(level: String, promise: Promise) =
        run(promise) { controller.setAncLevel(parseWire<AncLevel>(level)).wire }
    override fun refreshBattery(promise: Promise) = run(promise) { controller.refreshBattery().toMap() }

    // --- sound
    override fun setEqPreset(preset: String, promise: Promise) =
        run(promise) { controller.setEqPreset(parseWire(preset)).wire }
    override fun setCustomEq(bands: ReadableMap, promise: Promise) =
        run(promise) { controller.setCustomEq(bands.toEqBands()).toMap() }
    override fun setBassBoost(enabled: Boolean, level: Double, promise: Promise) =
        run(promise) { controller.setBassBoost(BassBoost(enabled, level.toInt())).toMap() }
    override fun setLowLag(enabled: Boolean, promise: Promise) = run(promise) { controller.setLowLag(enabled) }
    override fun restoreOriginalEq(promise: Promise) = run(promise) { controller.restoreOriginalEq().toMap() }

    // --- gestures
    override fun setGesture(ear: String, gesture: String, action: String, promise: Promise) = run(promise) {
        controller.setGesture(GestureSlot(parseWire(ear), parseWire(gesture), parseWire(action))).toMap()
    }
    override fun copyGesturesToOtherEar(from: String, promise: Promise) =
        run(promise) { controller.copyGesturesToOtherEar(parseWire(from)).toArray { it.toMap() } }
    override fun resetGestures(promise: Promise) =
        run(promise) { controller.resetGestures().toArray { it.toMap() } }
    override fun setExperimentalGestures(enabled: Boolean, promise: Promise) =
        run(promise) { controller.setExperimentalGestures(enabled) }

    // --- device
    override fun setDualConnection(enabled: Boolean, promise: Promise) =
        run(promise) { controller.setDualConnection(enabled) }
    override fun refreshPairedDevices(promise: Promise) =
        run(promise) { controller.refreshPairedDevices().toArray { it.toMap() } }
    override fun setPairedDeviceConnected(address: String, connected: Boolean, promise: Promise) =
        run(promise) { controller.setPairedDeviceConnected(address, connected).toArray { it.toMap() } }
    override fun findBuds(ear: String, ring: Boolean, promise: Promise) =
        run(promise) { controller.findBuds(parseWire(ear), ring) }
    override fun refreshFirmwareVersion(promise: Promise) = run(promise) { controller.refreshFirmwareVersion() }

    // --- custom EQs
    override fun listCustomEqs(promise: Promise) = run(promise) { controller.listCustomEqs().toArray { it.toMap() } }
    override fun createCustomEq(input: ReadableMap, promise: Promise) =
        run(promise) { controller.createCustomEq(input.toCustomEqInput()).toMap() }
    override fun updateCustomEq(id: String, input: ReadableMap, promise: Promise) =
        run(promise) { controller.updateCustomEq(id, input.toCustomEqInput()).toMap() }
    override fun deleteCustomEq(id: String, promise: Promise) = run(promise) { controller.deleteCustomEq(id) }
    override fun applyCustomEq(id: String, promise: Promise) = run(promise) { controller.applyCustomEq(id).toMap() }

    // --- modes
    override fun listModes(promise: Promise) = run(promise) { controller.listModes().toArray { it.toMap() } }
    override fun createMode(input: ReadableMap, promise: Promise) =
        run(promise) { controller.createMode(input.toModeInput()).toMap() }
    override fun createModeFromCurrent(name: String, promise: Promise) =
        run(promise) { controller.createModeFromCurrent(name).toMap() }
    override fun updateMode(id: String, input: ReadableMap, promise: Promise) =
        run(promise) { controller.updateMode(id, input.toModeInput()).toMap() }
    override fun deleteMode(id: String, promise: Promise) = run(promise) { controller.deleteMode(id) }
    override fun applyMode(id: String, promise: Promise) = run(promise) { controller.applyMode(id).toMap() }

    // --- rules
    override fun listRules(promise: Promise) = run(promise) { controller.listRules().toArray { it.toMap() } }
    override fun createRule(input: ReadableMap, promise: Promise) =
        run(promise) { controller.createRule(input.toRuleInput()).toMap() }
    override fun updateRule(id: String, input: ReadableMap, promise: Promise) =
        run(promise) { controller.updateRule(id, input.toRuleInput()).toMap() }
    override fun deleteRule(id: String, promise: Promise) = run(promise) { controller.deleteRule(id) }
    override fun reorderRules(ids: ReadableArray, promise: Promise) =
        run(promise) { controller.reorderRules(ids.strings()).toArray { it.toMap() } }
    override fun setRulesPaused(paused: Boolean, promise: Promise) = run(promise) { controller.setRulesPaused(paused) }
    override fun listInstalledApps(promise: Promise) =
        run(promise) { graph.platform.listInstalledApps().toArray { it.toMap() } }

    // --- system
    override fun getPermissions(promise: Promise) = run(promise) { graph.platform.permissions().toMap() }
    override fun openUsageAccessSettings(promise: Promise) = run(promise) { graph.platform.openUsageAccessSettings() }
    override fun openNothingXAppInfo(promise: Promise) = run(promise) { graph.platform.openNothingXAppInfo() }
    override fun openBluetoothSettings(promise: Promise) = run(promise) { graph.platform.openBluetoothSettings() }

    // --- M6 voice gesture (setting stored by Kotlin so it works with the JS runtime gone)
    private val voice get() = VoiceGestureRuntime.get(reactApplicationContext)
    override fun getVoiceGestureSettings(promise: Promise) = run(promise) { voice.settings().toMap() }
    override fun setVoiceGestureAction(action: String, promise: Promise) =
        run(promise) { voice.setAction(parseWire(action)).toMap() }
    override fun openVoiceHandlerSettings(promise: Promise) = run(promise) { voice.openHandlerSettings() }
    override fun requestVoiceHandlerDefault(promise: Promise) = run(promise) { voice.requestDefault() }

    // --- debug
    override fun getDebugLog(promise: Promise) =
        run(promise) { controller.debugLog.snapshot().toArray { it.toMap() } }
    override fun clearDebugLog(promise: Promise) = run(promise) { controller.debugLog.clear() }
}
