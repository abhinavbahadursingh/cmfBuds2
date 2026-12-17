package dev.buddeck.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.buddeck.MainActivity
import dev.buddeck.R
import dev.buddeck.core.BudState
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.core.NoiseMode

/**
 * The foreground-service notification. Owner: system controls.
 * M1: status text only. M3: add noise-mode buttons (PendingIntents to a receiver that calls
 * BudDeckGraph.controller, the same way tiles do).
 */
object BudNotification {
    const val ID = 1
    private const val CHANNEL = "connection"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Buds connection", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                },
            )
        }
    }

    fun build(context: Context, state: BudState): android.app.Notification {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_buds)
            .setContentTitle(title(state))
            .setContentText(text(state))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun title(state: BudState) = when (state.connection) {
        ConnectionStatus.CONNECTED -> state.deviceName ?: "Buds connected"
        ConnectionStatus.CONNECTING -> "Connecting…"
        ConnectionStatus.SOCKET_BUSY -> "Buds busy: close Nothing X"
        else -> "Waiting for buds"
    }

    private fun text(state: BudState): String {
        if (state.connection != ConnectionStatus.CONNECTED) return "Reconnects when the buds are back"
        val b = state.battery
        val battery = listOfNotNull(
            b.left?.let { "L ${it.percent}%" }, b.right?.let { "R ${it.percent}%" }, b.case?.let { "Case ${it.percent}%" },
        ).joinToString(" · ")
        val noise = when (state.noiseMode) {
            NoiseMode.ANC -> "Noise cancelling"
            NoiseMode.TRANSPARENCY -> "Transparency"
            NoiseMode.OFF -> "Noise control off"
            null -> ""
        }
        return listOf(noise, battery).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }
}
