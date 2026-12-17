package dev.buddeck.core

/**
 * Applies a mode by writing only the values that differ from the current state.
 * Works against any [BudsRepository]; the real one supports every write once M2 is built.
 * Owner: modes and rules (M4).
 */
class ModeApplier {

    /** What [apply] would write, in order. Exposed for tests and the UI. */
    sealed interface Write {
        data class Noise(val mode: NoiseMode) : Write
        data class Preset(val preset: EqPreset) : Write
        data class Curve(val bands: EqBands) : Write
        data class Bass(val bassBoost: BassBoost) : Write
        data class LowLag(val enabled: Boolean) : Write
        data class Slot(val slot: GestureSlot) : Write
    }

    fun plan(current: BudState, mode: Mode, customBands: EqBands?): List<Write> = buildList {
        if (current.noiseMode != mode.noiseMode) add(Write.Noise(mode.noiseMode))

        if (mode.eqPreset == EqPreset.CUSTOM) {
            val bands = customBands
                ?: throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "Mode ${mode.name} uses a deleted custom EQ")
            if (current.eqPreset != EqPreset.CUSTOM || current.customEq != bands) add(Write.Curve(bands))
        } else if (current.eqPreset != mode.eqPreset) {
            add(Write.Preset(mode.eqPreset))
        }

        if (current.bassBoost != mode.bassBoost) add(Write.Bass(mode.bassBoost))
        if (current.lowLag != mode.lowLag) add(Write.LowLag(mode.lowLag))

        val currentSlots = current.gestures.associateBy { it.ear to it.gesture }
        mode.gestures.forEach { slot ->
            if (currentSlots[slot.ear to slot.gesture] != slot) add(Write.Slot(slot))
        }
    }

    suspend fun apply(buds: BudsRepository, eqs: CustomEqStore, mode: Mode): BudState {
        val bands = mode.customEqId?.takeIf { mode.eqPreset == EqPreset.CUSTOM }?.let { eqs.get(it).bands }
        plan(buds.state.value, mode, bands).forEach { write ->
            when (write) {
                is Write.Noise -> buds.setNoiseMode(write.mode)
                is Write.Preset -> buds.setEqPreset(write.preset)
                is Write.Curve -> buds.setCustomEq(write.bands)
                is Write.Bass -> buds.setBassBoost(write.bassBoost)
                is Write.LowLag -> buds.setLowLag(write.enabled)
                is Write.Slot -> buds.setGesture(write.slot)
            }
        }
        return buds.state.value
    }
}
