package dev.buddeck.system

import dev.buddeck.core.Backend
import dev.buddeck.core.BudDeckController
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.DebugLog
import dev.buddeck.core.FrameDirection
import dev.buddeck.core.TransportMode
import dev.buddeck.core.VoiceGestureAction
import dev.buddeck.core.VoiceHandlerStatus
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

/** M6: what one voice-gesture trigger does, and how repeats are dropped. */
class VoiceGestureTest {

    private class FakeEffects : VoiceGestureEffects {
        val calls = mutableListOf<String>()
        var torch = false
        var nextModeError: BudDeckException? = null

        override fun playPause() {
            calls += "playPause"
        }

        override suspend fun nextMode(): String {
            calls += "nextMode"
            nextModeError?.let { throw it }
            return "Office"
        }

        override suspend fun toggleTorch(): Boolean {
            calls += "torch"
            torch = !torch
            return torch
        }
    }

    private class Fixture(var action: VoiceGestureAction = VoiceGestureAction.DEFAULT) {
        var now = 10_000L
        val effects = FakeEffects()
        val log = DebugLog()
        val handler = VoiceGestureHandler({ action }, effects, TriggerDebouncer(1_000) { now }, log)
    }

    private val screenOffLocked = VoiceTrigger("android.speech.action.VOICE_SEARCH_HANDS_FREE", screenOn = false, locked = true)
    private val screenOn = VoiceTrigger("android.intent.action.VOICE_COMMAND", screenOn = true, locked = false)

    // ------------------------------------------------------------------ action selection

    @Test
    fun defaultIsPlayPause() {
        assertEquals(VoiceGestureAction.PLAY_PAUSE, VoiceGestureAction.DEFAULT)
    }

    @Test
    fun eachSettingRunsOnlyItsEffect() = runTest {
        val expected = mapOf(
            VoiceGestureAction.PLAY_PAUSE to listOf("playPause"),
            VoiceGestureAction.NEXT_MODE to listOf("nextMode"),
            VoiceGestureAction.TOGGLE_TORCH to listOf("torch"),
            VoiceGestureAction.NOTHING to emptyList(),
        )
        for ((action, calls) in expected) {
            val f = Fixture(action)
            val outcome = f.handler.handle(screenOn)
            assertTrue("$action: $outcome", outcome is VoiceOutcome.Done)
            assertEquals(action, (outcome as VoiceOutcome.Done).action)
            assertEquals(calls, f.effects.calls)
        }
    }

    @Test
    fun settingIsReadOnEveryTrigger() = runTest {
        val f = Fixture(VoiceGestureAction.PLAY_PAUSE)
        f.handler.handle(screenOn)
        f.action = VoiceGestureAction.TOGGLE_TORCH
        f.now += 5_000
        f.handler.handle(screenOn)
        assertEquals(listOf("playPause", "torch"), f.effects.calls)
    }

    @Test
    fun torchAlternates() = runTest {
        val f = Fixture(VoiceGestureAction.TOGGLE_TORCH)
        val first = f.handler.handle(screenOn) as VoiceOutcome.Done
        f.now += 2_000
        val second = f.handler.handle(screenOn) as VoiceOutcome.Done
        assertEquals("torch on", first.detail)
        assertEquals("torch off", second.detail)
    }

    @Test
    fun failureIsQuietAndLoggedAsError() = runTest {
        val f = Fixture(VoiceGestureAction.NEXT_MODE)
        f.effects.nextModeError = BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Buds not reachable")
        val outcome = f.handler.handle(screenOffLocked)
        assertEquals(
            VoiceOutcome.Failed(VoiceGestureAction.NEXT_MODE, BudDeckErrorCode.NOT_CONNECTED, "Buds not reachable"),
            outcome,
        )
        val line = f.log.snapshot().single()
        assertEquals(FrameDirection.ERROR, line.direction)
        assertTrue(line.note, line.note.contains("NOT_CONNECTED Buds not reachable"))
    }

    @Test
    fun logLineHasActionResultScreenAndLock() = runTest {
        val f = Fixture()
        f.handler.handle(screenOffLocked)
        val line = f.log.snapshot().single()
        assertEquals(FrameDirection.INFO, line.direction)
        assertEquals(
            "Voice gesture: action=playPause result=ok: sent play/pause screen=off locked=yes intent=VOICE_SEARCH_HANDS_FREE",
            line.note,
        )
    }

    // ------------------------------------------------------------------ duplicates

    @Test
    fun repeatWithinOneSecondIsIgnored() = runTest {
        val f = Fixture()
        f.handler.handle(screenOn)
        f.now += 400
        val outcome = f.handler.handle(screenOffLocked)
        assertEquals(VoiceOutcome.Duplicate, outcome)
        assertEquals(listOf("playPause"), f.effects.calls)
        assertTrue(f.log.snapshot().last().note.contains("result=ignored duplicate"))
    }

    @Test
    fun triggerAfterTheWindowRuns() = runTest {
        val f = Fixture()
        f.handler.handle(screenOn)
        f.now += 999
        assertEquals(VoiceOutcome.Duplicate, f.handler.handle(screenOn))
        f.now += 1 // 1000 ms after the accepted one
        assertTrue(f.handler.handle(screenOn) is VoiceOutcome.Done)
        assertEquals(listOf("playPause", "playPause"), f.effects.calls)
    }

    @Test
    fun repeatsDoNotStretchTheWindow() {
        var now = 0L
        val d = TriggerDebouncer(1_000) { now }
        assertTrue(d.accept())
        now = 600
        assertFalse(d.accept())
        now = 1_100 // 500 ms after the dropped one, 1100 after the accepted one
        assertTrue(d.accept())
    }

    // ------------------------------------------------------------------ next mode

    @Test
    fun nextModePicksTheFollowingModeAndWraps() {
        val ids = listOf("a", "b", "c")
        assertEquals("a", NextModeAction.pick(ids, null))
        assertEquals("a", NextModeAction.pick(ids, "gone"))
        assertEquals("b", NextModeAction.pick(ids, "a"))
        assertEquals("a", NextModeAction.pick(ids, "c"))
        assertNull(NextModeAction.pick(emptyList(), "a"))
    }

    private fun controller(scope: CoroutineScope, buds: FakeBudsRepository) = BudDeckController(
        scope = scope,
        initialTransport = TransportMode.FAKE,
        backendFor = {
            Backend(TransportMode.FAKE, buds, InMemoryCustomEqStore(), InMemoryModeStore(), InMemoryRulesEngine())
        },
        debugLog = DebugLog(),
    )

    @Test
    fun nextModeAppliesThroughTheController() = runTest {
        val c = controller(backgroundScope, FakeBudsRepository(latencyMs = 0))
        c.connect()
        val modes = c.listModes()
        assertTrue("needs at least two example modes", modes.size >= 2)
        val first = NextModeAction(c) {}.run()
        assertEquals(modes[0].name, first)
        assertEquals(modes[0].id, c.snapshot().activeModeId)
        val second = NextModeAction(c) {}.run()
        assertEquals(modes[1].name, second)
    }

    @Test
    fun nextModeConnectsFirstWhenNeeded() = runTest {
        val c = controller(backgroundScope, FakeBudsRepository(latencyMs = 0))
        var connects = 0
        val name = NextModeAction(c) {
            connects++
            c.connect()
        }.run()
        assertEquals(1, connects)
        assertEquals(c.listModes()[0].name, name)
    }

    @Test
    fun nextModeFailsWhenBudsUnreachable() = runTest {
        val c = controller(backgroundScope, FakeBudsRepository(latencyMs = 0))
        val error = runCatching { NextModeAction(c) {}.run() }.exceptionOrNull()
        assertEquals(BudDeckErrorCode.NOT_CONNECTED, (error as BudDeckException).code)
        assertNull(c.snapshot().activeModeId)
    }

    // ------------------------------------------------------------------ default handler setup

    @Test
    fun setupAsksForUnlockedThenLockedAndNeverOverridesAnotherApp() {
        val ask = VoiceHandlerStatus.ASK_EACH_TIME
        val ours = VoiceHandlerStatus.BUDDECK
        val other = VoiceHandlerStatus.OTHER
        assertEquals(VoiceIntentKind.NORMAL, intentNeedingDefault(ask, ask))
        assertEquals(VoiceIntentKind.LOCKED, intentNeedingDefault(ours, ask))
        assertNull(intentNeedingDefault(ours, ours))
        assertNull(intentNeedingDefault(other, other))
        assertEquals(VoiceIntentKind.LOCKED, intentNeedingDefault(other, ask))
    }
}
