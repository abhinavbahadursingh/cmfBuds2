package dev.buddeck.buds

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectBackoffTest {
    @Test
    fun doublesUpToAMinuteAndResets() {
        val b = ReconnectBackoff()
        val delays = (0 until 8).map { b.nextDelayMs().also { b.onFailure() } }
        assertEquals(listOf(2_500L, 5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L, 60_000L), delays)
        repeat(100) { b.onFailure() }
        assertEquals(60_000L, b.nextDelayMs())
        b.reset()
        assertEquals(2_500L, b.nextDelayMs())
    }
}
