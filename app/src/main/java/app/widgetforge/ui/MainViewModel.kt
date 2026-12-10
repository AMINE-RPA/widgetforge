package app.widgetforge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.widgetforge.data.Bindings
import app.widgetforge.data.CatalogRepository
import app.widgetforge.BuildConfig
import app.widgetforge.data.AppUpdater
import app.widgetforge.data.DeviceLocation
import app.widgetforge.data.WeatherLocation
import app.widgetforge.data.WeatherStore
import app.widgetforge.data.WidgetStore
import app.widgetforge.spec.CatalogEntry
import app.widgetforge.spec.WidgetSpec
import app.widgetforge.widget.PinReceiver
import app.widgetforge.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val repo: String,
    val branch: String,
    val loading: Boolean = false,
    val catalog: List<CatalogEntry> = emptyList(),
    val installed: List<WidgetSpec> = emptyList(),
    val placed: Map<String, Int> = emptyMap(),
    val busy: Map<String, Float> = emptyMap(),
    val storage: Long = 0,
    val error: String? = null,
    val message: String? = null,
    val city: WeatherLocation? = null,
    val cityResults: List<WeatherLocation> = emptyList(),
    /** device | city | null (pas encore choisi) */
    val weatherSource: String? = null,
    /** Lieu effectivement utilisé (ville choisie ou position du téléphone). */
    val weatherPlace: String? = null,
    /** Demande le choix de la source météo (après l'installation d'un widget météo). */
    val askSource: Boolean = false,
    /** Nouvelle version de WidgetForge publiée sur GitHub. */
    val appUpdate: AppUpdater.Release? = null,
    val appUpdateProgress: Float? = null,
    val checkingApp: Boolean = false,
    /** Mode d'affichage des widgets : day | night | auto. */
    val displayMode: String = "auto",
    /** Mode propre à chaque widget (global | day | night). */
    val widgetModes: Map<String, String> = emptyMap(),
) {
    /** Widgets installés dont le catalogue propose une version plus récente. */
    val updatable: List<CatalogEntry>
        get() = catalog.filter { e -> installed.any { it.id == e.id && it.version < e.version } }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = CatalogRepository(app)
    private val store = WidgetStore.get(app)
    private val _state = MutableStateFlow(
        UiState(
            repo = repository.repo,
            branch = repository.branch,
            city = WeatherStore.cityLocation(app),
            weatherSource = WeatherStore.source(app),
            weatherPlace = WeatherStore.location(app)?.name,
            displayMode = app.widgetforge.render.DayNight.mode(app),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        reloadLocal()
        refresh()
        checkAppUpdate(manual = false)
    }

    fun checkAppUpdate(manual: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(checkingApp = true) }
            try {
                val r = AppUpdater.latest(repository.repo)
                val newer = r?.takeIf { AppUpdater.isNewer(it) }
                _state.update { it.copy(appUpdate = newer) }
                if (manual && newer == null) say("WidgetForge est à jour (${BuildConfig.VERSION_NAME})")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (manual) say("Vérification impossible : ${e.message}")
            } finally {
                _state.update { it.copy(checkingApp = false) }
            }
        }
    }

    fun installAppUpdate() {
        val r = _state.value.appUpdate ?: return
        if (_state.value.appUpdateProgress != null) return
        val app = getApplication<Application>()
        if (!AppUpdater.canInstall(app)) {
            say("Autorisez WidgetForge à installer des applications, puis touchez à nouveau « Mettre à jour »")
            AppUpdater.openInstallPermission(app)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(appUpdateProgress = 0f) }
            try {
                AppUpdater.install(app, r) { p -> _state.update { s -> s.copy(appUpdateProgress = p) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Échec de la mise à jour : ${e.message}")
            } finally {
                _state.update { it.copy(appUpdateProgress = null) }
            }
        }
    }

    fun setDisplayMode(mode: String) {
        val app = getApplication<Application>()
        app.widgetforge.render.DayNight.setMode(app, mode)
        _state.update { it.copy(displayMode = mode) }
        viewModelScope.launch { WidgetUpdater.refreshAll(app) }
    }

    fun setWidgetMode(id: String, mode: String) {
        val app = getApplication<Application>()
        app.widgetforge.render.DayNight.setWidgetMode(app, id, mode)
        _state.update { it.copy(widgetModes = it.widgetModes + (id to mode)) }
        viewModelScope.launch { WidgetUpdater.refreshAll(app) }
    }

    fun widgetMode(id: String): String =
        _state.value.widgetModes[id] ?: app.widgetforge.render.DayNight.widgetMode(getApplication(), id)

    fun updateAll() {
        _state.value.updatable.forEach { install(it) }
    }

    fun reloadLocal() {
        viewModelScope.launch(Dispatchers.IO) {
            val installed = store.list()
            val placed = Bindings.all(getApplication()).values.groupingBy { it }.eachCount()
            val used = store.usedBytes()
            _state.update { it.copy(installed = installed, placed = placed, storage = used) }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val index = repository.fetchIndex()
                _state.update { it.copy(catalog = index.widgets) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun install(entry: CatalogEntry) {
        if (entry.id in _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = it.busy + (entry.id to 0f)) }
            try {
                val spec = repository.install(entry) { p -> _state.update { s -> s.copy(busy = s.busy + (entry.id to p)) } }
                WidgetUpdater.refreshAll(getApplication())
                say("« ${entry.name} » installé")
                if (spec.usesWeather && WeatherStore.source(getApplication()) == null) {
                    _state.update { it.copy(askSource = true) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Échec de l'installation : ${e.message}")
            } finally {
                _state.update { it.copy(busy = it.busy - entry.id) }
                reloadLocal()
            }
        }
    }

    fun uninstall(spec: WidgetSpec) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(spec.id) }
            WidgetUpdater.refreshAll(getApplication())
            say("« ${spec.name} » supprimé")
            reloadLocal()
        }
    }

    fun pin(spec: WidgetSpec) {
        val ok = runCatching { PinReceiver.request(getApplication(), spec.id) }.getOrDefault(false)
        if (!ok) say("Ajout direct non pris en charge : appui long sur l'écran d'accueil → Widgets → WidgetForge")
    }

    fun setSource(repo: String, branch: String) {
        repository.repo = repo
        repository.branch = branch
        _state.update { it.copy(repo = repository.repo, branch = repository.branch, catalog = emptyList()) }
        refresh()
    }

    fun searchCity(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            val res = runCatching { WeatherStore.search(query) }.getOrElse {
                say("Recherche impossible : ${it.message}")
                emptyList()
            }
            if (res.isEmpty()) say("Aucune ville trouvée")
            _state.update { it.copy(cityResults = res) }
        }
    }

    fun dismissAskSource() {
        _state.update { it.copy(askSource = false) }
    }

    /** Météo selon la position du téléphone (permission déjà accordée). */
    fun useDeviceLocation() {
        val app = getApplication<Application>()
        WeatherStore.setSource(app, WeatherStore.SOURCE_DEVICE)
        _state.update { it.copy(weatherSource = WeatherStore.SOURCE_DEVICE, askSource = false) }
        viewModelScope.launch {
            DeviceLocation.update(app)
            if (WeatherStore.deviceLocation(app) == null) {
                say("Position indisponible : activez la localisation, puis rouvrez l'app")
            }
            WeatherStore.refresh(app, force = true)
            WidgetUpdater.refreshAll(app)
            _state.update { it.copy(weatherPlace = WeatherStore.location(app)?.name) }
            WeatherStore.location(app)?.let { say("Météo : ${it.name} (position du téléphone)") }
        }
    }

    /** Appelé à chaque retour dans l'app : met à jour la position si cette source est choisie. */
    fun onAppResumed() {
        val app = getApplication<Application>()
        if (WeatherStore.source(app) != WeatherStore.SOURCE_DEVICE) return
        viewModelScope.launch {
            if (DeviceLocation.update(app)) {
                WeatherStore.refresh(app, force = true)
                WidgetUpdater.refreshAll(app)
            }
            _state.update { it.copy(weatherPlace = WeatherStore.location(app)?.name) }
        }
    }

    fun setCity(loc: WeatherLocation) {
        WeatherStore.setLocation(getApplication(), loc)
        _state.update {
            it.copy(city = loc, cityResults = emptyList(), weatherSource = WeatherStore.SOURCE_CITY, weatherPlace = loc.name, askSource = false)
        }
        viewModelScope.launch {
            WeatherStore.refresh(getApplication(), force = true)
            WidgetUpdater.refreshAll(getApplication())
            reloadLocal()
            say("Météo : ${loc.name}")
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun say(msg: String) {
        _state.update { it.copy(message = msg) }
    }
}
