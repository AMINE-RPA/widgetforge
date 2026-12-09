package app.widgetforge.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import app.widgetforge.data.WeatherStore
import app.widgetforge.spec.WidgetSpec
import java.time.LocalDate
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
        appWidgetIds.forEach {
            Bindings.remove(context, it)
            app.widgetforge.render.Glass.forget(context, it)
        }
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
        ensureWeather(context)
        refresh(context, GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId))
    }

    suspend fun refreshAll(context: Context, forceWeather: Boolean = false) {
        ensureWeather(context, forceWeather)
        GlanceAppWidgetManager(context).getGlanceIds(ForgeWidget::class.java).forEach { refresh(context, it) }
        RefreshScheduler.sync(context)
    }

    /** Télécharge la météo seulement si un widget placé l'affiche. */
    suspend fun ensureWeather(context: Context, force: Boolean = false) {
        val store = WidgetStore.get(context)
        val needed = Bindings.all(context).values.toSet().any { store.load(it)?.usesWeather == true }
        if (needed) WeatherStore.refresh(context, force)
    }
}

/** Interactions déclarées dans widget.json : refresh, counter:+N, counter:-N, counter:reset, counter:set:N */
class WidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val op = parameters[OP] ?: return
        if (op == "refresh") {
            WeatherStore.refresh(context, force = true)
        } else if (op.startsWith("counter:")) {
            val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
            val spec = Bindings.get(context, appWidgetId)?.let { WidgetStore.get(context).load(it) }
            updateAppWidgetState(context, glanceId) { p ->
                val today = LocalDate.now().toEpochDay()
                val current = if (spec?.counterReset == "daily" && p[COUNTER_DAY] != today) 0 else p[COUNTER] ?: 0
                val arg = op.removePrefix("counter:")
                val next = when {
                    arg == "reset" -> 0
                    arg.startsWith("set:") -> arg.removePrefix("set:").toIntOrNull() ?: current
                    else -> current + (arg.removePrefix("+").toIntOrNull() ?: 0)
                }
                p[COUNTER] = next.coerceIn(0, 999_999)
                p[COUNTER_DAY] = today
            }
        }
        WidgetUpdater.refresh(context, glanceId)
    }

    companion object {
        val OP = ActionParameters.Key<String>("op")
        private val COUNTER = intPreferencesKey("counter")
        private val COUNTER_DAY = longPreferencesKey("counter_day")

        fun counterOf(state: Preferences, spec: WidgetSpec): Int {
            if (spec.counterReset == "daily" && state[COUNTER_DAY] != LocalDate.now().toEpochDay()) return 0
            return state[COUNTER] ?: 0
        }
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
        WidgetUpdater.ensureWeather(ctx)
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
