package dev.buddeck.protocol

/**
 * Command ids from docs/CMF_Buds_2a_app_build_brief.md. Never add a write command that is
 * not in the brief: [Session] refuses to send anything outside [ALLOWED].
 */
object Commands {
    // Session start
    const val GET_PROTOCOL = 0xC001
    const val ACTIVATE = 0xF001
    const val GET_MODEL = 0xC01C

    // Battery
    const val GET_BATTERY = 0xC007
    const val EVT_BATTERY = 0xE001

    // Noise
    const val GET_NOISE = 0xC01E
    const val EVT_NOISE = 0xE003
    const val SET_NOISE = 0xF00F

    // EQ preset. The reference requests C01F but handles the 4050 reply: try C050 first.
    const val GET_EQ_PRESET = 0xC050
    const val GET_EQ_PRESET_ALT = 0xC01F
    const val SET_EQ_PRESET = 0xF01D

    // Custom EQ (unconfirmed on 2a)
    const val GET_CUSTOM_EQ = 0xC044
    const val SET_CUSTOM_EQ = 0xF041

    // Bass boost. 7051 is listed as an event in the brief, but it is also F051 with the top
    // bit cleared, i.e. the write reply. Treat it as a reply first.
    const val GET_BASS = 0xC04E
    const val EVT_BASS = 0x7051
    const val SET_BASS = 0xF051

    // Low lag (same caveat for 7040)
    const val GET_LOW_LAG = 0xC041
    const val EVT_LOW_LAG = 0x7040
    const val SET_LOW_LAG = 0xF040

    // Gestures
    const val GET_GESTURES = 0xC018
    const val SET_GESTURE = 0xF003

    // Dual connection and paired devices
    const val GET_DUAL_CONNECTION = 0xC027
    const val EVT_DUAL_CONNECTION = 0xE006
    const val SET_DUAL_CONNECTION = 0xF01A
    const val GET_PAIRED_DEVICES = 0xC028
    const val EVT_PAIRED_DEVICES = 0xE00E
    const val SET_PAIRED_DEVICE = 0xF01B

    // Other
    const val FIND_BUDS = 0xF002
    const val GET_FIRMWARE = 0xC042

    /** The only commands that may be sent. */
    val ALLOWED: Set<Int> = setOf(
        GET_PROTOCOL, ACTIVATE, GET_MODEL,
        GET_BATTERY, GET_NOISE, SET_NOISE,
        GET_EQ_PRESET, GET_EQ_PRESET_ALT, SET_EQ_PRESET,
        GET_CUSTOM_EQ, SET_CUSTOM_EQ,
        GET_BASS, SET_BASS, GET_LOW_LAG, SET_LOW_LAG,
        GET_GESTURES, SET_GESTURE,
        GET_DUAL_CONNECTION, SET_DUAL_CONNECTION, GET_PAIRED_DEVICES, SET_PAIRED_DEVICE,
        FIND_BUDS, GET_FIRMWARE,
    )

    private val NAMES = mapOf(
        GET_PROTOCOL to "get protocol", ACTIVATE to "activate", GET_MODEL to "get model",
        GET_BATTERY to "get battery", EVT_BATTERY to "battery event",
        GET_NOISE to "get noise", EVT_NOISE to "noise event", SET_NOISE to "set noise",
        GET_EQ_PRESET to "get EQ preset", GET_EQ_PRESET_ALT to "get EQ preset (alt)",
        SET_EQ_PRESET to "set EQ preset", GET_CUSTOM_EQ to "get custom EQ", SET_CUSTOM_EQ to "set custom EQ",
        GET_BASS to "get bass", EVT_BASS to "bass event/reply", SET_BASS to "set bass",
        GET_LOW_LAG to "get low lag", EVT_LOW_LAG to "low lag event/reply", SET_LOW_LAG to "set low lag",
        GET_GESTURES to "get gestures", SET_GESTURE to "set gesture",
        GET_DUAL_CONNECTION to "get dual connection", EVT_DUAL_CONNECTION to "dual connection event",
        SET_DUAL_CONNECTION to "set dual connection", GET_PAIRED_DEVICES to "get paired devices",
        EVT_PAIRED_DEVICES to "paired devices event", SET_PAIRED_DEVICE to "set paired device",
        FIND_BUDS to "find buds", GET_FIRMWARE to "get firmware",
    )

    fun name(command: Int): String =
        NAMES[command]
            ?: NAMES[command or 0x8000]?.let { "reply: $it" }
            ?: "%04X".format(command)
}
