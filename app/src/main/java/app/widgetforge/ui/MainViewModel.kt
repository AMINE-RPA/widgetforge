package app.widgetforge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.widgetforge.data.Bindings
import app.widgetforge.data.CatalogRepository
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
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = CatalogRepository(app)
    private val store = WidgetStore.get(app)
    private val _state = MutableStateFlow(UiState(repo = repository.repo, branch = repository.branch, city = WeatherStore.location(app)))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        reloadLocal()
        refresh()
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
                repository.install(entry) { p -> _state.update { s -> s.copy(busy = s.busy + (entry.id to p)) } }
                WidgetUpdater.refreshAll(getApplication())
                say("« ${entry.name} » installé")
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

    fun setCity(loc: WeatherLocation) {
        WeatherStore.setLocation(getApplication(), loc)
        _state.update { it.copy(city = loc, cityResults = emptyList()) }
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
