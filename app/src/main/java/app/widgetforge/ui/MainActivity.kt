package app.widgetforge.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.widgetforge.BuildConfig
import app.widgetforge.data.WeatherLocation
import app.widgetforge.render.Glass
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import app.widgetforge.widget.WidgetUpdater
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.roundToInt
import app.widgetforge.spec.CatalogEntry
import app.widgetforge.spec.WidgetSpec

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ForgeTheme { MainScreen(vm) } }
    }

    private var glassAccess: Boolean? = null

    override fun onResume() {
        super.onResume()
        vm.reloadLocal()
        vm.onAppResumed()
        // Autorisation du flou accordée (ou retirée) : on redessine les widgets.
        val now = Glass.hasAccess(this)
        if (glassAccess != null && glassAccess != now) {
            lifecycleScope.launch { WidgetUpdater.refreshAll(applicationContext) }
        }
        glassAccess = now
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(vm: MainViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<WidgetSpec?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) {
            vm.useDeviceLocation()
        } else {
            vm.dismissAskSource()
            showSettings = true
        }
    }
    val askDeviceLocation: () -> Unit = {
        locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    LaunchedEffect(s.message) {
        s.message?.let {
            vm.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("WidgetForge", fontWeight = FontWeight.SemiBold) },
                    actions = {
                        IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, contentDescription = "Réglages") }
                    },
                )
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Catalogue") })
                    val upd = s.updatable.size
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text(if (upd > 0) "Installés (${s.installed.size}) · $upd ⬆" else "Installés (${s.installed.size})") },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = s.loading,
            onRefresh = { vm.refresh(); vm.reloadLocal(); vm.checkAppUpdate(manual = false) },
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            if (tab == 0) {
                CatalogTab(s, onInstall = vm::install, onAppUpdate = vm::installAppUpdate)
            } else {
                InstalledTab(
                    s,
                    onPin = vm::pin,
                    onDelete = { confirmDelete = it },
                    onUpdate = vm::install,
                    onUpdateAll = vm::updateAll,
                    onAppUpdate = vm::installAppUpdate,
                )
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            s,
            onDismiss = { showSettings = false },
            onSave = { r, b -> vm.setSource(r, b); showSettings = false },
            onSearchCity = vm::searchCity,
            onPickCity = vm::setCity,
            onUseDevice = askDeviceLocation,
            onCheckApp = { vm.checkAppUpdate(manual = true) },
            onAppUpdate = { showSettings = false; vm.installAppUpdate() },
        )
    }

    if (s.askSource) {
        AlertDialog(
            onDismissRequest = vm::dismissAskSource,
            title = { Text("D'où vient la météo ?") },
            text = {
                Text(
                    "Ma position : comme l'app Météo du téléphone, la météo suit l'endroit où vous êtes. " +
                        "L'heure suit toujours l'horloge du téléphone.\n\nOu choisissez une ville fixe dans WidgetForge.",
                )
            },
            confirmButton = { TextButton(onClick = askDeviceLocation) { Text("Ma position") } },
            dismissButton = {
                TextButton(onClick = { vm.dismissAskSource(); showSettings = true }) { Text("Choisir une ville") }
            },
        )
    }

    confirmDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Supprimer « ${spec.name} » ?") },
            text = { Text("Les fichiers du widget seront effacés du téléphone. Les widgets placés afficheront « Touchez pour en choisir un autre ».") },
            confirmButton = { TextButton(onClick = { vm.uninstall(spec); confirmDelete = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun Grid(content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(300.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
        content = content,
    )
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.appUpdateBanner(s: UiState, onAppUpdate: () -> Unit) {
    val r = s.appUpdate ?: return
    item(span = { GridItemSpan(maxLineSpan) }) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WidgetForge ${r.versionName} est disponible", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Version actuelle : ${BuildConfig.VERSION_NAME}" + if (r.size > 0) " · ${formatBytes(r.size)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val p = s.appUpdateProgress
                if (p != null) {
                    CircularProgressIndicator(progress = { p }, modifier = Modifier.size(32.dp))
                } else {
                    Button(onClick = onAppUpdate) { Text("Mettre à jour") }
                }
            }
        }
    }
}

@Composable
private fun CatalogTab(s: UiState, onInstall: (CatalogEntry) -> Unit, onAppUpdate: () -> Unit) {
    Grid {
        appUpdateBanner(s, onAppUpdate)
        s.error?.let { err ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                InfoCard("Catalogue indisponible", "$err\n\nDépôt : ${s.repo} (${s.branch}). Tirez vers le bas pour réessayer.")
            }
        }
        if (s.catalog.isEmpty() && !s.loading && s.error == null) {
            item(span = { GridItemSpan(maxLineSpan) }) { InfoCard("Catalogue vide", "Aucun widget publié pour l'instant.") }
        }
        items(s.catalog, key = { it.id }) { e ->
            val installed = s.installed.firstOrNull { it.id == e.id }
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    PreviewFrame(e.spec)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                listOf(e.author, "v${e.version}", formatBytes(e.bytes)).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val busy = s.busy[e.id]
                        when {
                            busy != null -> CircularProgressIndicator(progress = { busy }, modifier = Modifier.size(32.dp))
                            installed == null -> FilledTonalButton(onClick = { onInstall(e) }) { Text("Installer") }
                            installed.version < e.version -> Button(onClick = { onInstall(e) }) { Text("Mettre à jour") }
                            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(4.dp))
                                Text("Installé", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if (e.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(e.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledTab(
    s: UiState,
    onPin: (WidgetSpec) -> Unit,
    onDelete: (WidgetSpec) -> Unit,
    onUpdate: (CatalogEntry) -> Unit,
    onUpdateAll: () -> Unit,
    onAppUpdate: () -> Unit,
) {
    val updatable = s.updatable
    Grid {
        appUpdateBanner(s, onAppUpdate)
        if (updatable.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (updatable.size == 1) "1 widget a une mise à jour" else "${updatable.size} widgets ont une mise à jour",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = onUpdateAll, enabled = updatable.none { it.id in s.busy }) { Text("Tout mettre à jour") }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            InfoCard(
                "Ajouter un widget",
                "Touchez « Placer » ou faites un appui long sur l'écran d'accueil → Widgets → WidgetForge, puis choisissez le widget. " +
                    "Stockage utilisé : ${formatBytes(s.storage)} (les paquets téléchargés sont supprimés après installation).",
            )
        }
        if (s.installed.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { InfoCard("Aucun widget installé", "Installez-en depuis l'onglet Catalogue.") }
        }
        items(s.installed, key = { it.id }) { spec ->
            val placed = s.placed[spec.id] ?: 0
            val newer = updatable.firstOrNull { it.id == spec.id }
            val busy = s.busy[spec.id]
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    PreviewFrame(spec)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (placed > 0) "v${spec.version} · placé $placed fois" else "v${spec.version}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (newer != null) {
                                Text(
                                    "Mise à jour disponible : v${newer.version}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        if (busy != null) {
                            CircularProgressIndicator(progress = { busy }, modifier = Modifier.size(28.dp))
                        } else if (newer != null) {
                            Button(onClick = { onUpdate(newer) }) { Text("Mettre à jour") }
                        }
                        IconButton(onClick = { onDelete(spec) }) { Icon(Icons.Filled.Delete, contentDescription = "Supprimer") }
                        FilledTonalButton(onClick = { onPin(spec) }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Placer")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun requestGlassAccess(ctx: android.content.Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        runCatching { ctx.startActivity(intent) }.onFailure {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    } else {
        (ctx as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 42)
    }
}

@Composable
private fun SettingsDialog(
    s: UiState,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onSearchCity: (String) -> Unit,
    onPickCity: (WeatherLocation) -> Unit,
    onUseDevice: () -> Unit,
    onCheckApp: () -> Unit,
    onAppUpdate: () -> Unit,
) {
    var repo by remember { mutableStateOf(s.repo) }
    var branch by remember { mutableStateOf(s.branch) }
    var cityQuery by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Réglages") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Source de la météo", style = MaterialTheme.typography.titleSmall)
                Text(
                    when (s.weatherSource) {
                        "device" -> "Position du téléphone, comme l'app Météo${s.weatherPlace?.let { " ($it)" } ?: ""}"
                        "city" -> "Ville choisie : ${s.city?.let { "${it.name} (${it.detail})" } ?: "—"}"
                        else -> "Pas encore choisie"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (s.weatherSource != "device") {
                    TextButton(onClick = onUseDevice) { Text("Utiliser la position du téléphone") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = cityQuery,
                        onValueChange = { cityQuery = it },
                        label = { Text("Rechercher une ville") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onSearchCity(cityQuery) }) { Text("OK") }
                }
                s.cityResults.forEach { loc ->
                    TextButton(onClick = { onPickCity(loc) }, modifier = Modifier.fillMaxWidth()) {
                        Text("${loc.name} — ${loc.detail}", modifier = Modifier.fillMaxWidth())
                    }
                }
                OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("Dépôt GitHub (propriétaire/nom)") }, singleLine = true)
                OutlinedTextField(value = branch, onValueChange = { branch = it }, label = { Text("Branche") }, singleLine = true)
                val glassOk = remember { Glass.hasAccess(ctx) }
                Text("Effet flou", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (glassOk) {
                        "Activé : le fond d'écran est flouté derrière les widgets. Après avoir placé ou déplacé un widget, touchez-le une fois : le flou se recale sur sa nouvelle position."
                    } else {
                        "Pour flouter votre fond d'écran derrière le widget, Android exige l'autorisation « Accès à tous les fichiers » (utilisée uniquement pour lire le fond d'écran). Sans elle, le fond reprend les couleurs du fond d'écran."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!glassOk) {
                    TextButton(onClick = { requestGlassAccess(ctx) }) { Text("Autoriser le flou du fond d'écran") }
                }
                val scope = rememberCoroutineScope()
                var opacity by remember { mutableFloatStateOf(Glass.opacity(ctx).toFloat()) }
                var strength by remember { mutableFloatStateOf(Glass.strength(ctx).toFloat()) }
                Text("Opacité du fond : ${opacity.roundToInt()} %", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = opacity,
                    onValueChange = { opacity = it },
                    valueRange = 0f..100f,
                    steps = 19,
                    onValueChangeFinished = {
                        Glass.setOpacity(ctx, opacity.roundToInt())
                        scope.launch { WidgetUpdater.refreshAll(ctx.applicationContext) }
                    },
                )
                Text("Intensité du flou : ${strength.roundToInt()}", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = strength,
                    onValueChange = { strength = it },
                    valueRange = 1f..10f,
                    steps = 8,
                    onValueChangeFinished = {
                        scope.launch(Dispatchers.Default) {
                            Glass.setStrength(ctx, strength.roundToInt())
                            WidgetUpdater.refreshAll(ctx.applicationContext)
                        }
                    },
                )
                Text("Version de l'app : ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
                if (s.appUpdate != null) {
                    TextButton(onClick = onAppUpdate) { Text("Installer WidgetForge ${s.appUpdate.versionName}") }
                } else {
                    TextButton(onClick = onCheckApp, enabled = !s.checkingApp) {
                        Text(if (s.checkingApp) "Vérification…" else "Vérifier les mises à jour de l'app")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(repo, branch) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
