package app.widgetforge.data

import android.content.Context
import app.widgetforge.spec.SpecJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime

@Serializable
data class WeatherLocation(val name: String, val detail: String = "", val lat: Double, val lon: Double)

@Serializable
data class WeatherSnapshot(
    val temp: Double,
    val feels: Double = temp,
    val code: Int,
    val isDay: Boolean = true,
    val humidity: Int = 0,
    val wind: Double = 0.0,
    /** Minutes depuis minuit, heure locale du lieu. */
    val sunrise: Int,
    val sunset: Int,
    val fetchedAt: Long,
    /** Prévisions heure par heure (heure locale du lieu, format ISO « 2026-12-09T22:00 »). */
    val hourly: List<HourPoint> = emptyList(),
    /** Minimum et maximum du jour. */
    val tmin: Double? = null,
    val tmax: Double? = null,
)

@Serializable
data class HourPoint(val time: String, val temp: Double, val code: Int)

/** Météo via Open-Meteo (gratuit, sans clé). Le lieu est choisi dans les réglages de l'app. */
object WeatherStore {
    private const val MAX_AGE_MS = 30 * 60 * 1000L

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("weather", Context.MODE_PRIVATE)

    const val SOURCE_DEVICE = "device"
    const val SOURCE_CITY = "city"

    /** null = pas encore choisi. */
    fun source(c: Context): String? = prefs(c).getString("source", null)

    fun setSource(c: Context, source: String) {
        prefs(c).edit().putString("source", source).remove("snapshot").commit()
    }

    private fun read(c: Context, key: String): WeatherLocation? = prefs(c).getString(key, null)?.let {
        runCatching { SpecJson.json.decodeFromString(WeatherLocation.serializer(), it) }.getOrNull()
    }

    fun cityLocation(c: Context): WeatherLocation? = read(c, "location")

    fun deviceLocation(c: Context): WeatherLocation? = read(c, "device")

    /** Lieu utilisé pour la météo, selon la source choisie. */
    fun location(c: Context): WeatherLocation? =
        if (source(c) == SOURCE_DEVICE) deviceLocation(c) else cityLocation(c)

    fun setLocation(c: Context, loc: WeatherLocation) {
        prefs(c).edit()
            .putString("location", SpecJson.json.encodeToString(WeatherLocation.serializer(), loc))
            .putString("source", SOURCE_CITY)
            .remove("snapshot")
            .commit()
    }

    fun setDeviceLocation(c: Context, loc: WeatherLocation) {
        val e = prefs(c).edit().putString("device", SpecJson.json.encodeToString(WeatherLocation.serializer(), loc))
        if (source(c) == SOURCE_DEVICE) e.remove("snapshot")
        e.commit()
    }

    fun snapshot(c: Context): WeatherSnapshot? = prefs(c).getString("snapshot", null)?.let {
        runCatching { SpecJson.json.decodeFromString(WeatherSnapshot.serializer(), it) }.getOrNull()
    }

    /** Télécharge la météo si elle a plus de 30 min (ou si force). Ne lève jamais d'exception. */
    suspend fun refresh(c: Context, force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (source(c) == SOURCE_DEVICE) runCatching { DeviceLocation.update(c) }
        val loc = location(c) ?: return@withContext false
        val snap = snapshot(c)
        if (!force && snap != null && System.currentTimeMillis() - snap.fetchedAt < MAX_AGE_MS) return@withContext true
        runCatching {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=${loc.lat}&longitude=${loc.lon}" +
                "&current=temperature_2m,apparent_temperature,weather_code,is_day,relative_humidity_2m,wind_speed_10m" +
                "&daily=sunrise,sunset,temperature_2m_min,temperature_2m_max&hourly=temperature_2m,weather_code&forecast_hours=26&timezone=auto&forecast_days=2"
            val root = SpecJson.json.parseToJsonElement(get(url)).jsonObject
            val cur = root["current"]!!.jsonObject
            val daily = root["daily"]!!.jsonObject
            fun num(o: JsonObject, k: String) = o[k]!!.jsonPrimitive.content.toDouble()
            fun minutes(k: String): Int {
                val t = LocalDateTime.parse(daily[k]!!.jsonArray[0].jsonPrimitive.content)
                return t.hour * 60 + t.minute
            }
            val s = WeatherSnapshot(
                temp = num(cur, "temperature_2m"),
                feels = num(cur, "apparent_temperature"),
                code = num(cur, "weather_code").toInt(),
                isDay = num(cur, "is_day").toInt() == 1,
                humidity = num(cur, "relative_humidity_2m").toInt(),
                wind = num(cur, "wind_speed_10m"),
                sunrise = minutes("sunrise"),
                sunset = minutes("sunset"),
                fetchedAt = System.currentTimeMillis(),
                tmin = runCatching { daily["temperature_2m_min"]!!.jsonArray[0].jsonPrimitive.content.toDouble() }.getOrNull(),
                tmax = runCatching { daily["temperature_2m_max"]!!.jsonArray[0].jsonPrimitive.content.toDouble() }.getOrNull(),
                hourly = root["hourly"]?.jsonObject?.let { h ->
                    val times = h["time"]!!.jsonArray
                    val temps = h["temperature_2m"]!!.jsonArray
                    val codes = h["weather_code"]!!.jsonArray
                    times.indices.mapNotNull { i ->
                        runCatching {
                            HourPoint(
                                times[i].jsonPrimitive.content,
                                temps[i].jsonPrimitive.content.toDouble(),
                                codes[i].jsonPrimitive.content.toDouble().toInt(),
                            )
                        }.getOrNull()
                    }
                } ?: emptyList(),
            )
            prefs(c).edit().putString("snapshot", SpecJson.json.encodeToString(WeatherSnapshot.serializer(), s)).commit()
            true
        }.getOrDefault(false)
    }

    suspend fun search(query: String): List<WeatherLocation> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val root = SpecJson.json.parseToJsonElement(
            get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=6&language=fr&format=json"),
        ).jsonObject
        val results = root["results"]?.jsonArray ?: return@withContext emptyList()
        results.map { it.jsonObject }.map { r ->
            val name = r["name"]!!.jsonPrimitive.content
            val detail = listOfNotNull(r["admin1"]?.jsonPrimitive?.content, r["country"]?.jsonPrimitive?.content).joinToString(", ")
            WeatherLocation(name, detail, r["latitude"]!!.jsonPrimitive.content.toDouble(), r["longitude"]!!.jsonPrimitive.content.toDouble())
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "WidgetForge-Android")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    fun icon(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "☀️" else "🌙"
        1, 2 -> if (isDay) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67 -> "🌧️"
        in 71..77, 85, 86 -> "🌨️"
        in 80..82 -> "🌦️"
        in 95..99 -> "⛈️"
        else -> "🌡️"
    }

    fun label(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "Ensoleillé" else "Dégagé"
        1, 2 -> "Éclaircies"
        3 -> "Nuageux"
        45, 48 -> "Brouillard"
        in 51..57 -> "Bruine"
        in 61..67 -> "Pluie"
        in 71..77, 85, 86 -> "Neige"
        in 80..82 -> "Averses"
        in 95..99 -> "Orage"
        else -> "—"
    }
}
