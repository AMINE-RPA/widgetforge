package app.widgetforge.data

import android.content.Context
import app.widgetforge.spec.SpecJson
import app.widgetforge.spec.WidgetSpec
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Widgets installés : un dossier par widget dans filesDir/widgets/<id>/ (widget.json + éventuelles images). */
class WidgetStore private constructor(context: Context) {
    private val app = context.applicationContext
    val root: File = File(app.filesDir, "widgets").apply { mkdirs() }
    private val cache = ConcurrentHashMap<String, Pair<Long, WidgetSpec>>()

    fun dir(id: String) = File(root, id)

    fun installedIds(): List<String> =
        root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name } ?: emptyList()

    fun list(): List<WidgetSpec> = installedIds().mapNotNull { load(it) }.sortedBy { it.name.lowercase() }

    fun load(id: String): WidgetSpec? {
        val f = File(dir(id), "widget.json")
        if (!f.isFile) {
            cache.remove(id)
            return null
        }
        val stamp = f.lastModified()
        cache[id]?.let { if (it.first == stamp) return it.second }
        return try {
            SpecJson.json.decodeFromString(WidgetSpec.serializer(), f.readText()).also { cache[id] = stamp to it }
        } catch (_: Exception) {
            null
        }
    }

    fun asset(id: String, name: String?): File? {
        if (name.isNullOrBlank()) return null
        val base = dir(id).canonicalFile
        val f = File(base, name).canonicalFile
        return if (f.path.startsWith(base.path + File.separator) && f.isFile) f else null
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
        cache.remove(id)
    }

    fun invalidate(id: String) {
        cache.remove(id)
    }

    fun usedBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        @Volatile
        private var instance: WidgetStore? = null

        fun get(context: Context): WidgetStore =
            instance ?: synchronized(this) { instance ?: WidgetStore(context).also { instance = it } }
    }
}

/** Association widget placé sur l'écran d'accueil (appWidgetId) -> widget installé (id). */
object Bindings {
    private fun prefs(c: Context) = c.getSharedPreferences("bindings", Context.MODE_PRIVATE)

    fun get(c: Context, appWidgetId: Int): String? = prefs(c).getString("w$appWidgetId", null)

    fun set(c: Context, appWidgetId: Int, widgetId: String) {
        prefs(c).edit().putString("w$appWidgetId", widgetId).commit()
    }

    fun remove(c: Context, appWidgetId: Int) {
        prefs(c).edit().remove("w$appWidgetId").apply()
    }

    fun all(c: Context): Map<Int, String> = prefs(c).all.mapNotNull { (k, v) ->
        val id = k.removePrefix("w").toIntOrNull()
        val w = v as? String
        if (id != null && w != null) id to w else null
    }.toMap()
}
