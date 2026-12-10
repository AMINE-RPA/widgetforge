package app.widgetforge.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import app.widgetforge.data.WeatherStore
import app.widgetforge.spec.Background
import java.io.File
import android.graphics.Typeface
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object Colors {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val DEFAULT_BG = 0xE6101418.toInt()

    /** Mode nuit du rendu en cours : une couleur « jour|nuit » prend sa seconde valeur. */
    @Volatile var night: Boolean = false

    fun parse(s: String?, fallback: Int): Int {
        if (s.isNullOrBlank()) return fallback
        val v = if ('|' in s) s.split('|').let { if (night) it[1] else it[0] } else s
        return try {
            Color.parseColor(v.trim())
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }
}

object BackgroundPainter {
    fun colors(bg: Background): IntArray {
        val list = when (bg.type) {
            "none" -> emptyList()
            "gradient" -> bg.colors.map { Colors.parse(it, Color.BLACK) }
            else -> listOf(Colors.parse(bg.color, Colors.DEFAULT_BG))
        }
        return when (list.size) {
            0 -> IntArray(0)
            1 -> intArrayOf(list[0], list[0])
            else -> list.toIntArray()
        }
    }

    /** Angle façon CSS : 0 = vers le haut, 90 = vers la droite. Renvoie x0, y0, x1, y1. */
    fun points(angle: Float, w: Float, h: Float): FloatArray {
        val rad = Math.toRadians(angle.toDouble())
        val dx = sin(rad).toFloat()
        val dy = (-cos(rad)).toFloat()
        val half = abs(w / 2f * dx) + abs(h / 2f * dy)
        val cx = w / 2f
        val cy = h / 2f
        return floatArrayOf(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half)
    }

    /** Dessine le fond (coins arrondis inclus) dans un bitmap de la taille exacte du widget. */
    fun bitmap(bg: Background, w: Int, h: Int, radius: Float): Bitmap? {
        val cols = colors(bg)
        if (cols.isEmpty() || w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (cols.distinct().size == 1) {
            paint.color = cols[0]
        } else {
            val p = points(bg.angle, w.toFloat(), h.toFloat())
            paint.shader = LinearGradient(p[0], p[1], p[2], p[3], cols, null, Shader.TileMode.CLAMP)
        }
        Canvas(bmp).drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, paint)
        return bmp
    }
}

object Images {
    fun decode(file: File, maxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxPx || bounds.outHeight / sample > maxPx) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** Polices : font = sans | serif | mono | cursive | condensed ; weight = thin | light | normal | medium | bold | black */
object Fonts {
    fun family(font: String?, weight: String?): String = when (font) {
        "serif" -> "serif"
        "mono" -> "monospace"
        "cursive" -> "cursive"
        "condensed" -> "sans-serif-condensed"
        else -> when (weight) {
            "thin" -> "sans-serif-thin"
            "light" -> "sans-serif-light"
            "medium" -> "sans-serif-medium"
            "black" -> "sans-serif-black"
            else -> "sans-serif"
        }
    }
}

/**
 * Données dynamiques utilisables dans les textes :
 * {battery} {day%} {week%} {month%} {year%} {daysUntil:12-25} {daysUntil:2027-06-01}
 * {daysLeftYear} {dayOfYear} {week} {year} {greeting}
 */
object Dynamic {
    private val token = Regex("""\{([A-Za-z%]+)(?::([^}]*))?\}""")

    fun battery(context: Context): Int {
        val bm = context.getSystemService(BatteryManager::class.java) ?: return 0
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    }

    private fun dayFraction(): Double = LocalTime.now().toSecondOfDay() / 86400.0

    fun progress(context: Context, source: String?, counter: Int = 0, max: Float? = null): Float {
        val d = LocalDate.now()
        val f = dayFraction()
        val v = when (source) {
            "day" -> f
            "week" -> (d.dayOfWeek.value - 1 + f) / 7.0
            "month" -> (d.dayOfMonth - 1 + f) / d.lengthOfMonth()
            "year" -> (d.dayOfYear - 1 + f) / d.lengthOfYear()
            "battery" -> battery(context) / 100.0
            "counter" -> counter / (max ?: 10f).toDouble().coerceAtLeast(1.0)
            "halfday" -> LocalTime.now().let { ((it.hour % 12) * 60 + it.minute) / 720.0 }
            "hour" -> LocalTime.now().minute / 60.0
            "daylight" -> {
                val (rise, set) = sunTimes(context)
                val now = LocalTime.now().let { it.hour * 60 + it.minute }
                ((now - rise).toDouble() / (set - rise).coerceAtLeast(1))
            }
            else -> 0.0
        }
        return v.toFloat().coerceIn(0f, 1f)
    }

    /** Lever / coucher en minutes depuis minuit (valeurs par défaut sans météo). */
    fun sunTimes(context: Context): Pair<Int, Int> =
        WeatherStore.snapshot(context)?.let { it.sunrise to it.sunset } ?: (6 * 60 + 30 to 19 * 60 + 30)

    fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

    data class HourSlot(val label: String, val temp: String, val icon: String)

    /** Prochains créneaux horaires (heure, icône, température). */
    fun hourly(context: Context, count: Int, step: Int): List<HourSlot> {
        val n = count.coerceIn(1, 8)
        val snap = WeatherStore.snapshot(context)
        val now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        val (rise, set) = sunTimes(context)
        val points = snap?.hourly.orEmpty()
            .mapNotNull { p -> runCatching { LocalDateTime.parse(p.time) to p }.getOrNull() }
            .filter { !it.first.isBefore(now) }
            .filterIndexed { i, _ -> i % step.coerceAtLeast(1) == 0 }
            .take(n)
        if (points.isEmpty()) {
            return (0 until n).map { i -> HourSlot("%02dh".format((now.hour + i * step.coerceAtLeast(1)) % 24), "--°", "·") }
        }
        return points.map { (t, p) ->
            val m = t.hour * 60
            HourSlot(
                if (t == now) "Maint." else "%02dh".format(t.hour),
                "${Math.round(p.temp)}°",
                WeatherStore.icon(p.code, m in rise..set),
            )
        }
    }

    fun daysUntil(arg: String): Long {
        val today = LocalDate.now()
        return try {
            val parts = arg.trim().split("-")
            val target = if (parts.size == 2) {
                var t = LocalDate.of(today.year, parts[0].toInt(), parts[1].toInt())
                if (t.isBefore(today)) t = t.plusYears(1)
                t
            } else {
                LocalDate.parse(arg.trim())
            }
            ChronoUnit.DAYS.between(today, target)
        } catch (_: Exception) {
            0
        }
    }

    fun greeting(): String = when (LocalTime.now().hour) {
        in 5..11 -> "Bonjour"
        in 12..17 -> "Bon après-midi"
        in 18..22 -> "Bonsoir"
        else -> "Bonne nuit"
    }

    fun expand(context: Context, text: String, counter: Int = 0, upper: Boolean = false): String {
        if ('{' !in text) return if (upper) text.uppercase() else text
        val w by lazy { WeatherStore.snapshot(context) }
        val out = token.replace(text) { m ->
            val arg = m.groupValues[2]
            when (val key = m.groupValues[1]) {
                "counter" -> counter.toString()
                "temp" -> w?.temp?.let { Math.round(it).toString() } ?: "--"
                "tmin" -> w?.tmin?.let { Math.round(it).toString() } ?: "--"
                "tmax" -> w?.tmax?.let { Math.round(it).toString() } ?: "--"
                "feels" -> w?.feels?.let { Math.round(it).toString() } ?: "--"
                "humidity" -> w?.humidity?.toString() ?: "--"
                "wind" -> w?.wind?.let { Math.round(it).toString() } ?: "--"
                "weatherIcon" -> w?.let { WeatherStore.icon(it.code, it.isDay) } ?: "🌡️"
                "weather" -> w?.let { WeatherStore.label(it.code, it.isDay) } ?: "Choisissez une ville"
                "city" -> WeatherStore.location(context)?.name ?: "Ville ?"
                "sunrise" -> hhmm(sunTimes(context).first)
                "sunset" -> hhmm(sunTimes(context).second)
                "daylight", "daylightH", "daylightM" -> {
                    val (rise, set) = sunTimes(context)
                    val d = (set - rise).coerceAtLeast(0)
                    when (key) {
                        "daylightH" -> (d / 60).toString()
                        "daylightM" -> (d % 60).toString()
                        else -> "${d / 60}h ${d % 60}m"
                    }
                }
                "battery" -> battery(context).toString()
                "day%", "week%", "month%", "year%" -> (progress(context, key.dropLast(1)) * 100).toInt().toString()
                "daysUntil" -> daysUntil(arg).toString()
                "daysLeftYear" -> LocalDate.now().let { it.lengthOfYear() - it.dayOfYear }.toString()
                "dayOfYear" -> LocalDate.now().dayOfYear.toString()
                "week" -> LocalDate.now().get(WeekFields.ISO.weekOfWeekBasedYear()).toString()
                "year" -> LocalDate.now().year.toString()
                "greeting" -> greeting()
                "weekday" -> LocalDate.now().dayOfWeek
                    .getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
                    .replace(".", "").take(3).uppercase()
                else -> m.value
            }
        }
        return if (upper) out.uppercase() else out
    }
}

/** Courbe du soleil sur 24 h : partie diurne en surbrillance, point = position actuelle du soleil. */
object SunArc {
    fun bitmap(
        context: Context,
        w: Int,
        h: Int,
        color: Int,
        track: Int,
        density: Float,
        labelPx: Float = 0f,
    ): Bitmap? {
        if (w < 8 || h < 8) return null
        val (rise, set) = Dynamic.sunTimes(context)
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val inset = 6f * density
        val labels = labelPx > 0f
        // Avec étiquettes : la courbe occupe le haut, les heures de lever/coucher le bas.
        val curveH = if (labels) h - labelPx * 1.9f else h.toFloat()
        val horizon = curveH * 0.62f
        val noon = (rise + set) / 2f / 1440f
        val c0 = cos(2 * Math.PI * (rise / 1440f - noon)).toFloat()
        val k = min((horizon - curveH * 0.12f) / (1f - c0).coerceAtLeast(0.05f), (curveH * 0.96f - horizon) / (1f + c0).coerceAtLeast(0.05f))
        fun x(t: Float) = inset + t * (w - 2 * inset)
        fun y(t: Float) = horizon - k * (cos(2 * Math.PI * (t - noon)).toFloat() - c0)

        val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.4f * density; this.color = track
        }
        c.drawLine(0f, horizon, w.toFloat(), horizon, Paint(thin).apply { alpha = (Color.alpha(track) * 0.6f).toInt() })
        val full = Path()
        val steps = 96
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            if (i == 0) full.moveTo(x(t), y(t)) else full.lineTo(x(t), y(t))
        }
        c.drawPath(full, thin)

        val day = Path()
        val t0 = rise / 1440f
        val t1 = set / 1440f
        for (i in 0..48) {
            val t = t0 + (t1 - t0) * i / 48f
            if (i == 0) day.moveTo(x(t), y(t)) else day.lineTo(x(t), y(t))
        }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f * density; strokeCap = Paint.Cap.ROUND; this.color = color
            setShadowLayer(6f * density, 0f, 0f, color)
        }
        c.drawPath(day, glow)

        val dash = Paint(thin).apply { pathEffect = DashPathEffect(floatArrayOf(3f * density, 3f * density), 0f) }
        val dashEnd = if (labels) curveH + labelPx * 0.15f else h.toFloat()
        c.drawLine(x(t0), horizon, x(t0), dashEnd, dash)
        c.drawLine(x(t1), horizon, x(t1), dashEnd, dash)
        if (labels) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                alpha = 235
                textSize = labelPx
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val base = h - labelPx * 0.35f
            listOf(t0 to "↑ " + Dynamic.hhmm(rise), t1 to "↓ " + Dynamic.hhmm(set)).forEach { (t, s) ->
                val half = tp.measureText(s) / 2f
                c.drawText(s, x(t).coerceIn(half, w - half), base, tp)
            }
        }

        val tn = now / 1440f
        val isDay = now in rise..set
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (isDay) Color.WHITE else track
            if (isDay) setShadowLayer(8f * density, 0f, 0f, color)
        }
        c.drawCircle(x(tn), y(tn), 4.5f * density, dot)
        if (isDay) c.drawCircle(x(tn), y(tn), 4.5f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.5f * density; this.color = color
        })
        return bmp
    }
}
