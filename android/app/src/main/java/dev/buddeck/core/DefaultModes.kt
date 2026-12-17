package dev.buddeck.core

/** Factory gesture table and the four example modes shipped on first run. */
object DefaultModes {

    /** Factory default: `08 02010209 02010308 02010716 02010901 03010209 03010308 03010716 03010901`. */
    val FACTORY_GESTURES: List<GestureSlot> = Ear.entries.flatMap { ear ->
        listOf(
            GestureSlot(ear, Gesture.DOUBLE_TAP, GestureAction.NEXT),
            GestureSlot(ear, Gesture.TRIPLE_TAP, GestureAction.PREVIOUS),
            GestureSlot(ear, Gesture.TAP_AND_HOLD, GestureAction.NOISE_CYCLE_ANC_TRANSPARENCY),
            GestureSlot(ear, Gesture.DOUBLE_TAP_AND_HOLD, GestureAction.NONE),
        )
    }

    fun gesturesWith(vararg overrides: GestureSlot): List<GestureSlot> =
        FACTORY_GESTURES.map { slot ->
            overrides.firstOrNull { it.ear == slot.ear && it.gesture == slot.gesture } ?: slot
        }

    val EXAMPLES: List<ModeInput> = listOf(
        ModeInput(
            name = "Commute",
            noiseMode = NoiseMode.ANC,
            eqPreset = EqPreset.DIRAC,
            customEqId = null,
            bassBoost = BassBoost(enabled = true, level = 3),
            lowLag = false,
            gestures = FACTORY_GESTURES,
        ),
        ModeInput(
            name = "Office",
            noiseMode = NoiseMode.TRANSPARENCY,
            eqPreset = EqPreset.ENHANCE_VOCALS,
            customEqId = null,
            bassBoost = BassBoost(enabled = false, level = 1),
            lowLag = false,
            gestures = FACTORY_GESTURES,
        ),
        ModeInput(
            name = "Gaming",
            noiseMode = NoiseMode.ANC,
            eqPreset = EqPreset.ELECTRONIC,
            customEqId = null,
            bassBoost = BassBoost(enabled = true, level = 4),
            lowLag = true,
            gestures = FACTORY_GESTURES,
        ),
        ModeInput(
            name = "Calls",
            noiseMode = NoiseMode.TRANSPARENCY,
            eqPreset = EqPreset.ENHANCE_VOCALS,
            customEqId = null,
            bassBoost = BassBoost(enabled = false, level = 1),
            lowLag = false,
            gestures = gesturesWith(
                GestureSlot(Ear.LEFT, Gesture.DOUBLE_TAP, GestureAction.PLAY_PAUSE),
                GestureSlot(Ear.RIGHT, Gesture.DOUBLE_TAP, GestureAction.PLAY_PAUSE),
            ),
        ),
    )

    /** Ids are stable so rules can reference examples. */
    fun exampleModes(): List<Mode> = EXAMPLES.map { input ->
        input.toMode(id = "example-" + input.name.lowercase(), builtIn = true)
    }
}

fun ModeInput.toMode(id: String, builtIn: Boolean): Mode = Mode(
    id = id,
    name = name,
    builtIn = builtIn,
    noiseMode = noiseMode,
    eqPreset = eqPreset,
    customEqId = customEqId,
    bassBoost = bassBoost,
    lowLag = lowLag,
    gestures = gestures,
)

/** Checks a mode has a name, valid bass level and exactly one action per ear/gesture slot. */
fun ModeInput.validate(): ModeInput {
    if (name.isBlank()) throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "Mode name is empty")
    bassBoost.validate()
    val keys = gestures.map { it.ear to it.gesture }.toSet()
    if (gestures.size != 8 || keys.size != 8) {
        throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "A mode needs all 8 gesture slots exactly once")
    }
    if (eqPreset == EqPreset.CUSTOM && customEqId == null) {
        throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "Custom EQ preset needs customEqId")
    }
    return this
}

/** Snapshot of the current buds state as a mode input. Throws if the state is not fully read. */
fun BudState.toModeInput(name: String, customEqId: String?): ModeInput {
    val noise = noiseMode
    val preset = eqPreset
    val bass = bassBoost
    val lag = lowLag
    if (noise == null || preset == null || bass == null || lag == null || gestures.size != 8) {
        throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Buds state is not fully read yet")
    }
    return ModeInput(name, noise, preset, customEqId, bass, lag, gestures)
}
