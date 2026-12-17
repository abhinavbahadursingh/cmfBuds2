package dev.buddeck.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import dev.buddeck.buds.BluetoothLinkOpener
import dev.buddeck.buds.BudsProtocolRepository
import dev.buddeck.buds.SharedPrefsBackupStore
import dev.buddeck.core.Backend
import dev.buddeck.core.BudDeckController
import dev.buddeck.core.BudState
import dev.buddeck.core.DebugLog
import dev.buddeck.core.Platform
import dev.buddeck.core.TransportMode
import dev.buddeck.fake.FakeBudsRepository
import dev.buddeck.fake.InMemoryCustomEqStore
import dev.buddeck.fake.InMemoryModeStore
import dev.buddeck.fake.InMemoryRulesEngine
import dev.buddeck.modes.PersistentCustomEqStore
import dev.buddeck.modes.PersistentModeStore
import dev.buddeck.modes.PersistentRulesEngine
import dev.buddeck.system.AndroidPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Process-wide singletons. Kotlin holds the only copy of buds state and saved data, here.
 * The bridge, service, tiles, widget and notification all reach the controller through this.
 * SHARED: register new implementations in [backendFor]; keep everything else elsewhere.
 */
class BudDeckGraph private constructor(private val app: Context) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val debugLog = DebugLog()

    init {
        // Mirror the debug log to logcat so frames can be read over adb: `adb logcat -s BudDeck`.
        scope.launch {
            debugLog.frames.collect { f ->
                Log.i("BudDeck", listOf(f.direction.wire, f.command, f.note, f.hex).filter { it.isNotEmpty() }.joinToString(" | "))
            }
        }
    }
    val platform: Platform = AndroidPlatform(app)
    private val prefs = app.getSharedPreferences("buddeck", Context.MODE_PRIVATE)

    val controller = BudDeckController(
        scope = scope,
        initialTransport = initialTransport(),
        backendFor = ::backendFor,
        debugLog = debugLog,
    )

    private fun backendFor(mode: TransportMode): Backend = when (mode) {
        TransportMode.REAL -> Backend(
            transport = mode,
            buds = BudsProtocolRepository(
                scope = scope,
                log = debugLog,
                backups = SharedPrefsBackupStore(app),
                openLink = { BluetoothLinkOpener(app).open() },
            ),
            eqs = PersistentCustomEqStore(app),
            modes = PersistentModeStore(app),
            rules = PersistentRulesEngine(app),
        )
        TransportMode.FAKE -> Backend(
            transport = mode,
            buds = FakeBudsRepository(debugLog),
            eqs = InMemoryCustomEqStore(),
            modes = InMemoryModeStore(),
            rules = InMemoryRulesEngine(),
        )
    }

    /** Saved choice, else fake on devices without Bluetooth (the emulator). */
    private fun initialTransport(): TransportMode {
        prefs.getString(KEY_TRANSPORT, null)?.let { saved ->
            TransportMode.entries.firstOrNull { it.wire == saved }?.let { return it }
        }
        val hasBluetooth = app.getSystemService(BluetoothManager::class.java)?.adapter != null
        return if (hasBluetooth) TransportMode.REAL else TransportMode.FAKE
    }

    /** True from Connect until Disconnect: the service keeps the link and reconnects meanwhile. */
    var wantConnected: Boolean
        get() = prefs.getBoolean(KEY_WANT_CONNECTED, false)
        private set(value) {
            prefs.edit().putBoolean(KEY_WANT_CONNECTED, value).apply()
        }

    suspend fun connect(): BudState {
        wantConnected = true
        if (controller.current.transport == TransportMode.REAL) startService()
        return controller.connect()
    }

    suspend fun disconnect() {
        wantConnected = false
        controller.disconnect()
        BudDeckService.stop(app)
    }

    suspend fun setTransportMode(mode: TransportMode): BudState {
        prefs.edit().putString(KEY_TRANSPORT, mode.wire).apply()
        if (mode == TransportMode.FAKE) BudDeckService.stop(app)
        return controller.setTransportMode(mode)
    }

    @SuppressLint("MissingPermission")
    private fun startService() {
        runCatching { ContextCompat.startForegroundService(app, BudDeckService.intent(app)) }
            .onFailure { debugLog.error("Could not start service: ${it.message}") }
    }

    companion object {
        private const val KEY_TRANSPORT = "transport"
        private const val KEY_WANT_CONNECTED = "wantConnected"

        @Volatile
        private var instance: BudDeckGraph? = null

        fun get(context: Context): BudDeckGraph =
            instance ?: synchronized(this) {
                instance ?: BudDeckGraph(context.applicationContext).also { instance = it }
            }
    }
}
