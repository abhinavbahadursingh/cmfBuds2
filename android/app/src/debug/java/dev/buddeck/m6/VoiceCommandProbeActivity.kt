package dev.buddeck.m6

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.widget.Toast
import dev.buddeck.service.BudDeckGraph

/**
 * M6 experiment, debug builds only (brief: "test before building the feature").
 *
 * The buds have no custom actions, so the idea is to set a gesture to voice assistant (0B) and
 * catch what Android does with it. A headset's voice button normally starts the app that
 * handles VOICE_COMMAND (or VOICE_SEARCH_HANDS_FREE when locked). This invisible activity
 * handles both and only logs what arrived, plus whether the screen was on and locked, to the
 * debug log (Device → Debug log, or `adb logcat -s BudDeck`). It does nothing else.
 *
 * To try it: do the gesture once, pick "BudDeck M6 probe" and "Always" in the chooser (or set
 * it under Settings → Apps → Default apps), then do the gesture with the screen on, off and
 * locked. If the log stays empty the phone routes the gesture straight to the assistant.
 */
class VoiceCommandProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        record(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        record(intent)
        finish()
    }

    private fun record(intent: Intent?) {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val extras = intent?.extras?.keySet()?.joinToString { key -> "$key=${intent.extras?.get(key)}" }.orEmpty()
        val note = "M6 probe: ${intent?.action} screenOn=${power.isInteractive} " +
            "locked=${keyguard.isKeyguardLocked} referrer=${referrer} extras=[$extras]"
        BudDeckGraph.get(this).debugLog.info(note)
        Toast.makeText(this, "BudDeck caught the voice gesture", Toast.LENGTH_SHORT).show()
    }
}
