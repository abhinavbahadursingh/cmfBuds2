package dev.buddeck.core

// SHARED CONTRACT. Mirrors src/native/NativeBudDeck.ts field for field.
// Additive changes only; update the TS spec and bridge/Mappers.kt in the same commit.
// Pure Kotlin: no android.* imports in this package.

/** Each enum's [wire] is the string used across the bridge (the TS union member). */
enum class NoiseMode(val wire: String) {
    OFF("off"), ANC("anc"), TRANSPARENCY("transparency");
}

/** Noise cancelling strength. Not in the brief; see Payloads.ANC_LEVEL_CODE. */
enum class AncLevel(val wire: String) {
    STRONG("strong"), MEDIUM("medium"), LIGHT("light"), ADAPTIVE("adaptive");
}

enum class Ear(val wire: String) {
    LEFT("left"), RIGHT("right");

    val other: Ear get() = if (this == LEFT) RIGHT else LEFT
}

enum class Gesture(val wire: String) {
    DOUBLE_TAP("doubleTap"),
    TRIPLE_TAP("tripleTap"),
    TAP_AND_HOLD("tapAndHold"),
    DOUBLE_TAP_AND_HOLD("doubleTapAndHold");
}

enum class GestureAction(val wire: String) {
    NONE("none"),
    PLAY_PAUSE("playPause"),
    PREVIOUS("previous"),
    NEXT("next"),
    VOICE_ASSISTANT("voiceAssistant"),
    VOLUME_UP("volumeUp"),
    VOLUME_DOWN("volumeDown"),
    NOISE_CYCLE_ALL("noiseCycleAll"),
    NOISE_CYCLE_ANC_TRANSPARENCY("noiseCycleAncTransparency"),
    NOISE_CYCLE_OFF_ANC("noiseCycleOffAnc"),
    NOISE_CYCLE_OFF_TRANSPARENCY("noiseCycleOffTransparency");
}

enum class EqPreset(val wire: String) {
    DIRAC("dirac"),
    ROCK("rock"),
    ELECTRONIC("electronic"),
    POP("pop"),
    ENHANCE_VOCALS("enhanceVocals"),
    CLASSICAL("classical"),
    CUSTOM("custom");
}

enum class ConnectionStatus(val wire: String) {
    DISCONNECTED("disconnected"),
    CONNECTING("connecting"),
    CONNECTED("connected"),
    SOCKET_BUSY("socketBusy"),
    BLUETOOTH_OFF("bluetoothOff"),
    NOT_BONDED("notBonded"),
    PERMISSION_MISSING("permissionMissing");
}

enum class TransportMode(val wire: String) {
    REAL("real"), FAKE("fake");
}

enum class RuleTriggerType(val wire: String) {
    APP_FOREGROUND("appForeground"),
    TIME_OF_DAY("timeOfDay"),
    BUDS_CONNECTED("budsConnected"),
    BATTERY_BELOW("batteryBelow");
}

enum class DataKind(val wire: String) {
    MODES("modes"), EQS("eqs"), RULES("rules");
}

enum class FrameDirection(val wire: String) {
    TX("tx"), RX("rx"), INFO("info"), ERROR("error");
}

/** M6: what the buds' voice-assistant gesture does when BudDeck catches it. */
enum class VoiceGestureAction(val wire: String) {
    PLAY_PAUSE("playPause"), NEXT_MODE("nextMode"), TOGGLE_TORCH("toggleTorch"), NOTHING("nothing");

    companion object {
        val DEFAULT = PLAY_PAUSE
    }
}

/** M6: which app Android starts for a headset voice-command intent. */
enum class VoiceHandlerStatus(val wire: String) {
    /** BudDeck is the saved default. */
    BUDDECK("buddeck"),
    /** Another app is the saved default (e.g. the Google app). */
    OTHER("other"),
    /** No default yet: Android shows a chooser. */
    ASK_EACH_TIME("askEachTime"),
    /** Nothing handles the intent. */
    NONE("none");
}

/** Parses a bridge string into an enum, or throws INVALID_ARGUMENT. */
inline fun <reified E> parseWire(value: String?): E where E : Enum<E> {
    val match = enumValues<E>().firstOrNull { (it as Enum<*>).wireName() == value }
    return match ?: throw BudDeckException(
        BudDeckErrorCode.INVALID_ARGUMENT,
        "Unknown ${E::class.simpleName}: $value",
    )
}

fun Enum<*>.wireName(): String = when (this) {
    is NoiseMode -> wire
    is AncLevel -> wire
    is Ear -> wire
    is Gesture -> wire
    is GestureAction -> wire
    is EqPreset -> wire
    is ConnectionStatus -> wire
    is TransportMode -> wire
    is RuleTriggerType -> wire
    is DataKind -> wire
    is FrameDirection -> wire
    is VoiceGestureAction -> wire
    is VoiceHandlerStatus -> wire
    else -> name
}

// ------------------------------------------------------------ buds state

data class BatteryLevel(val percent: Int, val charging: Boolean)

data class Battery(
    val left: BatteryLevel? = null,
    val right: BatteryLevel? = null,
    val case: BatteryLevel? = null,
) {
    /** Lowest of the two buds, for battery rules. Null if neither is known. */
    val lowestBud: Int? get() = listOfNotNull(left?.percent, right?.percent).minOrNull()
}

/** dB, each -6..+6. */
data class EqBands(val bass: Double, val mid: Double, val treble: Double) {
    companion object {
        const val MIN = -6.0
        const val MAX = 6.0
        val FLAT = EqBands(0.0, 0.0, 0.0)
    }

    fun validate(): EqBands {
        listOf(bass, mid, treble).forEach {
            if (it.isNaN() || it < MIN || it > MAX) {
                throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "EQ gain $it outside $MIN..$MAX dB")
            }
        }
        return this
    }
}

data class BassBoost(val enabled: Boolean, val level: Int) {
    companion object {
        const val MIN_LEVEL = 1
        const val MAX_LEVEL = 5
    }

    fun validate(): BassBoost {
        if (level !in MIN_LEVEL..MAX_LEVEL) {
            throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "Bass level $level outside $MIN_LEVEL..$MAX_LEVEL")
        }
        return this
    }
}

data class GestureSlot(val ear: Ear, val gesture: Gesture, val action: GestureAction)

data class PairedDevice(val address: String, val name: String, val connected: Boolean)

data class BudState(
    val connection: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val transport: TransportMode = TransportMode.REAL,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val modelId: String? = null,
    val firmwareVersion: String? = null,
    val battery: Battery = Battery(),
    val noiseMode: NoiseMode? = null,
    /** Set while [noiseMode] is ANC. */
    val ancLevel: AncLevel? = null,
    val eqPreset: EqPreset? = null,
    val customEq: EqBands? = null,
    val bassBoost: BassBoost? = null,
    val lowLag: Boolean? = null,
    val gestures: List<GestureSlot> = emptyList(),
    val dualConnection: Boolean? = null,
    val pairedDevices: List<PairedDevice> = emptyList(),
    val experimentalGestures: Boolean = false,
    val hasOriginalBackup: Boolean = false,
    val activeModeId: String? = null,
    val rulesPaused: Boolean = false,
) {
    val isConnected: Boolean get() = connection == ConnectionStatus.CONNECTED
}

// ------------------------------------------------------------ saved data

data class CustomEq(val id: String, val name: String, val bands: EqBands)

data class CustomEqInput(val name: String, val bands: EqBands)

data class Mode(
    val id: String,
    val name: String,
    val builtIn: Boolean,
    val noiseMode: NoiseMode,
    val eqPreset: EqPreset,
    val customEqId: String?,
    val bassBoost: BassBoost,
    val lowLag: Boolean,
    val gestures: List<GestureSlot>,
)

data class ModeInput(
    val name: String,
    val noiseMode: NoiseMode,
    val eqPreset: EqPreset,
    val customEqId: String?,
    val bassBoost: BassBoost,
    val lowLag: Boolean,
    val gestures: List<GestureSlot>,
)

data class RuleTrigger(
    val type: RuleTriggerType,
    val packageName: String? = null,
    val startMinute: Int? = null,
    val endMinute: Int? = null,
    /** 0 = Sunday .. 6 = Saturday. Empty = every day. */
    val days: List<Int> = emptyList(),
    val batteryPercent: Int? = null,
)

data class Rule(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val trigger: RuleTrigger,
    val modeId: String,
)

data class RuleInput(
    val name: String,
    val enabled: Boolean,
    val trigger: RuleTrigger,
    val modeId: String,
)

// ------------------------------------------------------------ system

data class InstalledApp(val packageName: String, val label: String)

data class PermissionStatus(
    val bluetoothConnect: Boolean,
    val notifications: Boolean,
    val usageAccess: Boolean,
)

data class DebugFrame(
    val timestamp: Long,
    val direction: FrameDirection,
    val hex: String,
    val command: String,
    val note: String,
)

// ------------------------------------------------------------ M6 voice gesture

/**
 * [handler] is for the normal voice-command intent, [lockedHandler] for the hands-free one
 * Android sends while the phone is locked. Labels name the other app when status is OTHER.
 */
data class VoiceGestureSettings(
    val action: VoiceGestureAction,
    val handler: VoiceHandlerStatus,
    val handlerLabel: String?,
    val lockedHandler: VoiceHandlerStatus,
    val lockedHandlerLabel: String?,
)
