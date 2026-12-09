package app.widgetforge.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import app.widgetforge.data.DeviceLocation
import app.widgetforge.data.WeatherStore
import app.widgetforge.render.Glass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Activité invisible lancée au toucher d'un widget en verre : le lanceur fournit la position du widget
 * à l'écran (sourceBounds), on la mémorise pour aligner le flou, puis on ouvre la vraie cible.
 */
class TapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val tap = intent.getStringExtra(EXTRA_TAP).orEmpty()
        val app = applicationContext

        val moved = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
            intent.sourceBounds?.let { Glass.saveBounds(app, appWidgetId, it) } == true
        val refresh = tap == "refresh"
        CoroutineScope(Dispatchers.Default).launch {
            // Au premier plan, la position du téléphone est accessible : on la met à jour ici.
            val relocated = WeatherStore.source(app) == WeatherStore.SOURCE_DEVICE &&
                runCatching { DeviceLocation.update(app) }.getOrDefault(false)
            if (refresh || relocated) WeatherStore.refresh(app, force = true)
            if (refresh || relocated) {
                runCatching { WidgetUpdater.refreshAll(app) }
            } else if (moved) {
                runCatching { WidgetUpdater.refreshAppWidget(app, appWidgetId) }
            }
        }

        if (!refresh && tap != "none" && !tap.startsWith("counter:")) {
            tapIntent(this, tap, appWidgetId)?.let {
                try {
                    startActivity(it)
                } catch (_: ActivityNotFoundException) {
                    // Aucune application pour cette action.
                }
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val EXTRA_TAP = "tap"

        fun intent(context: Context, appWidgetId: Int, tap: String): Intent =
            Intent(context, TapActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .putExtra(EXTRA_TAP, tap)
                .setData(Uri.parse("widgetforge://tap/$appWidgetId"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
