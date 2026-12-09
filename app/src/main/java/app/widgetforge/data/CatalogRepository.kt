package app.widgetforge.data

import android.content.Context
import app.widgetforge.BuildConfig
import app.widgetforge.spec.CatalogEntry
import app.widgetforge.spec.CatalogIndex
import app.widgetforge.spec.SpecJson
import app.widgetforge.spec.WidgetSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Parcourt le catalogue publié sur GitHub et installe les widgets.
 * Le paquet .zip est téléchargé dans le cache, vérifié (SHA-256), décompressé, puis supprimé :
 * seul le contenu utile du widget reste sur le téléphone.
 */
class CatalogRepository(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val store = WidgetStore.get(app)

    var repo: String
        get() = prefs.getString("repo", null) ?: BuildConfig.CATALOG_REPO
        set(v) { prefs.edit().putString("repo", v.trim().trim('/')).apply() }

    var branch: String
        get() = prefs.getString("branch", null) ?: "main"
        set(v) { prefs.edit().putString("branch", v.trim().ifEmpty { "main" }).apply() }

    private fun rawUrl(path: String) = "https://raw.githubusercontent.com/$repo/$branch/${path.trimStart('/')}"

    suspend fun fetchIndex(): CatalogIndex = withContext(Dispatchers.IO) {
        val conn = open(rawUrl("catalog/index.json"))
        val text = try {
            conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
        SpecJson.json.decodeFromString(CatalogIndex.serializer(), text)
    }

    suspend fun install(entry: CatalogEntry, onProgress: (Float) -> Unit): WidgetSpec = withContext(Dispatchers.IO) {
        if (!ID.matches(entry.id)) throw IOException("Identifiant de widget invalide : ${entry.id}")
        val zip = File(app.cacheDir, "dl-${entry.id}.zip")
        val staging = File(store.root, ".staging-${entry.id}")
        try {
            val sha = download(rawUrl(entry.pkg), zip, entry.bytes, onProgress)
            if (!sha.equals(entry.sha256, ignoreCase = true)) throw IOException("Somme de contrôle invalide, téléchargement corrompu")
            staging.deleteRecursively()
            unzip(zip, staging)
            val specFile = File(staging, "widget.json")
            if (!specFile.isFile) throw IOException("widget.json absent du paquet")
            val spec = SpecJson.json.decodeFromString(WidgetSpec.serializer(), specFile.readText())
            if (spec.id != entry.id) throw IOException("Le paquet ne correspond pas au widget ${entry.id}")
            val target = store.dir(entry.id)
            target.deleteRecursively()
            if (!staging.renameTo(target)) throw IOException("Impossible d'installer le widget")
            store.invalidate(entry.id)
            spec
        } finally {
            // Le paquet téléchargé n'est jamais conservé.
            zip.delete()
            staging.deleteRecursively()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "WidgetForge-Android")
        c.setRequestProperty("Cache-Control", "no-cache")
        val code = c.responseCode
        if (code !in 200..299) {
            c.disconnect()
            throw IOException(if (code == 404) "Introuvable (vérifiez le dépôt dans les réglages)" else "Erreur HTTP $code")
        }
        return c
    }

    private fun download(url: String, dest: File, expected: Long, onProgress: (Float) -> Unit): String {
        val conn = open(url)
        val digest = MessageDigest.getInstance("SHA-256")
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: expected
        var read = 0L
        var lastPct = -1
        try {
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        read += n
                        if (read > MAX_PACKAGE) throw IOException("Paquet trop volumineux")
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress((pct / 100f).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun unzip(zip: File, dest: File) {
        dest.mkdirs()
        val base = dest.canonicalPath + File.separator
        var total = 0L
        var count = 0
        ZipInputStream(BufferedInputStream(zip.inputStream())).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (++count > MAX_ENTRIES) throw IOException("Paquet trop volumineux")
                val out = File(dest, e.name).canonicalFile
                if (!out.path.startsWith(base)) throw IOException("Chemin interdit dans le paquet : ${e.name}")
                if (e.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = zin.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_UNPACKED) throw IOException("Paquet trop volumineux")
                        o.write(buf, 0, n)
                    }
                }
            }
        }
    }

    companion object {
        private val ID = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
        private const val MAX_PACKAGE = 5L * 1024 * 1024
        private const val MAX_UNPACKED = 10L * 1024 * 1024
        private const val MAX_ENTRIES = 64
    }
}
