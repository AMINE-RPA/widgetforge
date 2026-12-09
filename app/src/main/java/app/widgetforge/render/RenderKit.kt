package app.widgetforge.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import app.widgetforge.spec.Background
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object Colors {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val DEFAULT_BG = 0xE6101418.toInt()

    fun parse(s: String?, fallback: Int): Int {
        if (s.isNullOrBlank()) return fallback
        return try {
            Color.parseColor(s.trim())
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

    fun progress(context: Context, source: String?): Float {
        val d = LocalDate.now()
        val f = dayFraction()
        val v = when (source) {
            "day" -> f
            "week" -> (d.dayOfWeek.value - 1 + f) / 7.0
            "month" -> (d.dayOfMonth - 1 + f) / d.lengthOfMonth()
            "year" -> (d.dayOfYear - 1 + f) / d.lengthOfYear()
            "battery" -> battery(context) / 100.0
            else -> 0.0
        }
        return v.toFloat().coerceIn(0f, 1f)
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

    fun expand(context: Context, text: String): String {
        if ('{' !in text) return text
        return token.replace(text) { m ->
            val arg = m.groupValues[2]
            when (val key = m.groupValues[1]) {
                "battery" -> battery(context).toString()
                "day%", "week%", "month%", "year%" -> (progress(context, key.dropLast(1)) * 100).toInt().toString()
                "daysUntil" -> daysUntil(arg).toString()
                "daysLeftYear" -> LocalDate.now().let { it.lengthOfYear() - it.dayOfYear }.toString()
                "dayOfYear" -> LocalDate.now().dayOfYear.toString()
                "week" -> LocalDate.now().get(WeekFields.ISO.weekOfWeekBasedYear()).toString()
                "year" -> LocalDate.now().year.toString()
                "greeting" -> greeting()
                else -> m.value
            }
        }
    }
}
