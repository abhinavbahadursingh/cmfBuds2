package dev.buddeck.modes

import dev.buddeck.core.BassBoost
import dev.buddeck.core.CustomEq
import dev.buddeck.core.EqBands
import dev.buddeck.core.GestureSlot
import dev.buddeck.core.Mode
import dev.buddeck.core.Rule
import dev.buddeck.core.RuleTrigger
import dev.buddeck.core.parseWire
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON for the saved lists. Enums are stored by their bridge `wire` names, so the files read
 * the same as the TypeScript types. Every file carries a `version` for later migrations.
 * Owner: modes and rules.
 */
object StoreCodec {
    const val VERSION = 1

    // ------------------------------------------------------------ custom EQs

    fun encodeEqs(eqs: List<CustomEq>): String = doc("eqs", JSONArray(eqs.map { eq ->
        JSONObject().put("id", eq.id).put("name", eq.name).put("bands", bands(eq.bands))
    }))

    fun decodeEqs(text: String): List<CustomEq> = items(text, "eqs").map { o ->
        CustomEq(o.getString("id"), o.getString("name"), bands(o.getJSONObject("bands")))
    }

    private fun bands(b: EqBands) = JSONObject().put("bass", b.bass).put("mid", b.mid).put("treble", b.treble)

    private fun bands(o: JSONObject) = EqBands(o.getDouble("bass"), o.getDouble("mid"), o.getDouble("treble"))

    // ------------------------------------------------------------ modes

    data class ModesFile(val modes: List<Mode>, val activeModeId: String?)

    fun encodeModes(file: ModesFile): String {
        val root = JSONObject(doc("modes", JSONArray(file.modes.map(::mode))))
        file.activeModeId?.let { root.put("activeModeId", it) }
        return root.toString()
    }

    fun decodeModes(text: String): ModesFile {
        val root = JSONObject(text)
        val modes = items(text, "modes").map { o ->
            Mode(
                id = o.getString("id"),
                name = o.getString("name"),
                builtIn = o.optBoolean("builtIn", false),
                noiseMode = parseWire(o.getString("noiseMode")),
                eqPreset = parseWire(o.getString("eqPreset")),
                customEqId = o.optStringOrNull("customEqId"),
                bassBoost = BassBoost(o.getJSONObject("bassBoost").getBoolean("enabled"), o.getJSONObject("bassBoost").getInt("level")),
                lowLag = o.getBoolean("lowLag"),
                gestures = o.getJSONArray("gestures").objects().map { g ->
                    GestureSlot(parseWire(g.getString("ear")), parseWire(g.getString("gesture")), parseWire(g.getString("action")))
                },
            )
        }
        return ModesFile(modes, root.optStringOrNull("activeModeId"))
    }

    private fun mode(m: Mode) = JSONObject()
        .put("id", m.id).put("name", m.name).put("builtIn", m.builtIn)
        .put("noiseMode", m.noiseMode.wire).put("eqPreset", m.eqPreset.wire)
        .put("customEqId", m.customEqId ?: JSONObject.NULL)
        .put("bassBoost", JSONObject().put("enabled", m.bassBoost.enabled).put("level", m.bassBoost.level))
        .put("lowLag", m.lowLag)
        .put("gestures", JSONArray(m.gestures.map { g ->
            JSONObject().put("ear", g.ear.wire).put("gesture", g.gesture.wire).put("action", g.action.wire)
        }))

    // ------------------------------------------------------------ rules

    data class RulesFile(val rules: List<Rule>, val userPaused: Boolean)

    fun encodeRules(file: RulesFile): String =
        JSONObject(doc("rules", JSONArray(file.rules.map(::rule)))).put("userPaused", file.userPaused).toString()

    fun decodeRules(text: String): RulesFile {
        val rules = items(text, "rules").map { o ->
            val t = o.getJSONObject("trigger")
            Rule(
                id = o.getString("id"),
                name = o.getString("name"),
                enabled = o.getBoolean("enabled"),
                modeId = o.getString("modeId"),
                trigger = RuleTrigger(
                    type = parseWire(t.getString("type")),
                    packageName = t.optStringOrNull("packageName"),
                    startMinute = t.optIntOrNull("startMinute"),
                    endMinute = t.optIntOrNull("endMinute"),
                    days = t.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty(),
                    batteryPercent = t.optIntOrNull("batteryPercent"),
                ),
            )
        }
        return RulesFile(rules, JSONObject(text).optBoolean("userPaused", false))
    }

    private fun rule(r: Rule): JSONObject {
        val t = r.trigger
        val trigger = JSONObject().put("type", t.type.wire).put("days", JSONArray(t.days))
        t.packageName?.let { trigger.put("packageName", it) }
        t.startMinute?.let { trigger.put("startMinute", it) }
        t.endMinute?.let { trigger.put("endMinute", it) }
        t.batteryPercent?.let { trigger.put("batteryPercent", it) }
        return JSONObject().put("id", r.id).put("name", r.name).put("enabled", r.enabled)
            .put("modeId", r.modeId).put("trigger", trigger)
    }

    // ------------------------------------------------------------ helpers

    private fun doc(key: String, items: JSONArray) = JSONObject().put("version", VERSION).put(key, items).toString()

    private fun items(text: String, key: String): List<JSONObject> = JSONObject(text).getJSONArray(key).objects()

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)

    private fun JSONObject.optIntOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else getInt(key)
}
