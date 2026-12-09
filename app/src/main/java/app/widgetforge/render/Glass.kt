package app.widgetforge.render

import android.Manifest
import android.app.WallpaperManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Environment
import android.view.WindowManager
import app.widgetforge.spec.Background
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Fond « verre dépoli » : Android ne permet pas à un widget de flouter ce qui est derrière lui.
 * On lit donc le fond d'écran, on le floute une fois (mis en cache), puis on découpe la zone située
 * derrière le widget (position transmise par le lanceur à chaque toucher) et on ajoute voile, reflet et liseré.
 * Sans accès au fond d'écran : dégradé construit à partir des couleurs du fond d'écran.
 */
object Glass {
    private const val DOWNSCALE = 8
    @Volatile private var cache: Pair<Int, Bitmap>? = null
    @Volatile private var colorCache: Pair<Int, IntArray>? = null

    // ---------- Autorisation ----------
    fun hasAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    // ---------- Position du widget à l'écran ----------
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("bounds", Context.MODE_PRIVATE)

    /** Renvoie vrai si la position a changé. */
    fun saveBounds(c: Context, appWidgetId: Int, r: Rect): Boolean {
        val v = "${r.left},${r.top},${r.right},${r.bottom}"
        val p = prefs(c)
        if (p.getString("b$appWidgetId", null) == v) return false
        p.edit().putString("b$appWidgetId", v).commit()
        return true
    }

    fun bounds(c: Context, appWidgetId: Int?): Rect? {
        if (appWidgetId == null) return null
        val s = prefs(c).getString("b$appWidgetId", null) ?: return null
        val p = s.split(",").mapNotNull { it.toIntOrNull() }
        return if (p.size == 4) Rect(p[0], p[1], p[2], p[3]) else null
    }

    fun forget(c: Context, appWidgetId: Int) {
        prefs(c).edit().remove("b$appWidgetId").apply()
    }

    // ---------- Fond d'écran flouté ----------
    fun screenSize(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    private fun wallpaperId(wm: WallpaperManager): Int =
        runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(0)

    fun blurredWallpaper(ctx: Context): Bitmap? {
        if (!hasAccess(ctx)) return null
        val wm = WallpaperManager.getInstance(ctx)
        val id = wallpaperId(wm)
        cache?.let { if (it.first == id) return it.second }
        synchronized(this) {
            cache?.let { if (it.first == id) return it.second }
            val file = File(ctx.cacheDir, "wall-blur-$id.png")
            if (file.isFile) {
                BitmapFactory.decodeFile(file.path)?.let { cache = id to it; return it }
            }
            val d = runCatching { wm.drawable }.getOrNull() ?: return null
            val (sw, sh) = screenSize(ctx)
            val w = max(16, sw / DOWNSCALE)
            val h = max(16, sh / DOWNSCALE)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val dw = d.intrinsicWidth.takeIf { it > 0 } ?: w
            val dh = d.intrinsicHeight.takeIf { it > 0 } ?: h
            val s = max(w / dw.toFloat(), h / dh.toFloat())
            val c = Canvas(bmp)
            c.translate((w - dw * s) / 2f, (h - dh * s) / 2f)
            c.scale(s, s)
            d.setBounds(0, 0, dw, dh)
            d.draw(c)
            boxBlur(bmp, radius = 5, passes = 3)
            ctx.cacheDir.listFiles { f -> f.name.startsWith("wall-blur-") }?.forEach { it.delete() }
            runCatching { file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            cache = id to bmp
            return bmp
        }
    }

    private fun wallpaperColors(ctx: Context): IntArray {
        val wm = WallpaperManager.getInstance(ctx)
        val id = wallpaperId(wm)
        colorCache?.let { if (it.first == id) return it.second }
        val cols = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                val wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                listOfNotNull(wc?.primaryColor, wc?.secondaryColor, wc?.tertiaryColor).map { it.toArgb() }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val res = when (cols.size) {
            0 -> intArrayOf(0xFF8FB0B8.toInt(), 0xFF3E6A70.toInt())
            1 -> intArrayOf(cols[0], darken(cols[0]))
            else -> cols.toIntArray()
        }
        colorCache = id to res
        return res
    }

    private fun darken(c: Int) = Color.rgb((Color.red(c) * 0.6f).toInt(), (Color.green(c) * 0.6f).toInt(), (Color.blue(c) * 0.6f).toInt())

    // ---------- Composition ----------
    fun bitmap(ctx: Context, bg: Background, w: Int, h: Int, radius: Float, appWidgetId: Int?, density: Float): Bitmap? {
        if (w <= 0 || h <= 0) return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val base = blurredWallpaper(ctx)
        if (base != null) {
            val (sw, sh) = screenSize(ctx)
            val b = bounds(ctx, appWidgetId) ?: run {
                // Position inconnue : zone centrale de l'écran aux proportions du widget.
                val bw = (sw * 0.9f).toInt()
                val bh = (bw * h / w.toFloat()).toInt()
                val top = (sh * 0.3f).toInt()
                Rect((sw - bw) / 2, top, (sw + bw) / 2, top + bh)
            }
            val sx = base.width / sw.toFloat()
            val sy = base.height / sh.toFloat()
            val src = RectF(b.left * sx, b.top * sy, b.right * sx, b.bottom * sy)
            val m = Matrix()
            m.setRectToRect(src, rect, Matrix.ScaleToFit.FILL)
            paint.shader = BitmapShader(base, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        } else {
            val cols = wallpaperColors(ctx)
            paint.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), cols, null, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(rect, radius, radius, paint)

        // Voile teinté (couleurs du widget, translucides)
        val tintList = bg.colors.map { Colors.parse(it, 0x22FFFFFF) }.ifEmpty { listOfNotNull(bg.color?.let { Colors.parse(it, 0x22FFFFFF) }) }
        val tint = when (tintList.size) {
            0 -> intArrayOf(0x33FFFFFF, 0x14FFFFFF)
            1 -> intArrayOf(tintList[0], tintList[0])
            else -> tintList.toIntArray()
        }
        val p = BackgroundPainter.points(bg.angle, w.toFloat(), h.toFloat())
        c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(p[0], p[1], p[2], p[3], tint, null, Shader.TileMode.CLAMP)
        })

        // Reflet en haut
        c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h * 0.55f, intArrayOf(0x2EFFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        })

        // Liseré lumineux
        val sw2 = max(1f, density * 0.9f)
        val inset = RectF(sw2 / 2, sw2 / 2, w - sw2 / 2, h - sw2 / 2)
        c.drawRoundRect(inset, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sw2
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0x66FFFFFF, 0x1AFFFFFF, 0x40FFFFFF), null, Shader.TileMode.CLAMP)
        })
        return out
    }

    // ---------- Flou rapide (box blur séparable, 3 passes ≈ gaussien) ----------
    private fun boxBlur(bmp: Bitmap, radius: Int, passes: Int) {
        val w = bmp.width
        val h = bmp.height
        var src = IntArray(w * h)
        bmp.getPixels(src, 0, w, 0, 0, w, h)
        var dst = IntArray(w * h)
        repeat(passes) {
            blurPass(src, dst, w, h, radius, horizontal = true)
            blurPass(dst, src, w, h, radius, horizontal = false)
        }
        bmp.setPixels(src, 0, w, 0, 0, w, h)
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            var a = 0; var rr = 0; var g = 0; var b = 0
            fun idx(i: Int): Int {
                val k = min(len - 1, max(0, i))
                return if (horizontal) line * w + k else k * w + line
            }
            for (i in -r..r) {
                val px = src[idx(i)]
                a += px ushr 24; rr += (px shr 16) and 0xFF; g += (px shr 8) and 0xFF; b += px and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (b / div)
                val pOut = src[idx(i - r)]
                val pIn = src[idx(i + r + 1)]
                a += (pIn ushr 24) - (pOut ushr 24)
                rr += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                g += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                b += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }
}
