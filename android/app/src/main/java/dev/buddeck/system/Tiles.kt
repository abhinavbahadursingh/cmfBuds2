package dev.buddeck.system

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.buddeck.MainActivity
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.BudState
import dev.buddeck.core.Mode
import dev.buddeck.service.BudDeckGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Quick Settings tiles (M3). Owner: system controls. Declared in the manifest under these names.
// They work with the app swiped away: they reach the controller through BudDeckGraph, which the
// foreground service keeps alive while the buds are connected.

/** Shared behaviour: live state while the shade is open, tap routing by connection state. */
abstract class BudTileService : TileService() {

    protected val graph: BudDeckGraph get() = BudDeckGraph.get(this)
    private var listenJob: Job? = null

    protected abstract fun model(state: BudState): TileModel

    /** Tap while connected. */
    protected abstract fun onControlClick(state: BudState)

    override fun onStartListening() {
        super.onStartListening()
        SystemControls.ensureStarted(this)
        listenJob?.cancel()
        listenJob = graph.scope.launch(Dispatchers.Main) {
            graph.controller.state.collect { render(it) }
        }
    }

    override fun onStopListening() {
        listenJob?.cancel()
        listenJob = null
        super.onStopListening()
    }

    protected open suspend fun render(state: BudState) = show(model(state))

    protected fun show(model: TileModel) {
        val tile = qsTile ?: return
        tile.label = model.label
        tile.state = when (model.status) {
            TileStatus.ACTIVE -> Tile.STATE_ACTIVE
            TileStatus.INACTIVE -> Tile.STATE_INACTIVE
            TileStatus.UNAVAILABLE -> Tile.STATE_UNAVAILABLE
        }
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = model.subtitle
        tile.contentDescription = "${model.label}, ${model.subtitle}"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val state = graph.controller.snapshot()
        when (ControlsPresenter.tapAction(state)) {
            TapAction.CONTROL -> onControlClick(state)
            TapAction.CONNECT -> SystemControls.execute(this, ControlCommand.Connect)
            TapAction.OPEN_APP -> openApp()
            TapAction.NONE -> Unit
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    protected fun openApp() {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(SystemControls.openAppIntent(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Cycles off -> noise cancelling -> transparency. */
class NoiseTileService : BudTileService() {
    override fun model(state: BudState) = ControlsPresenter.noiseTile(state)
    override fun onControlClick(state: BudState) = SystemControls.execute(this, ControlCommand.CycleNoise)
}

/** Toggles low lag. */
class LowLagTileService : BudTileService() {
    override fun model(state: BudState) = ControlsPresenter.lowLagTile(state)
    override fun onControlClick(state: BudState) = SystemControls.execute(this, ControlCommand.ToggleLowLag)
}

/** Shows the active mode; tap opens a picker of saved modes. */
class ModeTileService : BudTileService() {

    /** Null while saved modes are not available (M4 store not built on real buds yet). */
    private suspend fun loadModes(): List<Mode>? = try {
        graph.controller.listModes()
    } catch (e: BudDeckException) {
        if (e.code == BudDeckErrorCode.NOT_IMPLEMENTED) null else emptyList()
    }

    override fun model(state: BudState) =
        ControlsPresenter.modeTile(state, graph.controller.current.modes.modes.value)

    override suspend fun render(state: BudState) {
        val modes = withContext(Dispatchers.Default) { loadModes() }
        show(ControlsPresenter.modeTile(state, modes))
    }

    override fun onControlClick(state: BudState) {
        graph.scope.launch(Dispatchers.Main) {
            val modes = withContext(Dispatchers.Default) { loadModes() }
            if (modes.isNullOrEmpty()) {
                openApp()
                return@launch
            }
            val pick = { showPicker(state, modes) }
            if (isLocked) unlockAndRun(pick) else pick()
        }
    }

    private fun showPicker(state: BudState, modes: List<Mode>) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Apply mode")
            .setItems(ControlsPresenter.modeChoices(state, modes).toTypedArray()) { _, which ->
                SystemControls.execute(this, ControlCommand.ApplyMode(modes[which].id))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        showDialog(dialog)
    }
}
