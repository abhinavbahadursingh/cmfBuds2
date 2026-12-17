package dev.buddeck.bridge

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.ReadableType
import com.facebook.react.bridge.WritableArray
import com.facebook.react.bridge.WritableMap
import dev.buddeck.core.BassBoost
import dev.buddeck.core.Battery
import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.BudState
import dev.buddeck.core.CustomEq
import dev.buddeck.core.CustomEqInput
import dev.buddeck.core.DebugFrame
import dev.buddeck.core.EqBands
import dev.buddeck.core.GestureSlot
import dev.buddeck.core.InstalledApp
import dev.buddeck.core.Mode
import dev.buddeck.core.ModeInput
import dev.buddeck.core.PairedDevice
import dev.buddeck.core.PermissionStatus
import dev.buddeck.core.Rule
import dev.buddeck.core.RuleInput
import dev.buddeck.core.RuleTrigger
import dev.buddeck.core.VoiceGestureSettings
import dev.buddeck.core.parseWire

// SHARED. Kotlin model <-> JS objects. Field names must match src/native/NativeBudDeck.ts exactly.

// ------------------------------------------------------------ to JS

fun <T> List<T>.toArray(item: (T) -> WritableMap): WritableArray =
    Arguments.createArray().also { arr -> forEach { arr.pushMap(item(it)) } }

private fun WritableMap.putNullableMap(key: String, value: WritableMap?) =
    if (value == null) putNull(key) else putMap(key, value)

private fun WritableMap.putNullableString(key: String, value: String?) =
    if (value == null) putNull(key) else putString(key, value)

private fun WritableMap.putNullableBoolean(key: String, value: Boolean?) =
    if (value == null) putNull(key) else putBoolean(key, value)

private fun WritableMap.putNullableInt(key: String, value: Int?) =
    if (value == null) putNull(key) else putInt(key, value)

fun VoiceGestureSettings.toMap(): WritableMap = Arguments.createMap().apply {
    putString("action", action.wire)
    putString("handler", handler.wire)
    putNullableString("handlerLabel", handlerLabel)
    putString("lockedHandler", lockedHandler.wire)
    putNullableString("lockedHandlerLabel", lockedHandlerLabel)
}

fun BatteryLevel.toMap(): WritableMap = Arguments.createMap().apply {
    putInt("percent", percent)
    putBoolean("charging", charging)
}

fun Battery.toMap(): WritableMap = Arguments.createMap().apply {
    putNullableMap("left", left?.toMap())
    putNullableMap("right", right?.toMap())
    putNullableMap("case", case?.toMap())
}

fun EqBands.toMap(): WritableMap = Arguments.createMap().apply {
    putDouble("bass", bass)
    putDouble("mid", mid)
    putDouble("treble", treble)
}

fun BassBoost.toMap(): WritableMap = Arguments.createMap().apply {
    putBoolean("enabled", enabled)
    putInt("level", level)
}

fun GestureSlot.toMap(): WritableMap = Arguments.createMap().apply {
    putString("ear", ear.wire)
    putString("gesture", gesture.wire)
    putString("action", action.wire)
}

fun PairedDevice.toMap(): WritableMap = Arguments.createMap().apply {
    putString("address", address)
    putString("name", name)
    putBoolean("connected", connected)
}

fun BudState.toMap(): WritableMap = Arguments.createMap().apply {
    putString("connection", connection.wire)
    putString("transport", transport.wire)
    putNullableString("deviceName", deviceName)
    putNullableString("deviceAddress", deviceAddress)
    putNullableString("modelId", modelId)
    putNullableString("firmwareVersion", firmwareVersion)
    putMap("battery", battery.toMap())
    putNullableString("noiseMode", noiseMode?.wire)
    putNullableString("ancLevel", ancLevel?.wire)
    putNullableString("eqPreset", eqPreset?.wire)
    putNullableMap("customEq", customEq?.toMap())
    putNullableMap("bassBoost", bassBoost?.toMap())
    putNullableBoolean("lowLag", lowLag)
    putArray("gestures", gestures.toArray { it.toMap() })
    putNullableBoolean("dualConnection", dualConnection)
    putArray("pairedDevices", pairedDevices.toArray { it.toMap() })
    putBoolean("experimentalGestures", experimentalGestures)
    putBoolean("hasOriginalBackup", hasOriginalBackup)
    putNullableString("activeModeId", activeModeId)
    putBoolean("rulesPaused", rulesPaused)
}

fun CustomEq.toMap(): WritableMap = Arguments.createMap().apply {
    putString("id", id)
    putString("name", name)
    putMap("bands", bands.toMap())
}

fun Mode.toMap(): WritableMap = Arguments.createMap().apply {
    putString("id", id)
    putString("name", name)
    putBoolean("builtIn", builtIn)
    putString("noiseMode", noiseMode.wire)
    putString("eqPreset", eqPreset.wire)
    putNullableString("customEqId", customEqId)
    putMap("bassBoost", bassBoost.toMap())
    putBoolean("lowLag", lowLag)
    putArray("gestures", gestures.toArray { it.toMap() })
}

fun RuleTrigger.toMap(): WritableMap = Arguments.createMap().apply {
    putString("type", type.wire)
    putNullableString("packageName", packageName)
    putNullableInt("startMinute", startMinute)
    putNullableInt("endMinute", endMinute)
    putArray("days", Arguments.createArray().also { arr -> days.forEach { arr.pushInt(it) } })
    putNullableInt("batteryPercent", batteryPercent)
}

fun Rule.toMap(): WritableMap = Arguments.createMap().apply {
    putString("id", id)
    putString("name", name)
    putBoolean("enabled", enabled)
    putMap("trigger", trigger.toMap())
    putString("modeId", modeId)
}

fun InstalledApp.toMap(): WritableMap = Arguments.createMap().apply {
    putString("packageName", packageName)
    putString("label", label)
}

fun PermissionStatus.toMap(): WritableMap = Arguments.createMap().apply {
    putBoolean("bluetoothConnect", bluetoothConnect)
    putBoolean("notifications", notifications)
    putBoolean("usageAccess", usageAccess)
}

fun DebugFrame.toMap(): WritableMap = Arguments.createMap().apply {
    putDouble("timestamp", timestamp.toDouble())
    putString("direction", direction.wire)
    putString("hex", hex)
    putString("command", command)
    putString("note", note)
}

// ------------------------------------------------------------ from JS

private fun bad(msg: String): Nothing = throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, msg)

private fun ReadableMap.str(key: String): String =
    if (hasKey(key) && !isNull(key)) getString(key) ?: bad("$key missing") else bad("$key missing")

private fun ReadableMap.strOrNull(key: String): String? =
    if (hasKey(key) && !isNull(key)) getString(key) else null

private fun ReadableMap.num(key: String): Double =
    if (hasKey(key) && !isNull(key)) getDouble(key) else bad("$key missing")

private fun ReadableMap.intOrNull(key: String): Int? =
    if (hasKey(key) && !isNull(key)) getDouble(key).toInt() else null

private fun ReadableMap.bool(key: String): Boolean =
    if (hasKey(key) && !isNull(key)) getBoolean(key) else bad("$key missing")

private fun ReadableMap.map(key: String): ReadableMap =
    if (hasKey(key) && !isNull(key)) getMap(key) ?: bad("$key missing") else bad("$key missing")

private fun ReadableMap.array(key: String): ReadableArray =
    if (hasKey(key) && !isNull(key)) getArray(key) ?: bad("$key missing") else bad("$key missing")

fun ReadableArray.strings(): List<String> = (0 until size()).map {
    if (getType(it) != ReadableType.String) bad("Expected strings")
    getString(it) ?: bad("Expected strings")
}

fun ReadableMap.toEqBands(): EqBands = EqBands(num("bass"), num("mid"), num("treble"))

fun ReadableMap.toBassBoost(): BassBoost = BassBoost(bool("enabled"), num("level").toInt())

fun ReadableMap.toGestureSlot(): GestureSlot =
    GestureSlot(parseWire(str("ear")), parseWire(str("gesture")), parseWire(str("action")))

fun ReadableMap.toCustomEqInput(): CustomEqInput = CustomEqInput(str("name"), map("bands").toEqBands())

fun ReadableMap.toModeInput(): ModeInput {
    val slots = array("gestures")
    return ModeInput(
        name = str("name"),
        noiseMode = parseWire(str("noiseMode")),
        eqPreset = parseWire(str("eqPreset")),
        customEqId = strOrNull("customEqId"),
        bassBoost = map("bassBoost").toBassBoost(),
        lowLag = bool("lowLag"),
        gestures = (0 until slots.size()).map { slots.getMap(it)?.toGestureSlot() ?: bad("gesture slot $it") },
    )
}

fun ReadableMap.toRuleTrigger(): RuleTrigger {
    val days = if (hasKey("days") && !isNull("days")) array("days") else null
    return RuleTrigger(
        type = parseWire(str("type")),
        packageName = strOrNull("packageName"),
        startMinute = intOrNull("startMinute"),
        endMinute = intOrNull("endMinute"),
        days = days?.let { d -> (0 until d.size()).map { d.getDouble(it).toInt() } }.orEmpty(),
        batteryPercent = intOrNull("batteryPercent"),
    )
}

fun ReadableMap.toRuleInput(): RuleInput = RuleInput(
    name = str("name"),
    enabled = bool("enabled"),
    trigger = map("trigger").toRuleTrigger(),
    modeId = str("modeId"),
)
