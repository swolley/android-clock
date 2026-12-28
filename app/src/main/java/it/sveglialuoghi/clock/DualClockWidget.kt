package it.sveglialuoghi.clock

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.ui.HomeTab
import kotlinx.coroutines.launch

/**
 * The time here and in the first world clock city, or the home clock if there are no cities. The
 * clocks tick by themselves; the widget is drawn again only when the cities or the language change.
 */
class DualClockWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == Intent.ACTION_LOCALE_CHANGED) refresh(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // The list of cities is slow to build the first time.
        val pending = goAsync()
        ServiceLocator.appScope().launch {
            try {
                draw(context, manager, ids)
            } catch (e: Exception) {
                Log.e(TAG, "Widget update failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "DualClockWidget"

        fun refresh(context: Context) {
            val app = context.applicationContext
            ServiceLocator.appScope().launch {
                try {
                    // Null on devices without widgets.
                    val manager = AppWidgetManager.getInstance(app) ?: return@launch
                    val ids = manager.getAppWidgetIds(ComponentName(app, DualClockWidget::class.java))
                    if (ids.isNotEmpty()) draw(app, manager, ids)
                } catch (e: Exception) {
                    Log.e(TAG, "Widget refresh failed", e)
                }
            }
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ServiceLocator.clockStore(context)
            val city = Cities.find(context, store.cities.value + listOfNotNull(store.options.value.homeCity)).firstOrNull()
            val views = RemoteViews(context.packageName, R.layout.widget_dual_clock)
            views.setViewVisibility(R.id.widget_there, if (city == null) View.GONE else View.VISIBLE)
            if (city != null) {
                views.setTextViewText(R.id.widget_there_name, city.name)
                views.setString(R.id.widget_there_time, "setTimeZone", city.zone.id)
                views.setString(R.id.widget_there_date, "setTimeZone", city.zone.id)
            }
            views.setOnClickPendingIntent(R.id.widget_root, TimerNotifications.openTab(context, HomeTab.CLOCK))
            manager.updateAppWidget(ids, views)
        }
    }
}
