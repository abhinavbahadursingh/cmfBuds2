package dev.buddeck.service

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.buddeck.buds.BluetoothLinkOpener
import dev.buddeck.buds.ReconnectBackoff
import dev.buddeck.core.ConnectionStatus
import dev.buddeck.modes.AndroidRuleContext
import dev.buddeck.modes.RulesRunner
import dev.buddeck.system.BudNotification
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * connectedDevice foreground service. Keeps the process (and so the RFCOMM link) alive while
 * the app is swiped away, shows the ongoing notification, and reconnects when the buds come
 * back (for example out of the case). Runs from Connect until Disconnect.
 * Owner: buds features (connection) + system controls (notification content).
 */
class BudDeckService : Service() {

    private val graph by lazy { BudDeckGraph.get(this) }
    private var stateJob: Job? = null
    private var reconnectJob: Job? = null

    private val aclReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            val name = runCatching { device?.name }.getOrNull()
            if (name?.endsWith(BluetoothLinkOpener.DEVICE_NAME_SUFFIX) == true) scheduleReconnect(fresh = true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** M5: applies rule modes while the service holds the connection. */
    private val rulesRunner by lazy {
        val source = AndroidRuleContext(applicationContext)
        RulesRunner(
            scope = graph.scope,
            state = graph.controller.state,
            rules = { graph.controller.current.rules.rules.value },
            context = { source.build(it) },
            apply = { graph.controller.onRuleContext(it) },
            log = graph.debugLog,
        )
    }

    override fun onCreate() {
        super.onCreate()
        BudNotification.ensureChannel(this)
        ContextCompat.registerReceiver(
            this, aclReceiver, IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), ContextCompat.RECEIVER_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(
                this, BudNotification.ID, BudNotification.build(this, graph.controller.state.value), type,
            )
        } catch (e: Exception) {
            graph.debugLog.error("startForeground failed: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        rulesRunner.start()
        if (stateJob == null) {
            stateJob = graph.scope.launch {
                graph.controller.state.collect { state ->
                    updateNotification()
                    if (state.connection == ConnectionStatus.DISCONNECTED && graph.wantConnected) scheduleReconnect()
                }
            }
        }
        if (!graph.wantConnected) stopSelf()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun updateNotification() {
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(BudNotification.ID, BudNotification.build(this, graph.controller.state.value))
        }
    }

    private val backoff = ReconnectBackoff()

    /**
     * One pending attempt at a time; gives the buds a moment to finish their own connection.
     * Failed attempts back off up to a minute; [fresh] (the buds just came back) starts over.
     */
    private fun scheduleReconnect(fresh: Boolean = false) {
        if (fresh) {
            backoff.reset()
            reconnectJob?.cancel()
        }
        if (reconnectJob?.isActive == true || !graph.wantConnected) return
        reconnectJob = graph.scope.launch {
            // Retries live in this one job, so a failure can't fall between state updates.
            while (graph.wantConnected) {
                delay(backoff.nextDelayMs())
                val s = graph.controller.state.value.connection
                if (!graph.wantConnected || s == ConnectionStatus.CONNECTED || s == ConnectionStatus.CONNECTING) break
                graph.debugLog.info("Reconnecting (attempt ${backoff.failures + 1})")
                val ok = runCatching { graph.controller.connect() }.isSuccess
                if (ok) {
                    backoff.reset()
                    break
                }
                backoff.onFailure()
            }
        }
    }

    override fun onDestroy() {
        rulesRunner.stop()
        stateJob?.cancel()
        reconnectJob?.cancel()
        runCatching { unregisterReceiver(aclReceiver) }
        super.onDestroy()
    }

    companion object {

        fun intent(context: Context) = Intent(context, BudDeckService::class.java)

        fun stop(context: Context) {
            context.stopService(intent(context))
        }
    }
}
