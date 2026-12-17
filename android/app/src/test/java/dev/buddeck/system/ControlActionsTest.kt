package dev.buddeck.system

import dev.buddeck.core.Backend
import dev.buddeck.core.BudDeckController
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.DebugLog
import dev.buddeck.core.NoiseMode
import dev.buddeck.core.RuleInput
import dev.buddeck.core.RuleTrigger
import dev.buddeck.core.RuleTriggerType
import dev.buddeck.core.TransportMode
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
import org.junit.Test

/** Tiles, widget and notification buttons, run against the in-memory fakes. */
class ControlActionsTest {

    private class Fixture(scope: CoroutineScope) {
        val buds = FakeBudsRepository(latencyMs = 0)
        val modes = InMemoryModeStore()
        val rules = InMemoryRulesEngine()
        val controller = BudDeckController(
            scope = scope,
            initialTransport = TransportMode.FAKE,
            backendFor = { Backend(TransportMode.FAKE, buds, InMemoryCustomEqStore(), modes, rules) },
            debugLog = DebugLog(),
        )
        var connectCalls = 0
        val actions = ControlActions(controller) {
            connectCalls++
            controller.connect()
        }
    }

    @Test
    fun setNoiseReturnsReadBackValue() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        val result = f.actions.run(ControlCommand.SetNoise(NoiseMode.TRANSPARENCY))
        assertEquals(ControlResult.Done("Transparency"), result)
        assertEquals(NoiseMode.TRANSPARENCY, f.buds.state.value.noiseMode)
    }

    @Test
    fun cycleNoiseGoesOffAncTransparencyOff() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        f.actions.run(ControlCommand.SetNoise(NoiseMode.OFF))
        val seen = (1..3).map {
            f.actions.run(ControlCommand.CycleNoise)
            f.buds.state.value.noiseMode
        }
        assertEquals(listOf(NoiseMode.ANC, NoiseMode.TRANSPARENCY, NoiseMode.OFF), seen)
    }

    @Test
    fun toggleLowLagFlipsTheCurrentValue() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        assertEquals(false, f.buds.state.value.lowLag)
        assertEquals(ControlResult.Done("Low lag on"), f.actions.run(ControlCommand.ToggleLowLag))
        assertEquals(true, f.buds.state.value.lowLag)
        assertEquals(ControlResult.Done("Low lag off"), f.actions.run(ControlCommand.ToggleLowLag))
        assertEquals(false, f.buds.state.value.lowLag)
    }

    @Test
    fun applyModeSetsActiveMode() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        val result = f.actions.run(ControlCommand.ApplyMode("example-gaming"))
        assertEquals(ControlResult.Done("Gaming"), result)
        assertEquals("example-gaming", f.controller.snapshot().activeModeId)
        assertEquals(true, f.buds.state.value.lowLag)
    }

    @Test
    fun unknownModeFailsWithNotFoundAndWritesNothing() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        val before = f.buds.state.value
        val result = f.actions.run(ControlCommand.ApplyMode("deleted"))
        assertEquals(BudDeckErrorCode.NOT_FOUND, (result as ControlResult.Failed).code)
        assertEquals(before, f.buds.state.value)
    }

    @Test
    fun manualChangeFromATileClearsModeAndPausesRules() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        f.controller.createRule(
            RuleInput("Any", true, RuleTrigger(RuleTriggerType.BUDS_CONNECTED), "example-office"),
        )
        f.actions.run(ControlCommand.ApplyMode("example-commute"))
        f.controller.setRulesPaused(false)
        f.actions.run(ControlCommand.CycleNoise)
        val state = f.controller.snapshot()
        assertNull(state.activeModeId)
        assertTrue(state.rulesPaused)
    }

    @Test
    fun controlsFailWhenDisconnectedWithoutWriting() = runTest {
        val f = Fixture(backgroundScope)
        for (command in listOf(
            ControlCommand.SetNoise(NoiseMode.OFF),
            ControlCommand.CycleNoise,
            ControlCommand.ToggleLowLag,
            ControlCommand.ApplyMode("example-gaming"),
        )) {
            val result = f.actions.run(command)
            assertEquals(command.toString(), ControlResult.Failed(BudDeckErrorCode.NOT_CONNECTED, "Buds not connected"), result)
        }
        assertFalse(f.buds.state.value.isConnected)
        assertNull(f.buds.state.value.noiseMode)
        assertEquals(0, f.connectCalls)
    }

    @Test
    fun connectCommandConnects() = runTest {
        val f = Fixture(backgroundScope)
        assertEquals(ControlResult.Done("Connected"), f.actions.run(ControlCommand.Connect))
        assertEquals(1, f.connectCalls)
        assertTrue(f.controller.snapshot().isConnected)
    }

    @Test
    fun rejectedWriteBecomesAShortMessage() = runTest {
        val f = Fixture(backgroundScope)
        f.controller.connect()
        f.buds.failNextWrite = BudDeckErrorCode.WRITE_REJECTED
        val result = f.actions.run(ControlCommand.SetNoise(NoiseMode.OFF))
        assertEquals(ControlResult.Failed(BudDeckErrorCode.WRITE_REJECTED, "Buds refused the change"), result)
        assertEquals(NoiseMode.ANC, f.buds.state.value.noiseMode)
    }

    @Test
    fun commandsRoundTripThroughIntentActions() {
        val all = NoiseMode.entries.map { ControlCommand.SetNoise(it) } + listOf(
            ControlCommand.CycleNoise,
            ControlCommand.ToggleLowLag,
            ControlCommand.ApplyMode("example-office"),
            ControlCommand.Connect,
        )
        for (command in all) {
            val (action, arg) = command.toAction()
            assertEquals(command, ControlCommand.fromAction(action, arg))
        }
        assertEquals(all.size, all.map { it.requestCode }.toSet().size)
    }

    @Test
    fun malformedActionsAreIgnored() {
        assertNull(ControlCommand.fromAction(null, null))
        assertNull(ControlCommand.fromAction("android.appwidget.action.APPWIDGET_UPDATE", null))
        assertNull(ControlCommand.fromAction(ControlCommand.ACTION_SET_NOISE, "loud"))
        assertNull(ControlCommand.fromAction(ControlCommand.ACTION_SET_NOISE, null))
        assertNull(ControlCommand.fromAction(ControlCommand.ACTION_APPLY_MODE, ""))
    }
}
