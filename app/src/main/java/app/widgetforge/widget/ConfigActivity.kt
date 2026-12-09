package app.widgetforge.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.widgetforge.data.Bindings
import app.widgetforge.data.WidgetStore
import app.widgetforge.spec.WidgetSpec
import app.widgetforge.ui.ForgeTheme
import app.widgetforge.ui.MainActivity
import app.widgetforge.ui.PreviewFrame
import kotlinx.coroutines.launch

/** Écran affiché quand on pose (ou reconfigure) un widget : choix du widget installé à afficher. */
class ConfigActivity : ComponentActivity() {
    private val items = mutableStateOf<List<WidgetSpec>>(emptyList())
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        intent?.sourceBounds?.let { app.widgetforge.render.Glass.saveBounds(this, appWidgetId, it) }
        val current = Bindings.get(this, appWidgetId)

        setContent {
            ForgeTheme {
                Scaffold { pad ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(pad),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        item {
                            Text("Choisissez un widget", style = MaterialTheme.typography.headlineSmall)
                        }
                        if (items.value.isEmpty()) {
                            item {
                                Column {
                                    Text("Aucun widget installé. Installez-en un depuis le catalogue, puis revenez ici.")
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = { startActivity(Intent(this@ConfigActivity, MainActivity::class.java)) }) {
                                        Text("Ouvrir le catalogue")
                                    }
                                }
                            }
                        }
                        items(items.value, key = { it.id }) { spec ->
                            ElevatedCard(
                                modifier = Modifier.fillMaxWidth().clickable { pick(spec.id) },
                                colors = if (spec.id == current) {
                                    CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                                } else {
                                    CardDefaults.elevatedCardColors()
                                },
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    PreviewFrame(spec)
                                    Spacer(Modifier.height(8.dp))
                                    Text(spec.name, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        items.value = WidgetStore.get(this).list()
    }

    private fun pick(widgetId: String) {
        Bindings.set(this, appWidgetId, widgetId)
        lifecycleScope.launch {
            runCatching { WidgetUpdater.refreshAppWidget(this@ConfigActivity, appWidgetId) }
            RefreshScheduler.sync(applicationContext)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
            finish()
        }
    }
}
