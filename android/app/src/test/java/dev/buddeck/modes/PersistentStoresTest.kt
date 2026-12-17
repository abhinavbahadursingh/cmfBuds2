package dev.buddeck.modes

import dev.buddeck.core.BassBoost
import dev.buddeck.core.Battery
import dev.buddeck.core.CustomEqInput
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.EqBands
import dev.buddeck.core.EqPreset
import dev.buddeck.core.NoiseMode
import dev.buddeck.core.RuleContext
import dev.buddeck.core.RuleInput
import dev.buddeck.core.RuleTrigger
import dev.buddeck.core.RuleTriggerType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersistentStoresTest {

    @Test
    fun customEqsSurviveRestart() = runTest {
        val file = MemoryTextFile()
        val store = PersistentCustomEqStore(file)
        val a = store.create(CustomEqInput("Warm", EqBands(3.0, 0.0, -2.0)))
        store.create(CustomEqInput("Bright", EqBands(-1.0, 0.0, 4.5)))
        store.update(a.id, CustomEqInput("Warmer", EqBands(4.0, 0.0, -2.0)))

        val reopened = PersistentCustomEqStore(file)
        assertEquals(store.list(), reopened.list())
        assertEquals("Warmer", reopened.get(a.id).name)
        reopened.delete(a.id)
        assertEquals(listOf("Bright"), PersistentCustomEqStore(file).list().map { it.name })
    }

    @Test
    fun modesSeededOnceThenSaved() = runTest {
        val file = MemoryTextFile()
        val store = PersistentModeStore(file)
        assertEquals(DefaultModes.exampleModes(), store.list())
        assertNotNull(file.text) // seeded examples are written, so deleting one sticks

        val commute = store.list().first()
        store.delete(commute.id)
        val mine = store.create(
            commute.toModeInputCopy(name = "Gym", noise = NoiseMode.TRANSPARENCY),
        )
        store.setActive(mine.id)

        val reopened = PersistentModeStore(file)
        assertEquals(store.list(), reopened.list())
        assertEquals(mine.id, reopened.activeModeId.value)
        assertFalse(reopened.list().any { it.id == commute.id })
    }

    @Test
    fun rulesAndUserPauseSurviveButManualPauseDoesNot() = runTest {
        val file = MemoryTextFile()
        val rules = PersistentRulesEngine(file)
        val r1 = rules.create(RuleInput("Low battery", true, RuleTrigger(RuleTriggerType.BATTERY_BELOW, batteryPercent = 20), "m1"))
        val r2 = rules.create(
            RuleInput("Evenings", true, RuleTrigger(RuleTriggerType.TIME_OF_DAY, startMinute = 1080, endMinute = 1380, days = listOf(1, 2)), "m2"),
        )
        rules.reorder(listOf(r2.id, r1.id))
        rules.onManualChange()
        assertTrue(rules.paused.value)

        val reopened = PersistentRulesEngine(file)
        assertEquals(rules.list(), reopened.list())
        assertFalse(reopened.paused.value) // manual pause ends on restart (= reconnect)

        reopened.setPaused(true)
        assertTrue(PersistentRulesEngine(file).paused.value)
        val ctx = RuleContext(null, 1100, 1, true, Battery())
        assertNull(PersistentRulesEngine(file).firstMatch(ctx))
        PersistentRulesEngine(file).setPaused(false)
        assertEquals(r2.id, PersistentRulesEngine(file).firstMatch(ctx)?.id)
    }

    @Test
    fun corruptFileIsSetAsideNotWiped() = runTest {
        val file = MemoryTextFile("{ not json")
        val store = PersistentCustomEqStore(file)
        assertEquals(emptyList<Any>(), store.list())
        assertEquals("{ not json", file.quarantined)
    }

    @Test
    fun codecKeepsEveryModeField() {
        val modes = DefaultModes.exampleModes().map { it.copy(customEqId = "eq-1", bassBoost = BassBoost(true, 4)) }
        val file = StoreCodec.ModesFile(modes, modes[1].id)
        assertEquals(file, StoreCodec.decodeModes(StoreCodec.encodeModes(file)))
        // Stored by bridge names, so the file reads like the TypeScript types.
        val first = org.json.JSONObject(StoreCodec.encodeModes(file)).getJSONArray("modes").getJSONObject(0)
        assertEquals(modes[0].eqPreset.wire, first.getString("eqPreset"))
    }
}

private fun dev.buddeck.core.Mode.toModeInputCopy(name: String, noise: NoiseMode) =
    dev.buddeck.core.ModeInput(name, noise, eqPreset, customEqId, bassBoost, lowLag, gestures)
