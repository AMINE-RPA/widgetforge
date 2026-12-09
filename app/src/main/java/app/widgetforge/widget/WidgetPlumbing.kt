package app.widgetforge.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.widgetforge.data.Bindings
import app.widgetforge.data.WidgetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class ForgeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ForgeWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { Bindings.remove(context, it) }
        RefreshScheduler.sync(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        RefreshScheduler.cancel(context)
    }
}

object WidgetUpdater {
    private val REV = longPreferencesKey("rev")

    suspend fun refresh(context: Context, glanceId: GlanceId) {
        updateAppWidgetState(context, glanceId) { it[REV] = System.nanoTime() }
        ForgeWidget().update(context, glanceId)
    }

    suspend fun refreshAppWidget(context: Context, appWidgetId: Int) {
        refresh(context, GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId))
    }

    suspend fun refreshAll(context: Context) {
        GlanceAppWidgetManager(context).getGlanceIds(ForgeWidget::class.java).forEach { refresh(context, it) }
        RefreshScheduler.sync(context)
    }
}

/** Rafraîchissement périodique planifié uniquement si un widget placé affiche des données dynamiques. */
object RefreshScheduler {
    private const val NAME = "widget-refresh"

    fun sync(context: Context) {
        val store = WidgetStore.get(context)
        val needed = Bindings.all(context).values.toSet().any { store.load(it)?.needsRefresh == true }
        val wm = WorkManager.getInstance(context)
        if (needed) {
            wm.enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).build(),
            )
        } else {
            wm.cancelUniqueWork(NAME)
        }
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        GlanceAppWidgetManager(ctx).getGlanceIds(ForgeWidget::class.java).forEach { WidgetUpdater.refresh(ctx, it) }
        return Result.success()
    }
}

/** Reçoit l'identifiant du widget épinglé depuis l'app et l'associe au widget choisi. */
class PinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val widget = intent.getStringExtra(EXTRA_WIDGET) ?: return
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        Bindings.set(context, appWidgetId, widget)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WidgetUpdater.refreshAppWidget(context, appWidgetId)
                RefreshScheduler.sync(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val EXTRA_WIDGET = "widget"

        fun request(context: Context, widgetId: String): Boolean {
            val mgr = AppWidgetManager.getInstance(context)
            if (!mgr.isRequestPinAppWidgetSupported) return false
            val callback = PendingIntent.getBroadcast(
                context,
                widgetId.hashCode(),
                Intent(context, PinReceiver::class.java).putExtra(EXTRA_WIDGET, widgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            return mgr.requestPinAppWidget(ComponentName(context, ForgeWidgetReceiver::class.java), null, callback)
        }
    }
}
