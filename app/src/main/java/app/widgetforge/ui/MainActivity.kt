package app.widgetforge.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.widgetforge.BuildConfig
import app.widgetforge.render.DayNight
import app.widgetforge.render.Glass
import app.widgetforge.spec.CatalogEntry
import app.widgetforge.spec.WidgetSpec
import app.widgetforge.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ForgeTheme { App(vm) } }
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

/** Écrans : "home", "settings" ou "w:<id>" (page d'un widget). */
@Composable
private fun App(vm: MainViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf("home") }
    var tab by rememberSaveable { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf<WidgetSpec?>(null) }
    val snackbar = remember { SnackbarHostState() }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) {
            vm.useDeviceLocation()
        } else {
            vm.dismissAskSource()
            route = "settings"
        }
    }
    val askDeviceLocation: () -> Unit = { locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION)) }

    LaunchedEffect(s.message) {
        s.message?.let {
            vm.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }
    BackHandler(enabled = route != "home") { route = "home" }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        key(s.displayMode, s.widgetModes) {
            AnimatedContent(
                targetState = route,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.padding(pad),
                label = "route",
            ) { r ->
                when {
                    r == "settings" -> SettingsScreen(vm, s, onBack = { route = "home" }, onUseDevice = askDeviceLocation)
                    r.startsWith("w:") -> DetailScreen(
                        vm, s, r.removePrefix("w:"),
                        onBack = { route = "home" },
                        onDelete = { confirmDelete = it },
                        onOpenSettings = { route = "settings" },
                    )
                    else -> HomeScreen(vm, s, tab, onTab = { tab = it }, onOpen = { route = "w:$it" }, onSettings = { route = "settings" })
                }
            }
        }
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
            dismissButton = { TextButton(onClick = { vm.dismissAskSource(); route = "settings" }) { Text("Choisir une ville") } },
        )
    }

    confirmDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Supprimer « ${spec.name} » ?") },
            text = { Text("Les fichiers du widget seront effacés du téléphone. Les widgets placés afficheront « Touchez pour en choisir un autre ».") },
            confirmButton = { TextButton(onClick = { vm.uninstall(spec); confirmDelete = null; route = "home" }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Annuler") } },
        )
    }
}

// ---------------------------------------------------------------- Accueil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(vm: MainViewModel, s: UiState, tab: Int, onTab: (Int) -> Unit, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    PullToRefreshBox(
        isRefreshing = s.loading,
        onRefresh = { vm.refresh(); vm.reloadLocal(); vm.checkAppUpdate(manual = false) },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            full {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("WidgetForge", style = MaterialTheme.typography.displaySmall)
                        Text(
                            "${s.catalog.size} WIDGETS · ${s.installed.size} INSTALLÉS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = "Paramètres") }
                }
            }
            full {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tab == 0, onClick = { onTab(0) }, label = { Text("Catalogue") })
                    val upd = s.updatable.size
                    FilterChip(
                        selected = tab == 1,
                        onClick = { onTab(1) },
                        label = { Text(if (upd > 0) "Installés · $upd mise${if (upd > 1) "s" else ""} à jour" else "Installés") },
                    )
                }
            }
            s.appUpdate?.let { r ->
                full {
                    Banner(
                        title = "WidgetForge ${r.versionName} est disponible",
                        body = "Version actuelle : ${BuildConfig.VERSION_NAME}" + if (r.size > 0) " · ${formatBytes(r.size)}" else "",
                        progress = s.appUpdateProgress,
                        action = "Mettre à jour",
                        onAction = vm::installAppUpdate,
                    )
                }
            }

            if (tab == 0) {
                s.error?.let { full { Note("Catalogue indisponible", "$it\n\nDépôt : ${s.repo} (${s.branch}). Tirez vers le bas pour réessayer.") } }
                if (s.catalog.isEmpty() && !s.loading && s.error == null) full { Note("Catalogue vide", "Aucun widget publié pour l'instant.") }
                items(s.catalog, key = { it.id }) { e ->
                    val inst = s.installed.firstOrNull { it.id == e.id }
                    val status = when {
                        s.busy[e.id] != null -> "INSTALLATION…"
                        inst == null -> "V${e.version} · ${formatBytes(e.bytes).uppercase()}"
                        inst.version < e.version -> "MISE À JOUR"
                        else -> "INSTALLÉ"
                    }
                    WidgetTile(e.spec, e.name, status) { onOpen(e.id) }
                }
            } else {
                val updatable = s.updatable
                if (updatable.size > 1) {
                    full {
                        Banner(
                            title = "${updatable.size} widgets ont une mise à jour",
                            body = "Touchez un widget pour voir le détail.",
                            progress = null,
                            action = "Tout mettre à jour",
                            onAction = vm::updateAll,
                        )
                    }
                }
                if (s.installed.isEmpty()) full { Note("Aucun widget installé", "Ouvrez un widget du catalogue et touchez « Installer ».") }
                items(s.installed, key = { it.id }) { spec ->
                    val placed = s.placed[spec.id] ?: 0
                    val status = when {
                        updatable.any { it.id == spec.id } -> "MISE À JOUR"
                        placed > 0 -> "PLACÉ ×$placed"
                        else -> "V${spec.version}"
                    }
                    WidgetTile(spec, spec.name, status) { onOpen(spec.id) }
                }
                full {
                    Text(
                        "Stockage utilisé : ${formatBytes(s.storage)} · les paquets téléchargés sont supprimés après installation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun LazyGridScope.full(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun WidgetTile(spec: WidgetSpec?, name: String, status: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        PreviewFrame(spec)
        Spacer(Modifier.height(10.dp))
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Banner(title: String, body: String, progress: Float?, action: String, onAction: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall)
            }
            if (progress != null) {
                CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(28.dp), color = MaterialTheme.colorScheme.onPrimary)
            } else {
                TextButton(onClick = onAction) { Text(action, color = MaterialTheme.colorScheme.onPrimary) }
            }
        }
    }
}

@Composable
private fun Note(title: String, body: String) {
    Panel {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- Page d'un widget

@Composable
private fun DetailScreen(
    vm: MainViewModel,
    s: UiState,
    id: String,
    onBack: () -> Unit,
    onDelete: (WidgetSpec) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val entry = s.catalog.firstOrNull { it.id == id }
    val installed = s.installed.firstOrNull { it.id == id }
    val spec = installed ?: entry?.spec
    val name = spec?.name ?: entry?.name ?: id
    val busy = s.busy[id]
    val newer = entry?.takeIf { installed != null && installed.version < it.version }
    val placed = s.placed[id] ?: 0

    Page(title = "", onBack = onBack) {
        PreviewFrame(spec, Modifier.widthIn(max = 420.dp).align(Alignment.CenterHorizontally))
        Column {
            Text(name, style = MaterialTheme.typography.headlineMedium)
            Text(
                listOfNotNull(
                    "V${installed?.version ?: entry?.version ?: spec?.version ?: 1}",
                    entry?.bytes?.let { formatBytes(it).uppercase() },
                    (entry?.author ?: spec?.author)?.takeIf { it.isNotBlank() }?.uppercase(),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val desc = spec?.description ?: entry?.description
        if (!desc.isNullOrBlank()) Text(desc, style = MaterialTheme.typography.bodyLarge)

        // Actions
        when {
            busy != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(progress = { busy }, modifier = Modifier.size(24.dp))
                Text("Téléchargement…")
            }
            installed == null && entry != null -> Button(onClick = { vm.install(entry) }, modifier = Modifier.fillMaxWidth()) { Text("Installer") }
            installed != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (newer != null) {
                    Button(onClick = { vm.install(newer) }, modifier = Modifier.fillMaxWidth()) { Text("Mettre à jour vers la v${newer.version}") }
                }
                Button(onClick = { vm.pin(installed) }, modifier = Modifier.fillMaxWidth()) { Text("Ajouter à l'écran d'accueil") }
                OutlinedButton(onClick = { onDelete(installed) }, modifier = Modifier.fillMaxWidth()) { Text("Supprimer") }
            }
        }

        // Paramètres propres à ce widget
        if (installed != null) {
            Section("Paramètres du widget")
            Panel {
                Text("Mode d'affichage", style = MaterialTheme.typography.titleSmall)
                val mode = s.widgetModes[id] ?: vm.widgetMode(id)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(DayNight.GLOBAL to "Général", DayNight.DAY to "Jour", DayNight.NIGHT to "Nuit").forEach { (k, label) ->
                        FilterChip(selected = mode == k, onClick = { vm.setWidgetMode(id, k) }, label = { Text(label) })
                    }
                }
                Text(
                    "Général suit le réglage des Paramètres (actuellement : ${modeLabel(s.displayMode)}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (installed.usesWeather) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Météo", style = MaterialTheme.typography.titleSmall)
                            Text(
                                weatherSourceText(s),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onOpenSettings) { Text("Modifier") }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                InfoRow("Au toucher", tapLabel(installed.tap))
                InfoRow("Sur l'écran d'accueil", if (placed == 0) "Pas encore placé" else "Placé $placed fois")
            }
        }

        val tags = spec?.tags ?: entry?.tags.orEmpty()
        if (tags.isNotEmpty()) {
            Text(
                tags.joinToString("  ·  ") { it.uppercase() },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun modeLabel(m: String) = when (m) {
    DayNight.DAY -> "Jour"
    DayNight.NIGHT -> "Nuit"
    else -> "Auto"
}

private fun tapLabel(tap: String): String = when {
    tap == "clock" -> "Ouvre l'Horloge"
    tap == "weather" -> "Ouvre l'app Météo"
    tap == "calendar" -> "Ouvre l'agenda"
    tap == "config" -> "Change de widget"
    tap == "refresh" -> "Actualise"
    tap == "none" -> "Rien"
    tap.startsWith("http") -> "Ouvre un lien"
    else -> "Ouvre WidgetForge"
}

private fun weatherSourceText(s: UiState) = when (s.weatherSource) {
    "device" -> "Position du téléphone" + (s.weatherPlace?.let { " · $it" } ?: "")
    "city" -> "Ville : " + (s.city?.name ?: "—")
    else -> "Pas encore choisie"
}

// ---------------------------------------------------------------- Paramètres généraux

@Composable
private fun SettingsScreen(vm: MainViewModel, s: UiState, onBack: () -> Unit, onUseDevice: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var repo by remember { mutableStateOf(s.repo) }
    var branch by remember { mutableStateOf(s.branch) }
    var cityQuery by remember { mutableStateOf("") }

    Page(title = "Paramètres", onBack = onBack) {
        Section("Affichage")
        Panel {
            Text("Mode des widgets", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(DayNight.DAY to "Jour", DayNight.NIGHT to "Nuit", DayNight.AUTO to "Auto").forEach { (k, label) ->
                    FilterChip(selected = s.displayMode == k, onClick = { vm.setDisplayMode(k) }, label = { Text(label) })
                }
            }
            Text(
                "Auto : mode nuit entre le coucher et le lever du soleil. Chaque widget peut aussi avoir son propre mode, depuis sa page.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Section("Météo")
        Panel {
            Text(weatherSourceText(s), style = MaterialTheme.typography.bodyMedium)
            if (s.weatherSource != "device") {
                OutlinedButton(onClick = onUseDevice, modifier = Modifier.fillMaxWidth()) { Text("Utiliser la position du téléphone") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = cityQuery,
                    onValueChange = { cityQuery = it },
                    label = { Text("Ou rechercher une ville") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.searchCity(cityQuery) }) { Text("OK") }
            }
            s.cityResults.forEach { loc ->
                Text(
                    "${loc.name} — ${loc.detail}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.setCity(loc) }
                        .padding(vertical = 10.dp),
                )
            }
        }

        Section("Effet flou")
        Panel {
            val glassOk = remember { Glass.hasAccess(ctx) }
            Text(
                if (glassOk) {
                    "Le fond d'écran est flouté derrière les widgets à fond flou. Après avoir déplacé un widget, touchez-le une fois pour recaler le flou."
                } else {
                    "Pour flouter votre fond d'écran derrière les widgets à fond flou, Android exige l'autorisation « Accès à tous les fichiers » (utilisée uniquement pour lire le fond d'écran)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!glassOk) OutlinedButton(onClick = { requestGlassAccess(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Autoriser le flou") }
            var opacity by remember { mutableFloatStateOf(Glass.opacity(ctx).toFloat()) }
            var strength by remember { mutableFloatStateOf(Glass.strength(ctx).toFloat()) }
            Text("Opacité du fond · ${opacity.roundToInt()} %", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = opacity, onValueChange = { opacity = it }, valueRange = 0f..100f, steps = 19,
                onValueChangeFinished = {
                    Glass.setOpacity(ctx, opacity.roundToInt())
                    scope.launch { WidgetUpdater.refreshAll(ctx.applicationContext) }
                },
            )
            Text("Intensité du flou · ${strength.roundToInt()}", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = strength, onValueChange = { strength = it }, valueRange = 1f..10f, steps = 8,
                onValueChangeFinished = {
                    scope.launch(Dispatchers.Default) {
                        Glass.setStrength(ctx, strength.roundToInt())
                        WidgetUpdater.refreshAll(ctx.applicationContext)
                    }
                },
            )
        }

        Section("Catalogue")
        Panel {
            OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("Dépôt GitHub (propriétaire/nom)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = branch, onValueChange = { branch = it }, label = { Text("Branche") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(
                onClick = { vm.setSource(repo, branch) },
                enabled = repo != s.repo || branch != s.branch,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Enregistrer") }
        }

        Section("Application")
        Panel {
            InfoRow("Version", BuildConfig.VERSION_NAME)
            InfoRow("Stockage des widgets", formatBytes(s.storage))
            val r = s.appUpdate
            when {
                s.appUpdateProgress != null -> Text("Téléchargement de la mise à jour… ${(s.appUpdateProgress * 100).roundToInt()} %")
                r != null -> Button(onClick = vm::installAppUpdate, modifier = Modifier.fillMaxWidth()) { Text("Installer WidgetForge ${r.versionName}") }
                else -> OutlinedButton(onClick = { vm.checkAppUpdate(manual = true) }, enabled = !s.checkingApp, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.checkingApp) "Vérification…" else "Vérifier les mises à jour")
                }
            }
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

// ---------------------------------------------------------------- Éléments communs

@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
            if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.headlineSmall)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
private fun Section(title: String) {
    Box(Modifier.padding(top = 10.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
