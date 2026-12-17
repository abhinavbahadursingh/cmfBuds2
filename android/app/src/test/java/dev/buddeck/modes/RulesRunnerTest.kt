package dev.buddeck.modes

import dev.buddeck.core.Battery
import dev.buddeck.core.BatteryLevel
import dev.buddeck.core.BudState
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.DebugLog
import dev.buddeck.core.Rule
import dev.buddeck.core.RuleContext
import dev.buddeck.core.RuleTrigger
import dev.buddeck.core.RuleTriggerType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesRunnerTest {

    private val rule = Rule("r1", "Low battery", true, RuleTrigger(RuleTriggerType.BATTERY_BELOW, batteryPercent = 20), "m1")
    private val connected = BudState(connection = ConnectionStatus.CONNECTED)

    private fun ctx(s: BudState) = RuleContext(null, 600, 1, s.isConnected, s.battery)

    @Test
    fun checksOnConnectThenPeriodically() = runTest {
        val state = MutableStateFlow(BudState())
        val seen = mutableListOf<RuleContext>()
        val runner = RulesRunner(backgroundScope, state, { listOf(rule) }, { ctx(it) }, { seen += it; null }, DebugLog(), periodMs = 10_000)
        runner.start()
        runCurrent()
        assertEquals(0, seen.size) // not connected: nothing to do

        state.value = connected
        runCurrent()
        assertEquals(1, seen.size) // connecting wakes it at once

        advanceTimeBy(10_001)
        assertEquals(2, seen.size)

        state.update { it.copy(battery = Battery(left = BatteryLevel(15, false))) }
        runCurrent()
        assertEquals(3, seen.size) // battery change wakes it
        assertEquals(15, seen.last().battery.left?.percent)
        runner.stop()
    }

    @Test
    fun idleWithoutEnabledRules() = runTest {
        val state = MutableStateFlow(connected)
        var calls = 0
        val runner = RulesRunner(backgroundScope, state, { listOf(rule.copy(enabled = false)) }, { ctx(it) }, { calls++; null }, DebugLog())
        runner.start()
        advanceTimeBy(60_000)
        assertEquals(0, calls)
        runner.stop()
    }

    @Test
    fun errorIsLoggedAndRunnerKeepsGoing() = runTest {
        val state = MutableStateFlow(connected)
        val log = DebugLog()
        var calls = 0
        val runner = RulesRunner(
            backgroundScope, state, { listOf(rule) }, { ctx(it) },
            { calls++; if (calls == 1) error("buds busy") else null }, log, periodMs = 10_000,
        )
        runner.start()
        runCurrent()
        assertEquals(1, calls)
        advanceTimeBy(RulesRunner.ERROR_BACKOFF_MS + 10_001)
        assertTrue(calls >= 2)
        assertTrue(log.snapshot().any { it.note.contains("buds busy") })
        runner.stop()
    }
}
