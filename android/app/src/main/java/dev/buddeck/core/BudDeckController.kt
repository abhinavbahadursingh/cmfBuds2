package dev.buddeck.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn

/**
 * The single entry point for the bridge, tiles, widget, notification and rules runner.
 * Never call a repository or store directly from those: go through here so that manual
 * changes clear the active mode and pause rules consistently.
 *
 * SHARED. Keep it thin: feature logic belongs in the repository, stores, [ModeApplier]
 * and [RuleMatcher]. Add a method here only alongside a new method in the TS spec.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BudDeckController(
    private val scope: CoroutineScope,
    initialTransport: TransportMode,
    private val backendFor: (TransportMode) -> Backend,
    val debugLog: DebugLog,
    private val modeApplier: ModeApplier = ModeApplier(),
) {
    private val transport = MutableStateFlow(initialTransport)
    private val backends = mutableMapOf<TransportMode, Backend>()

    private fun backend(mode: TransportMode = transport.value): Backend =
        synchronized(backends) { backends.getOrPut(mode) { backendFor(mode) } }

    val current: Backend get() = backend()

    private val backendFlow: Flow<Backend> = transport.map { backend(it) }

    /** The full BudState sent to JS: buds state plus mode and rules flags. */
    val state: StateFlow<BudState> = backendFlow.flatMapLatest { b ->
        combine(b.buds.state, b.modes.activeModeId, b.rules.paused) { s, active, paused ->
            s.copy(transport = b.transport, activeModeId = active, rulesPaused = paused)
        }
    }.stateIn(scope, SharingStarted.Eagerly, BudState(transport = initialTransport))

    /** Same as [state] but computed now, so it never lags one emission behind a write. */
    fun snapshot(): BudState {
        val b = current
        return b.buds.state.value.copy(
            transport = b.transport,
            activeModeId = b.modes.activeModeId.value,
            rulesPaused = b.rules.paused.value,
        )
    }

    /** Fires when saved modes, EQs or rules change, whoever changed them. */
    val dataChanged: Flow<DataKind> = backendFlow.flatMapLatest { b ->
        merge(
            b.modes.modes.drop(1).map { DataKind.MODES },
            b.eqs.eqs.drop(1).map { DataKind.EQS },
            b.rules.rules.drop(1).map { DataKind.RULES },
        )
    }

    // ------------------------------------------------------------ connection

    suspend fun connect(): BudState {
        current.buds.connect()
        ignoreNotImplemented { current.rules.onReconnect() }
        return snapshot()
    }

    suspend fun disconnect() = current.buds.disconnect()

    suspend fun setTransportMode(mode: TransportMode): BudState {
        if (mode != transport.value) {
            runCatching { current.buds.disconnect() }
            debugLog.info("Transport: ${mode.wire}")
            transport.value = mode
        }
        return snapshot()
    }

    // ------------------------------------------------------------ manual controls

    suspend fun setNoiseMode(mode: NoiseMode) = manual { current.buds.setNoiseMode(mode) }
    suspend fun setAncLevel(level: AncLevel) = manual { current.buds.setAncLevel(level) }
    suspend fun refreshBattery() = current.buds.refreshBattery()
    suspend fun setEqPreset(preset: EqPreset) = manual { current.buds.setEqPreset(preset) }
    suspend fun setCustomEq(bands: EqBands) = manual { current.buds.setCustomEq(bands.validate()) }
    suspend fun setBassBoost(bassBoost: BassBoost) = manual { current.buds.setBassBoost(bassBoost.validate()) }
    suspend fun setLowLag(enabled: Boolean) = manual { current.buds.setLowLag(enabled) }
    suspend fun restoreOriginalEq() = manual { current.buds.restoreOriginalEq() }
    suspend fun setGesture(slot: GestureSlot) = manual { current.buds.setGesture(slot) }
    suspend fun copyGesturesToOtherEar(from: Ear) = manual { current.buds.copyGesturesToOtherEar(from) }
    suspend fun resetGestures() = manual { current.buds.resetGestures() }
    suspend fun setExperimentalGestures(enabled: Boolean) = current.buds.setExperimentalGestures(enabled)
    suspend fun setDualConnection(enabled: Boolean) = current.buds.setDualConnection(enabled)
    suspend fun refreshPairedDevices() = current.buds.refreshPairedDevices()
    suspend fun setPairedDeviceConnected(address: String, connected: Boolean) =
        current.buds.setPairedDeviceConnected(address, connected)
    suspend fun findBuds(ear: Ear, ring: Boolean) = current.buds.findBuds(ear, ring)
    suspend fun refreshFirmwareVersion() = current.buds.refreshFirmwareVersion()

    /** Next noise mode in off -> anc -> transparency order. For tiles and widget. */
    suspend fun cycleNoiseMode(): NoiseMode {
        val order = NoiseMode.entries
        val now = current.buds.state.value.noiseMode ?: NoiseMode.OFF
        return setNoiseMode(order[(order.indexOf(now) + 1) % order.size])
    }

    // ------------------------------------------------------------ custom EQs

    suspend fun listCustomEqs() = current.eqs.list()
    suspend fun createCustomEq(input: CustomEqInput) = current.eqs.create(input.validated())
    suspend fun updateCustomEq(id: String, input: CustomEqInput) = current.eqs.update(id, input.validated())
    suspend fun deleteCustomEq(id: String) = current.eqs.delete(id)
    suspend fun applyCustomEq(id: String): BudState {
        manual { current.buds.setCustomEq(current.eqs.get(id).bands) }
        return snapshot()
    }

    private fun CustomEqInput.validated(): CustomEqInput {
        if (name.isBlank()) throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "EQ name is empty")
        bands.validate()
        return this
    }

    // ------------------------------------------------------------ modes

    suspend fun listModes() = current.modes.list()
    suspend fun createMode(input: ModeInput) = current.modes.create(input.validate())
    suspend fun updateMode(id: String, input: ModeInput) = current.modes.update(id, input.validate())
    suspend fun deleteMode(id: String) = current.modes.delete(id)

    suspend fun createModeFromCurrent(name: String): Mode {
        val b = current
        val s = b.buds.state.value
        val eqId = if (s.eqPreset == EqPreset.CUSTOM) {
            val bands = s.customEq ?: EqBands.FLAT
            b.eqs.list().firstOrNull { it.bands == bands }?.id
                ?: b.eqs.create(CustomEqInput("$name EQ", bands)).id
        } else null
        return b.modes.create(s.toModeInput(name, eqId).validate())
    }

    /** User picked a mode: apply it and pause rules until reconnect. */
    suspend fun applyMode(id: String): BudState {
        applyModeInternal(id)
        ignoreNotImplemented { current.rules.onManualChange() }
        return snapshot()
    }

    private suspend fun applyModeInternal(id: String) {
        val b = current
        val mode = b.modes.get(id)
        modeApplier.apply(b.buds, b.eqs, mode)
        b.modes.setActive(id)
        debugLog.info("Applied mode ${mode.name}")
    }

    // ------------------------------------------------------------ rules

    suspend fun listRules() = current.rules.list()
    suspend fun createRule(input: RuleInput) = current.rules.create(RuleMatcher.validate(input))
    suspend fun updateRule(id: String, input: RuleInput) = current.rules.update(id, RuleMatcher.validate(input))
    suspend fun deleteRule(id: String) = current.rules.delete(id)
    suspend fun reorderRules(ids: List<String>) = current.rules.reorder(ids)
    suspend fun setRulesPaused(paused: Boolean) = current.rules.setPaused(paused)

    /**
     * Called by the rules runner whenever the context changes. Applies the first matching
     * rule's mode unless it is already active. Returns the rule applied, if any.
     */
    suspend fun onRuleContext(context: RuleContext): Rule? {
        val b = current
        if (!b.buds.state.value.isConnected) return null
        val rule = b.rules.firstMatch(context) ?: return null
        if (rule.modeId == b.modes.activeModeId.value) return null
        debugLog.info("Rule '${rule.name}' matched")
        applyModeInternal(rule.modeId)
        return rule
    }

    // ------------------------------------------------------------ helpers

    private suspend fun <T> manual(block: suspend () -> T): T {
        val result = block()
        ignoreNotImplemented { current.modes.setActive(null) }
        ignoreNotImplemented { current.rules.onManualChange() }
        return result
    }

    /** Side effects owned by unbuilt milestones must not break built ones. */
    private suspend fun ignoreNotImplemented(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: BudDeckException) {
            if (e.code != BudDeckErrorCode.NOT_IMPLEMENTED) throw e
        }
    }
}
