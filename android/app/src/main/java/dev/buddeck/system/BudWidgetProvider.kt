package dev.buddeck.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import dev.buddeck.R
import dev.buddeck.core.NoiseMode
import dev.buddeck.service.BudDeckGraph

/**
 * Home-screen widget (M3): battery for left, right and case, and three noise buttons.
 * Owner: system controls.
 *
 * Also the receiver for every widget and notification button: those are explicit
 * PendingIntents with dev.buddeck.action.* actions, handled in [onReceive].
 */
class BudWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        val command = SystemControls.commandFrom(intent)
        if (command == null) {
            super.onReceive(context, intent)
            return
        }
        val pending = goAsync()
        SystemControls.execute(context, command) { pending.finish() }
    }

    override fun onEnabled(context: Context) {
        SystemControls.ensureStarted(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        SystemControls.ensureStarted(context)
        manager.updateAppWidget(ids, views(context))
    }

    companion object {

        private val noiseButtonIds = mapOf(
            NoiseMode.OFF to R.id.widget_noise_off,
            NoiseMode.ANC to R.id.widget_noise_anc,
            NoiseMode.TRANSPARENCY to R.id.widget_noise_transparency,
        )

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, BudWidgetProvider::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        fun views(context: Context): RemoteViews {
            val state = BudDeckGraph.get(context).controller.state.value
            val model = ControlsPresenter.widget(state)
            val views = RemoteViews(context.packageName, R.layout.widget_bud)

            views.setTextViewText(R.id.widget_title, model.title)
            views.setTextViewText(R.id.widget_battery, model.battery)
            views.setViewVisibility(R.id.widget_battery, if (model.battery.isEmpty()) View.GONE else View.VISIBLE)

            val showButtons = model.noiseButtons.isNotEmpty()
            views.setViewVisibility(R.id.widget_buttons, if (showButtons) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_hint, if (showButtons || model.hint.isEmpty()) View.GONE else View.VISIBLE)
            views.setTextViewText(R.id.widget_hint, model.hint)

            for (button in model.noiseButtons) {
                val id = noiseButtonIds.getValue(button.mode)
                views.setTextViewText(id, button.label)
                views.setInt(
                    id, "setBackgroundResource",
                    if (button.selected) R.drawable.widget_button_selected else R.drawable.widget_button,
                )
                views.setTextColor(id, if (button.selected) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                views.setContentDescription(id, button.label + if (button.selected) ", selected" else "")
                views.setOnClickPendingIntent(id, SystemControls.pendingIntent(context, ControlCommand.SetNoise(button.mode)))
            }

            views.setOnClickPendingIntent(R.id.widget_root, rootTap(context, model.tapAction))
            return views
        }

        private fun rootTap(context: Context, action: TapAction): PendingIntent = when (action) {
            TapAction.CONNECT -> SystemControls.pendingIntent(context, ControlCommand.Connect)
            else -> SystemControls.openAppIntent(context)
        }
    }
}
