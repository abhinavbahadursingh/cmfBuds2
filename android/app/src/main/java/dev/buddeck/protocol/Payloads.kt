package dev.buddeck.protocol

import dev.buddeck.core.AncLevel
import dev.buddeck.core.BassBoost
import dev.buddeck.core.Battery
import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.Ear
import dev.buddeck.core.EqPreset
import dev.buddeck.core.Gesture
import dev.buddeck.core.GestureAction
import dev.buddeck.core.GestureSlot
import dev.buddeck.core.NoiseMode

/** Byte codes and payload encoders/decoders from the brief. Pure functions, unit tested. */
object Payloads {

    // ------------------------------------------------------------ codes

    /**
     * ANC is 0x01, not the brief's 0x04. On real CMF Buds 2a the buds' own tap-and-hold gesture
     * reports 0x01 for noise cancelling, and 0x04 (probably adaptive/low ANC) sounded like Off.
     */
    val NOISE_CODE = mapOf(NoiseMode.OFF to 0x05, NoiseMode.ANC to 0x01, NoiseMode.TRANSPARENCY to 0x07)

    val EQ_PRESET_CODE = mapOf(
        EqPreset.DIRAC to 0x07, EqPreset.ROCK to 0x01, EqPreset.ELECTRONIC to 0x02, EqPreset.POP to 0x03,
        EqPreset.ENHANCE_VOCALS to 0x04, EqPreset.CLASSICAL to 0x05, EqPreset.CUSTOM to 0x06,
    )

    val EAR_CODE = mapOf(Ear.LEFT to 0x02, Ear.RIGHT to 0x03)

    val GESTURE_CODE = mapOf(
        Gesture.DOUBLE_TAP to 0x02, Gesture.TRIPLE_TAP to 0x03,
        Gesture.TAP_AND_HOLD to 0x07, Gesture.DOUBLE_TAP_AND_HOLD to 0x09,
    )

    val ACTION_CODE = mapOf(
        GestureAction.NONE to 0x01, GestureAction.PLAY_PAUSE to 0x02, GestureAction.PREVIOUS to 0x08,
        GestureAction.NEXT to 0x09, GestureAction.VOICE_ASSISTANT to 0x0B,
        GestureAction.VOLUME_UP to 0x12, GestureAction.VOLUME_DOWN to 0x13,
        GestureAction.NOISE_CYCLE_ALL to 0x0A, GestureAction.NOISE_CYCLE_ANC_TRANSPARENCY to 0x16,
        GestureAction.NOISE_CYCLE_OFF_ANC to 0x14, GestureAction.NOISE_CYCLE_OFF_TRANSPARENCY to 0x15,
    )

    /** Actions the official app offers per gesture. Others need the Experimental switch. */
    val OFFICIAL_ACTIONS: Map<Gesture, Set<GestureAction>> = mapOf(
        Gesture.DOUBLE_TAP to setOf(
            GestureAction.PLAY_PAUSE, GestureAction.PREVIOUS, GestureAction.NEXT,
            GestureAction.VOICE_ASSISTANT, GestureAction.NONE,
        ),
        Gesture.TRIPLE_TAP to setOf(
            GestureAction.PREVIOUS, GestureAction.NEXT, GestureAction.VOICE_ASSISTANT, GestureAction.NONE,
        ),
        Gesture.TAP_AND_HOLD to setOf(
            GestureAction.NOISE_CYCLE_ALL, GestureAction.NOISE_CYCLE_ANC_TRANSPARENCY,
            GestureAction.NOISE_CYCLE_OFF_ANC, GestureAction.NOISE_CYCLE_OFF_TRANSPARENCY,
            GestureAction.VOICE_ASSISTANT, GestureAction.NONE,
        ),
        Gesture.DOUBLE_TAP_AND_HOLD to setOf(
            GestureAction.VOLUME_UP, GestureAction.VOLUME_DOWN, GestureAction.VOICE_ASSISTANT, GestureAction.NONE,
        ),
    )

    private fun <K> Map<K, Int>.keyFor(code: Int, what: String): K =
        entries.firstOrNull { it.value == code }?.key
            ?: throw BudDeckException(BudDeckErrorCode.PROTOCOL_ERROR, "Unknown $what code 0x%02x".format(code))

    private fun ByteArray.u8(i: Int): Int {
        if (i >= size) throw BudDeckException(BudDeckErrorCode.PROTOCOL_ERROR, "Payload too short: ${hex()}")
        return this[i].toInt() and 0xFF
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    // ------------------------------------------------------------ model

    /** Reply to C01C: first two bytes `85 B1` -> "B185". */
    fun decodeModelId(payload: ByteArray): String =
        "%02X%02X".format(payload.u8(1), payload.u8(0))

    const val MODEL_ID_2A = "B185"

    // ------------------------------------------------------------ battery

    /** count, then (id, value) pairs. id 2 left, 3 right, 4 case. bit 7 charging, low 7 bits percent. */
    fun decodeBattery(payload: ByteArray): Battery {
        val count = payload.u8(0)
        var battery = Battery()
        for (i in 0 until count) {
            val id = payload.u8(1 + i * 2)
            val value = payload.u8(2 + i * 2)
            val level = BatteryLevel(percent = (value and 0x7F).coerceAtMost(100), charging = value and 0x80 != 0)
            battery = when (id) {
                2 -> battery.copy(left = level)
                3 -> battery.copy(right = level)
                4 -> battery.copy(case = level)
                else -> battery
            }
        }
        return battery
    }

    // ------------------------------------------------------------ noise

    fun encodeNoise(mode: NoiseMode): ByteArray = bytes(0x01, NOISE_CODE.getValue(mode), 0x00)

    /**
     * ANC strength codes, written with the same `[01, code, 00]` noise command. Not in the brief.
     * 01 is what the buds' own gesture selects; 02-04 follow Nothing's protocol and are accepted
     * and read back by CMF Buds 2a (fw 1.0.1.60). Whether they sound different is checked by ear.
     */
    val ANC_LEVEL_CODE = mapOf(
        AncLevel.STRONG to 0x01, AncLevel.MEDIUM to 0x02, AncLevel.LIGHT to 0x03, AncLevel.ADAPTIVE to 0x04,
    )

    /**
     * CMF Buds 2a have one ANC strength. They accept and read back 02-04, but the user heard no
     * difference from 01 (and 04 sounded like Off), so only STRONG may be written.
     */
    val SUPPORTED_ANC_LEVELS: Set<AncLevel> = setOf(AncLevel.STRONG)

    fun requireSupported(level: AncLevel) {
        if (level !in SUPPORTED_ANC_LEVELS) {
            throw BudDeckException(BudDeckErrorCode.UNSUPPORTED, "CMF Buds 2a have one noise cancelling strength")
        }
    }

    fun encodeAncLevel(level: AncLevel): ByteArray = bytes(0x01, ANC_LEVEL_CODE.getValue(level), 0x00)

    /** Mode plus, when the mode is ANC, its strength. */
    data class NoiseReading(val mode: NoiseMode, val ancLevel: AncLevel?)

    fun decodeNoiseReading(payload: ByteArray): NoiseReading {
        val code = if (payload.size >= 6) payload.u8(4) else payload.u8(1)
        val level = ANC_LEVEL_CODE.entries.firstOrNull { it.value == code }?.key
        return if (level != null) NoiseReading(NoiseMode.ANC, level)
        else NoiseReading(NOISE_CODE.keyFor(code, "noise mode"), null)
    }

    /**
     * The brief says the mode is byte 1 of a 3-byte read. Real CMF Buds 2a (fw 1.0.1.60) send
     * 6 bytes, `02 | 01 00 | 01 <mode> 00`, so the mode is byte 4. Codes 01-04 are ANC variants
     * (01 is what the buds' own gesture sets), all reported as ANC.
     */
    fun decodeNoise(payload: ByteArray): NoiseMode = decodeNoiseReading(payload).mode

    // ------------------------------------------------------------ EQ preset (M2)

    fun encodeEqPreset(preset: EqPreset): ByteArray = bytes(EQ_PRESET_CODE.getValue(preset), 0x00)

    fun decodeEqPresetCode(code: Int): EqPreset = EQ_PRESET_CODE.keyFor(code, "EQ preset")

    // ------------------------------------------------------------ bass, low lag (M2)

    /** `[on 01 / off 00, level x 2]` */
    fun encodeBass(bass: BassBoost): ByteArray = bytes(if (bass.enabled) 0x01 else 0x00, bass.level * 2)

    /** `[on 01 / off 02, 00]` */
    fun encodeLowLag(enabled: Boolean): ByteArray = bytes(if (enabled) 0x01 else 0x02, 0x00)

    // ------------------------------------------------------------ gestures (M2)

    /** Write one slot: `[01, ear, 01, gesture, action]`. */
    fun encodeGesture(slot: GestureSlot): ByteArray = bytes(
        0x01,
        EAR_CODE.getValue(slot.ear),
        0x01,
        GESTURE_CODE.getValue(slot.gesture),
        ACTION_CODE.getValue(slot.action),
    )

    /** count, then 4 bytes per slot: `ear, 01, gesture, action`. Unknown slots are skipped. */
    fun decodeGestures(payload: ByteArray): List<GestureSlot> {
        val count = payload.u8(0)
        return (0 until count).mapNotNull { i ->
            val base = 1 + i * 4
            val ear = EAR_CODE.entries.firstOrNull { it.value == payload.u8(base) }?.key
            val gesture = GESTURE_CODE.entries.firstOrNull { it.value == payload.u8(base + 2) }?.key
            val action = ACTION_CODE.entries.firstOrNull { it.value == payload.u8(base + 3) }?.key
            if (ear != null && gesture != null && action != null) GestureSlot(ear, gesture, action) else null
        }
    }

    fun encodeGestureTable(slots: List<GestureSlot>): ByteArray {
        val out = ByteArray(1 + slots.size * 4)
        out[0] = slots.size.toByte()
        slots.forEachIndexed { i, s ->
            out[1 + i * 4] = EAR_CODE.getValue(s.ear).toByte()
            out[2 + i * 4] = 0x01
            out[3 + i * 4] = GESTURE_CODE.getValue(s.gesture).toByte()
            out[4 + i * 4] = ACTION_CODE.getValue(s.action).toByte()
        }
        return out
    }

    // ------------------------------------------------------------ find my buds (M2)

    /** `[02 left / 03 right, 01 start / 00 stop]` */
    fun encodeFindBuds(ear: Ear, ring: Boolean): ByteArray = bytes(EAR_CODE.getValue(ear), if (ring) 0x01 else 0x00)

    // ------------------------------------------------------------ firmware

    fun decodeFirmware(payload: ByteArray): String =
        payload.toString(Charsets.US_ASCII).trim { it <= ' ' || it == '\u0000' }
}
