package dev.buddeck.modes

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import dev.buddeck.core.BudState
import dev.buddeck.core.RuleContext
import java.util.Calendar

/**
 * Builds a [RuleContext] from the phone. The foreground app needs Usage access (the Modes
 * screen links to the setting); without it the package is null and app rules never match.
 * Owner: modes and rules.
 */
class AndroidRuleContext(private val app: Context) {
    private val usage = app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager?
    private var lastForeground: String? = null

    fun build(state: BudState): RuleContext {
        val now = Calendar.getInstance()
        return RuleContext(
            foregroundPackage = foregroundPackage(),
            minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            dayOfWeek = now.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY,
            budsConnected = state.isConnected,
            battery = state.battery,
        )
    }

    /** Last app moved to the foreground in the past few minutes, or the one seen before. */
    private fun foregroundPackage(): String? {
        val manager = usage ?: return null
        val end = System.currentTimeMillis()
        val events = try {
            manager.queryEvents(end - LOOKBACK_MS, end)
        } catch (_: SecurityException) {
            return null
        }
        val event = UsageEvents.Event()
        var latest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) latest = event.packageName
        }
        // Ignore our own screens, so opening BudDeck doesn't flip app rules.
        if (latest != null && latest != app.packageName) lastForeground = latest
        return lastForeground
    }

    private companion object {
        const val LOOKBACK_MS = 5 * 60_000L
    }
}
