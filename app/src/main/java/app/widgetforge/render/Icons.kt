package app.widgetforge.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.widgetforge.data.WeatherStore
import java.time.LocalTime
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Mode d'affichage des widgets : jour, nuit, ou auto (nuit entre le coucher et le lever du soleil). */
object DayNight {
    const val DAY = "day"
    const val NIGHT = "night"
    const val AUTO = "auto"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("display", Context.MODE_PRIVATE)

    fun mode(c: Context): String = prefs(c).getString("mode", AUTO) ?: AUTO

    fun setMode(c: Context, mode: String) {
        prefs(c).edit().putString("mode", mode).commit()
    }

    const val GLOBAL = "global"

    /** Mode propre à un widget : global (suit le réglage général), day ou night. */
    fun widgetMode(c: Context, id: String): String = prefs(c).getString("mode_$id", GLOBAL) ?: GLOBAL

    fun setWidgetMode(c: Context, id: String, mode: String) {
        prefs(c).edit().apply { if (mode == GLOBAL) remove("mode_$id") else putString("mode_$id", mode) }.commit()
    }

    fun isNight(c: Context, id: String?): Boolean = when (id?.let { widgetMode(c, it) } ?: GLOBAL) {
        DAY -> false
        NIGHT -> true
        else -> isNight(c)
    }

    fun isNight(c: Context): Boolean = when (mode(c)) {
        DAY -> false
        NIGHT -> true
        else -> {
            val (rise, set) = Dynamic.sunTimes(c)
            val now = LocalTime.now().let { it.hour * 60 + it.minute }
            now < rise || now >= set
        }
    }
}

/** Icônes monochromes dessinées (nettes à toutes les tailles, couleur au choix). */
object Icons {
    fun weatherName(c: Context): String {
        val w = WeatherStore.snapshot(c) ?: return "cloud"
        return when (w.code) {
            0 -> if (w.isDay) "sun" else "moon"
            1, 2 -> if (w.isDay) "partly" else "moon"
            3 -> "cloud"
            45, 48 -> "fog"
            in 51..67, in 80..82 -> "rain"
            in 71..77, 85, 86 -> "snow"
            in 95..99 -> "storm"
            else -> "cloud"
        }
    }

    fun bitmap(c: Context, name: String?, px: Int, color: Int): Bitmap? {
        if (px <= 0) return null
        val n = if (name == null || name == "weather") weatherName(c) else name
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.scale(px.toFloat(), px.toFloat())
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = 0.07f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        when (n) {
            "sun" -> sun(cv, 0.5f, 0.5f, 0.2f, fill, stroke)
            "moon" -> cv.drawPath(moon(), fill)
            "partly" -> {
                sun(cv, 0.36f, 0.36f, 0.14f, fill, stroke)
                cv.drawPath(cloud(0.08f, 0.16f, 0.92f), clear(fill))
                cv.drawPath(cloud(0.1f, 0.18f, 0.9f), fill)
            }
            "rain" -> {
                cv.drawPath(cloud(0.05f, -0.1f, 0.95f), fill)
                for (x in floatArrayOf(0.32f, 0.5f, 0.68f)) cv.drawLine(x, 0.74f, x - 0.06f, 0.9f, stroke)
            }
            "snow" -> {
                cv.drawPath(cloud(0.05f, -0.1f, 0.95f), fill)
                for ((x, y) in listOf(0.3f to 0.8f, 0.5f to 0.88f, 0.7f to 0.8f)) cv.drawCircle(x, y, 0.05f, fill)
            }
            "storm" -> {
                cv.drawPath(cloud(0.05f, -0.1f, 0.95f), fill)
                cv.drawPath(Path().apply {
                    moveTo(0.54f, 0.66f); lineTo(0.4f, 0.83f); lineTo(0.5f, 0.83f); lineTo(0.44f, 0.97f); lineTo(0.62f, 0.77f); lineTo(0.52f, 0.77f); close()
                }, fill)
            }
            "fog" -> {
                stroke.strokeWidth = 0.08f
                cv.drawLine(0.15f, 0.36f, 0.85f, 0.36f, stroke)
                cv.drawLine(0.25f, 0.52f, 0.75f, 0.52f, stroke)
                cv.drawLine(0.15f, 0.68f, 0.85f, 0.68f, stroke)
            }
            "clock" -> {
                cv.drawCircle(0.5f, 0.5f, 0.38f, stroke)
                cv.drawLine(0.5f, 0.5f, 0.5f, 0.27f, stroke)
                cv.drawLine(0.5f, 0.5f, 0.66f, 0.6f, stroke)
            }
            else -> cv.drawPath(cloud(0.05f, 0f, 0.95f), fill)
        }
        return bmp
    }

    private fun clear(p: Paint) = Paint(p).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }

    /** Nuage dans la boîte [l, r] en largeur, décalé verticalement de dy. */
    private fun cloud(l: Float, dy: Float, r: Float): Path {
        val w = r - l
        fun x(f: Float) = l + f * w
        fun y(f: Float) = dy + 0.5f + (f - 0.5f) * w
        val p = Path()
        p.addRoundRect(RectF(x(0.05f), y(0.5f), x(0.95f), y(0.78f)), 0.14f * w, 0.14f * w, Path.Direction.CW)
        val parts = listOf(
            Path().apply { addCircle(x(0.3f), y(0.55f), 0.2f * w, Path.Direction.CW) },
            Path().apply { addCircle(x(0.55f), y(0.45f), 0.26f * w, Path.Direction.CW) },
            Path().apply { addCircle(x(0.76f), y(0.6f), 0.18f * w, Path.Direction.CW) },
        )
        parts.forEach { p.op(it, Path.Op.UNION) }
        return p
    }

    private fun moon(): Path {
        val a = Path().apply { addCircle(0.5f, 0.5f, 0.32f, Path.Direction.CW) }
        val b = Path().apply { addCircle(0.66f, 0.38f, 0.28f, Path.Direction.CW) }
        a.op(b, Path.Op.DIFFERENCE)
        return a
    }

    private fun sun(cv: Canvas, cx: Float, cy: Float, r: Float, fill: Paint, stroke: Paint) {
        cv.drawCircle(cx, cy, r, fill)
        val s = Paint(stroke).apply { strokeWidth = r * 0.32f }
        for (i in 0 until 8) {
            val a = Math.PI * i / 4
            val c = cos(a).toFloat()
            val sn = sin(a).toFloat()
            cv.drawLine(cx + c * r * 1.45f, cy + sn * r * 1.45f, cx + c * r * 1.9f, cy + sn * r * 1.9f, s)
        }
    }
}

/** Grille de points : les premiers points (ligne par ligne) s'allument selon la progression. */
object Dots {
    fun bitmap(w: Int, h: Int, cols: Int, rows: Int, fraction: Float, on: Int, off: Int): Bitmap? {
        if (w <= 0 || h <= 0) return null
        val c = cols.coerceIn(1, 24)
        val r = rows.coerceIn(1, 12)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val cw = w / c.toFloat()
        val ch = h / r.toFloat()
        val rad = min(cw, ch) * 0.3f
        val lit = Math.round(fraction.coerceIn(0f, 1f) * c * r)
        val pOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = on }
        val pOff = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = off }
        for (i in 0 until c * r) {
            val cx = (i % c + 0.5f) * cw
            val cy = (i / c + 0.5f) * ch
            cv.drawCircle(cx, cy, max(1f, rad), if (i < lit) pOn else pOff)
        }
        return bmp
    }
}

/** Texte écrit à la verticale (lu de bas en haut), rendu en image. */
object VText {
    fun bitmap(text: String, sizePx: Float, color: Int, family: String, bold: Boolean): Bitmap? {
        if (text.isBlank() || sizePx <= 0f) return null
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = sizePx
            typeface = android.graphics.Typeface.create(family, if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            letterSpacing = 0.04f
        }
        val fm = p.fontMetrics
        val len = p.measureText(text)
        val thick = fm.descent - fm.ascent
        val w = max(1, kotlin.math.ceil(thick).toInt())
        val h = max(1, kotlin.math.ceil(len).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.translate(0f, h.toFloat())
        cv.rotate(-90f)
        cv.drawText(text, 0f, -fm.ascent, p)
        return bmp
    }
}
