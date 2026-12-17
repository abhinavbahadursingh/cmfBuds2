package dev.buddeck.core

import dev.buddeck.fake.FakeBudsRepository
import dev.buddeck.fake.InMemoryCustomEqStore
import dev.buddeck.fake.InMemoryModeStore
import dev.buddeck.fake.InMemoryRulesEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The controller over the complete in-memory fakes: the behaviour M4/M5 must keep. */
class ControllerTest {

    private class Fixture(scope: CoroutineScope) {
        val buds = FakeBudsRepository(latencyMs = 0)
        val modes = InMemoryModeStore()
        val rules = InMemoryRulesEngine()
        val eqs = InMemoryCustomEqStore()
        val controller = BudDeckController(
            scope = scope,
            initialTransport = TransportMode.FAKE,
            backendFor = { Backend(TransportMode.FAKE, buds, eqs, modes, rules) },
            debugLog = DebugLog(),
        )
    }

    private val ctx = RuleContext(
        foregroundPackage = "com.example.game",
        minuteOfDay = 9 * 60,
        dayOfWeek = 1,
        budsConnected = true,
        battery = Battery(BatteryLevel(50, false), BatteryLevel(60, false), null),
    )

    @Test
    fun applyModeWritesOnlyDifferences() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        val gaming = f.modes.get("example-gaming")
        val plan = ModeApplier().plan(f.buds.state.value, gaming, null)
        // Fake starts in ANC with factory gestures: noise and gestures already match Gaming.
        assertTrue(plan.none { it is ModeApplier.Write.Noise || it is ModeApplier.Write.Slot })
        val state = f.controller.applyMode("example-gaming")
        assertEquals(EqPreset.ELECTRONIC, state.eqPreset)
        assertEquals(true, state.lowLag)
        assertEquals("example-gaming", state.activeModeId)
        assertTrue(ModeApplier().plan(f.buds.state.value, gaming, null).isEmpty())
    }

    @Test
    fun manualChangeClearsActiveModeAndPausesRules() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        f.controller.createRule(
            RuleInput("Games", true, RuleTrigger(RuleTriggerType.APP_FOREGROUND, packageName = "com.example.game"), "example-gaming"),
        )
        assertEquals("Games", f.controller.onRuleContext(ctx)?.name)
        assertEquals("example-gaming", f.controller.snapshot().activeModeId)

        f.controller.setNoiseMode(NoiseMode.TRANSPARENCY)
        val s = f.controller.snapshot()
        assertNull(s.activeModeId)
        assertTrue(s.rulesPaused)
        assertNull(f.controller.onRuleContext(ctx))

        f.controller.disconnect()
        f.controller.connect() // reconnect lifts the manual pause
        assertFalse(f.controller.snapshot().rulesPaused)
        assertEquals("Games", f.controller.onRuleContext(ctx)?.name)
    }

    @Test
    fun firstMatchWinsTopToBottom() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        val a = f.controller.createRule(
            RuleInput("Morning", true, RuleTrigger(RuleTriggerType.TIME_OF_DAY, startMinute = 8 * 60, endMinute = 10 * 60), "example-office"),
        )
        val b = f.controller.createRule(
            RuleInput("Low battery", true, RuleTrigger(RuleTriggerType.BATTERY_BELOW, batteryPercent = 55), "example-calls"),
        )
        assertEquals("Morning", f.rules.firstMatch(ctx)?.name)
        f.controller.reorderRules(listOf(b.id, a.id))
        assertEquals("Low battery", f.rules.firstMatch(ctx)?.name)
    }

    @Test
    fun timeWindowCrossesMidnight() {
        assertTrue(RuleMatcher.inWindow(23 * 60, 22 * 60, 6 * 60))
        assertTrue(RuleMatcher.inWindow(5 * 60, 22 * 60, 6 * 60))
        assertFalse(RuleMatcher.inWindow(12 * 60, 22 * 60, 6 * 60))
    }

    @Test
    fun officialGestureTableEnforcedUnlessExperimental() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        val volumeOnTriple = GestureSlot(Ear.LEFT, Gesture.TRIPLE_TAP, GestureAction.VOLUME_UP)
        try {
            f.controller.setGesture(volumeOnTriple)
            fail("expected INVALID_ARGUMENT")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.INVALID_ARGUMENT, e.code)
        }
        f.controller.setExperimentalGestures(true)
        assertEquals(volumeOnTriple, f.controller.setGesture(volumeOnTriple))
    }

    @Test
    fun createModeFromCurrentSavesCustomCurve() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        f.controller.setCustomEq(EqBands(2.0, -1.0, 3.0))
        val mode = f.controller.createModeFromCurrent("Mine")
        assertEquals(EqPreset.CUSTOM, mode.eqPreset)
        assertEquals(EqBands(2.0, -1.0, 3.0), f.eqs.get(mode.customEqId!!).bands)
    }

    @Test
    fun invalidInputsRejected() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        suspend fun expectInvalid(block: suspend () -> Unit) = try {
            block(); fail("expected INVALID_ARGUMENT")
        } catch (e: BudDeckException) {
            assertEquals(BudDeckErrorCode.INVALID_ARGUMENT, e.code)
        }
        expectInvalid { f.controller.setCustomEq(EqBands(7.0, 0.0, 0.0)) }
        expectInvalid { f.controller.setBassBoost(BassBoost(true, 6)) }
        expectInvalid {
            f.controller.createRule(RuleInput("x", true, RuleTrigger(RuleTriggerType.BATTERY_BELOW), "example-calls"))
        }
        expectInvalid {
            f.controller.createMode(DefaultModes.EXAMPLES[0].copy(gestures = DefaultModes.FACTORY_GESTURES.take(4)))
        }
    }

    @Test
    fun notImplementedSideEffectsDoNotBreakM1() = runTest {
        val buds = FakeBudsRepository(latencyMs = 0)
        val notBuilt = object : RulesEngine by InMemoryRulesEngine() {
            override suspend fun onManualChange() = notImplemented("M5", "Rules")
            override suspend fun onReconnect() = notImplemented("M5", "Rules")
        }
        val modes = object : ModeStore by InMemoryModeStore() {
            override suspend fun setActive(id: String?) = notImplemented("M4", "Modes")
        }
        val c = BudDeckController(
            backgroundScope, TransportMode.REAL,
            { Backend(TransportMode.REAL, buds, InMemoryCustomEqStore(), modes, notBuilt) }, DebugLog(),
        )
        c.connect()
        assertEquals(NoiseMode.OFF, c.setNoiseMode(NoiseMode.OFF))
    }
}
