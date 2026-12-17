package dev.buddeck.system

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import android.widget.Toast
import dev.buddeck.MainActivity
import dev.buddeck.service.BudDeckGraph
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android glue shared by the tiles, widget and notification. Owner: system controls.
 *
 * Works with the app closed: everything reaches the process-wide [BudDeckGraph] controller,
 * never the React Native side. Button presses from the widget and notification are explicit
 * PendingIntents to [BudWidgetProvider] (already in the manifest), so no extra receiver is needed.
 */
object SystemControls {

    private const val EXTRA_ARG = "dev.buddeck.extra.ARG"

    /** A goAsync() receiver must finish within 10 s; the command keeps running after this. */
    private const val RECEIVER_BUDGET_MS = 9_000L

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var syncJob: Job? = null

    // ------------------------------------------------------------------ commands

    fun pendingIntent(context: Context, command: ControlCommand): PendingIntent {
        val (action, arg) = command.toAction()
        val intent = Intent(context, BudWidgetProvider::class.java).setAction(action)
        if (arg != null) intent.putExtra(EXTRA_ARG, arg)
        return PendingIntent.getBroadcast(
            context, command.requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun commandFrom(intent: Intent?): ControlCommand? =
        intent?.let { ControlCommand.fromAction(it.action, it.getStringExtra(EXTRA_ARG)) }

    fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Runs [command] on the graph's scope. [onSettled] is called when it finishes or after the
     * receiver budget, whichever comes first; the command itself is never cancelled (a connect
     * cut off mid-handshake would leave the buds half set up).
     */
    fun execute(context: Context, command: ControlCommand, onSettled: () -> Unit = {}) {
        val app = context.applicationContext
        val graph = BudDeckGraph.get(app)
        ensureStarted(app)
        val actions = ControlActions(graph.controller) { graph.connect() }
        val job = graph.scope.launch {
            when (val result = actions.run(command)) {
                is ControlResult.Done -> graph.debugLog.info("System control: $command -> ${result.message}")
                is ControlResult.Failed -> {
                    graph.debugLog.error("System control: $command failed: ${result.code} ${result.message}")
                    toast(app, result.message)
                }
            }
            refreshAll(app)
        }
        graph.scope.launch {
            withTimeoutOrNull(RECEIVER_BUDGET_MS) { job.join() }
            onSettled()
        }
    }

    private fun toast(context: Context, message: String) {
        main.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    // ------------------------------------------------------------------ keeping surfaces fresh

    /**
     * Starts (once per process) a collector that redraws the widget and asks the tiles to
     * refresh whenever what they show changes. Called from every entry point in this folder:
     * the service's notification setup, widget updates, tile listening and button presses.
     */
    fun ensureStarted(context: Context) {
        if (syncJob?.isActive == true) return
        synchronized(this) {
            if (syncJob?.isActive == true) return
            val app = context.applicationContext
            val graph = BudDeckGraph.get(app)
            syncJob = graph.scope.launch {
                graph.controller.state
                    .map { s ->
                        listOf(
                            ControlsPresenter.widget(s),
                            ControlsPresenter.noiseTile(s),
                            ControlsPresenter.lowLagTile(s),
                            s.activeModeId,
                        )
                    }
                    .distinctUntilChanged()
                    .collect { refreshAll(app) }
            }
        }
    }

    fun refreshAll(context: Context) {
        val app = context.applicationContext
        runCatching { BudWidgetProvider.updateAll(app) }
            .onFailure { BudDeckGraph.get(app).debugLog.error("Widget update failed: ${it.message}") }
        for (tile in listOf(NoiseTileService::class.java, LowLagTileService::class.java, ModeTileService::class.java)) {
            runCatching { TileService.requestListeningState(app, ComponentName(app, tile)) }
        }
    }
}
