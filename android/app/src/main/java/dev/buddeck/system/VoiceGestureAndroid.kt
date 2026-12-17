package dev.buddeck.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.VoiceGestureAction
import dev.buddeck.core.VoiceGestureSettings
import dev.buddeck.core.VoiceHandlerStatus
import dev.buddeck.service.BudDeckGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// M6 Android glue. Owner: system controls. Logic lives in VoiceGesture.kt.

/**
 * Started by Android for the buds' voice-assistant gesture once BudDeck is the default handler.
 * No window (Theme.NoDisplay), finishes in onCreate, may run over the lock screen and does not
 * turn the screen on. The work continues on the graph's scope after it finishes.
 */
class VoiceGestureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        VoiceGestureRuntime.get(this).onIntent(intent, referrer?.toString())
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        VoiceGestureRuntime.get(this).onIntent(intent, referrer?.toString())
        finish()
    }
}

/** Process-wide: the duplicate filter must outlive each activity instance. */
class VoiceGestureRuntime private constructor(private val app: Context) {

    private val graph = BudDeckGraph.get(app)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val torch = TorchToggler(app)

    /** Read on every trigger, so a change in the app applies to the next gesture. */
    var action: VoiceGestureAction
        get() = VoiceGestureAction.entries.firstOrNull { it.wire == prefs.getString(KEY_ACTION, null) }
            ?: VoiceGestureAction.DEFAULT
        private set(value) {
            prefs.edit().putString(KEY_ACTION, value.wire).apply()
        }

    private val effects = object : VoiceGestureEffects {
        override fun playPause() {
            // A key press, as a wired headset button would send. No audio focus is requested.
            val audio = app.getSystemService(AudioManager::class.java)
            beep()
            val t = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        }

        override suspend fun nextMode(): String = NextModeAction(graph.controller) {
            if (!graph.wantConnected) {
                throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Buds disconnected in BudDeck (Connect not on)")
            }
            // The same connect the app and tiles use; it starts the service, which keeps the process up.
            withTimeoutOrNull(CONNECT_BUDGET_MS) { graph.connect() }
                ?: throw BudDeckException(BudDeckErrorCode.TIMEOUT, "Buds did not connect within ${CONNECT_BUDGET_MS / 1000} s")
        }.run()

        override suspend fun toggleTorch(): Boolean = torch.toggle()
    }

    /**
     * A short beep in the buds to confirm play/pause. Media volume, no audio focus, so it
     * neither pauses nor resumes other apps. Best effort: a failure here never blocks the key.
     */
    private fun beep() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, BEEP_VOLUME)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_MS)
            Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, BEEP_MS + 200L)
        }.onFailure { graph.debugLog.info("Voice gesture: beep failed: ${it.message}") }
    }

    private val handler = VoiceGestureHandler(
        action = { action },
        effects = effects,
        debouncer = TriggerDebouncer(DUPLICATE_WINDOW_MS) { SystemClock.elapsedRealtime() },
        log = graph.debugLog,
    )

    fun onIntent(intent: Intent?, referrer: String?) {
        val action = intent?.action
        if (action !in HANDLED_ACTIONS) {
            graph.debugLog.info("Voice gesture: ignored intent $action")
            return
        }
        if (intent?.getBooleanExtra(EXTRA_SETUP, false) == true) {
            // Sent by the app's "Make BudDeck the default" button: no action, no debounce.
            graph.debugLog.info("Voice gesture: setup request reached BudDeck (${action?.substringAfterLast('.')})")
            return
        }
        val trigger = VoiceTrigger(
            intentAction = action,
            screenOn = app.getSystemService(PowerManager::class.java).isInteractive,
            locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked,
            source = referrer?.removePrefix("android-app://"),
        )
        graph.scope.launch { handler.handle(trigger) }
    }

    // ------------------------------------------------------------------ settings for the app

    fun settings(): VoiceGestureSettings {
        val (handler, handlerLabel) = resolve(Intent.ACTION_VOICE_COMMAND)
        val (locked, lockedLabel) = resolve(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)
        return VoiceGestureSettings(action, handler, handlerLabel, locked, lockedLabel)
    }

    fun setAction(value: VoiceGestureAction): VoiceGestureSettings {
        action = value
        graph.debugLog.info("Voice gesture: action set to ${value.wire}")
        return settings()
    }

    /**
     * Asks Android to open the voice intent that has no default yet. With no default, Android
     * shows its app list with an Always option. The setup extra makes BudDeck run nothing if
     * it is chosen. Throws when nothing needs setting up.
     */
    fun requestDefault() {
        val s = settings()
        val kind = intentNeedingDefault(s.handler, s.lockedHandler)
            ?: throw BudDeckException(
                BudDeckErrorCode.UNSUPPORTED,
                if (s.handler == VoiceHandlerStatus.OTHER || s.lockedHandler == VoiceHandlerStatus.OTHER) {
                    "Another app is the default. Clear its default first."
                } else {
                    "BudDeck is already the default."
                },
            )
        val action = when (kind) {
            VoiceIntentKind.NORMAL -> Intent.ACTION_VOICE_COMMAND
            VoiceIntentKind.LOCKED -> RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE
        }
        graph.debugLog.info("Voice gesture: asking Android to choose a default for ${action.substringAfterLast('.')}")
        app.startActivity(Intent(action).putExtra(EXTRA_SETUP, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Android keeps the "Always" choice per app, under that app's App info → Open by default.
     * So open the page of whichever app is the default now (BudDeck's own when none is).
     */
    fun openHandlerSettings() {
        val pkg = defaultPackage(Intent.ACTION_VOICE_COMMAND)
            ?.takeIf { it != RESOLVER_PACKAGE }
            ?: app.packageName
        app.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun defaultPackage(action: String): String? =
        app.packageManager.resolveActivity(Intent(action), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName

    private fun resolve(action: String): Pair<VoiceHandlerStatus, String?> {
        val pm = app.packageManager
        val info = pm.resolveActivity(Intent(action), PackageManager.MATCH_DEFAULT_ONLY)
            ?: return VoiceHandlerStatus.NONE to null
        val pkg = info.activityInfo.packageName
        return when (pkg) {
            app.packageName -> VoiceHandlerStatus.BUDDECK to null
            // With no saved default, Android resolves to its own chooser.
            RESOLVER_PACKAGE -> VoiceHandlerStatus.ASK_EACH_TIME to null
            else -> VoiceHandlerStatus.OTHER to runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
    }

    companion object {
        private const val PREFS = "voice_gesture"
        private const val KEY_ACTION = "action"
        private const val DUPLICATE_WINDOW_MS = 1_000L
        private const val CONNECT_BUDGET_MS = 8_000L
        private const val BEEP_VOLUME = 100
        private const val BEEP_MS = 400
        private const val RESOLVER_PACKAGE = "android"
        private const val EXTRA_SETUP = "dev.buddeck.extra.VOICE_SETUP"
        private val HANDLED_ACTIONS = setOf(
            Intent.ACTION_VOICE_COMMAND,
            RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE,
        )

        @Volatile
        private var instance: VoiceGestureRuntime? = null

        fun get(context: Context): VoiceGestureRuntime =
            instance ?: synchronized(this) {
                instance ?: VoiceGestureRuntime(context.applicationContext).also { instance = it }
            }
    }
}

/**
 * Torch on the back camera's flash. The callback reports the current state as soon as it is
 * registered, so a cold start waits briefly for it. No CAMERA permission is needed.
 */
private class TorchToggler(context: Context) {
    private val cameras = context.getSystemService(CameraManager::class.java)

    @Volatile
    private var state: Boolean? = null

    private val cameraId: String? by lazy {
        val withFlash = cameras.cameraIdList.filter {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        withFlash.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK
        } ?: withFlash.firstOrNull()
    }

    private val registered by lazy {
        cameras.registerTorchCallback(object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) {
                if (id == cameraId) state = enabled
            }

            override fun onTorchModeUnavailable(id: String) {
                if (id == cameraId) state = null
            }
        }, Handler(Looper.getMainLooper()))
        true
    }

    suspend fun toggle(): Boolean {
        val id = cameraId ?: throw BudDeckException(BudDeckErrorCode.UNSUPPORTED, "No flash on this phone")
        check(registered)
        val current = withTimeoutOrNull(500) {
            while (state == null) delay(20)
            state
        } ?: throw BudDeckException(BudDeckErrorCode.UNSUPPORTED, "Torch unavailable (camera in use?)")
        try {
            cameras.setTorchMode(id, !current)
        } catch (e: CameraAccessException) {
            throw BudDeckException(BudDeckErrorCode.UNSUPPORTED, "Torch unavailable: ${e.message}")
        }
        return !current
    }
}
