package dev.buddeck.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

// Owner: system controls (M3). Stubs declared in the manifest so the wiring exists.
// Build them by calling BudDeckGraph.get(context).controller (cycleNoiseMode(), setLowLag(),
// applyMode()) and reading controller.state. Never talk to a repository directly.

/** Base for the three tiles: shows "Not built yet" until M3 replaces onClick/onStartListening. */
abstract class StubTileService(private val label: String) : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            this.label = this@StubTileService.label
            state = Tile.STATE_UNAVAILABLE
            if (Build.VERSION.SDK_INT >= 29) subtitle = "Coming in M3"
            updateTile()
        }
    }
}

/** M3: cycle off -> noise cancelling -> transparency. */
class NoiseTileService : StubTileService("Noise mode")

/** M3: toggle low lag. */
class LowLagTileService : StubTileService("Low lag")

/** M3: pick a saved mode. */
class ModeTileService : StubTileService("Buds mode")

/** M3: battery for L/R/case and noise buttons. */
class BudWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // M3: build RemoteViews from BudDeckGraph.get(context).controller.state.value
    }
}
