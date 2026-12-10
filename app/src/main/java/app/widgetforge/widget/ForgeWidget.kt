package app.widgetforge.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import app.widgetforge.render.SunArc
import app.widgetforge.render.DayNight
import app.widgetforge.render.Icons
import app.widgetforge.render.Dots
import app.widgetforge.render.VText
import app.widgetforge.render.Glass
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.widgetforge.R
import app.widgetforge.data.Bindings
import app.widgetforge.data.WidgetStore
import app.widgetforge.render.BackgroundPainter
import app.widgetforge.render.Colors
import app.widgetforge.render.Dynamic
import app.widgetforge.render.Fonts
import app.widgetforge.render.Images
import app.widgetforge.spec.Node
import app.widgetforge.spec.WidgetSpec
import app.widgetforge.ui.MainActivity
import kotlin.math.max
import kotlin.math.min

/**
 * Un seul fournisseur de widget, redimensionnable, qui affiche n'importe quel widget installé.
 * Les horloges utilisent TextClock (mise à jour par le système, zéro réveil de l'app).
 */
class ForgeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            // Lire l'état force une recomposition à chaque rafraîchissement.
            val state = currentState<Preferences>()
            val ctx = LocalContext.current
            val widgetId = Bindings.get(ctx, appWidgetId)
            val spec = widgetId?.let { WidgetStore.get(ctx).load(it) }
            if (spec == null) {
                Unbound(appWidgetId, missing = widgetId != null)
            } else {
                SpecContent(spec, appWidgetId, WidgetAction.counterOf(state, spec))
            }
        }
    }
}

private class Ctx(
    val context: Context,
    val spec: WidgetSpec,
    val scale: Float,
    val appWidgetId: Int,
    val counter: Int,
    val innerWidthDp: Float,
) {
    /** Échelle des textes en sp, corrigée de la taille de police du téléphone. */
    val ts: Float = scale / context.resources.configuration.fontScale.coerceAtLeast(0.5f)
}

private fun configIntent(context: Context, appWidgetId: Int): Intent =
    Intent(context, ConfigActivity::class.java)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        .setData(Uri.parse("widgetforge://config/$appWidgetId"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Action Glance pour une valeur de `tap` (ouvrir une app/URL, ou action interne : refresh, counter:…). */
private fun tapAction(context: Context, tap: String?, appWidgetId: Int): Action? {
    if (tap.isNullOrBlank() || tap == "none") return null
    if (tap == "refresh" || tap.startsWith("counter:")) {
        return actionRunCallback<WidgetAction>(actionParametersOf(WidgetAction.OP to tap))
    }
    return tapIntent(context, tap, appWidgetId)?.let { actionStartActivity(it) }
}

internal fun tapIntent(context: Context, tap: String, appWidgetId: Int): Intent? {
    val intent = when {
        tap == "app" -> Intent(context, MainActivity::class.java)
        tap == "config" -> return configIntent(context, appWidgetId)
        tap == "clock" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        tap == "weather" -> app.widgetforge.data.WeatherApps.launchIntent(context)
        tap == "calendar" -> Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build())
        tap.startsWith("https://") || tap.startsWith("http://") -> Intent(Intent.ACTION_VIEW, Uri.parse(tap))
        else -> return null
    }
    return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

@Composable
private fun Unbound(appWidgetId: Int, missing: Boolean) {
    val ctx = LocalContext.current
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xE6101418))
            .cornerRadius(24.dp)
            .clickable(actionStartActivity(configIntent(ctx, appWidgetId)))
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (missing) "Widget supprimé\nTouchez pour en choisir un autre" else "Touchez pour choisir un widget",
            style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun SpecContent(spec: WidgetSpec, appWidgetId: Int, counter: Int) {
    val context = LocalContext.current
    Colors.night = DayNight.isNight(context, spec.id)
    val size = LocalSize.current
    val wDp = max(size.width.value, 40f)
    val hDp = max(size.height.value, 40f)
    val scale = min(wDp / spec.design.width, hDp / spec.design.height).coerceIn(0.55f, 1.8f)

    // Fond rendu en bitmap à la taille réelle : dégradés et coins arrondis identiques sur toutes les versions d'Android.
    val density = context.resources.displayMetrics.density
    val f = min(density * 0.75f, 900f / max(wDp, hDp))
    val glass = spec.background.type == "glass"
    val bg = if (glass) {
        Glass.bitmap(context, spec.background, (wDp * f).toInt(), (hDp * f).toInt(), spec.radius * f, appWidgetId, f)
    } else {
        BackgroundPainter.bitmap(spec.background, (wDp * f).toInt(), (hDp * f).toInt(), spec.radius * f)
    }

    // Filigrane (ex. jour vertical) dessiné dans le fond, derrière le contenu.
    spec.background.watermark?.let { w ->
        if (bg != null) {
            val wm = VText.bitmap(
                Dynamic.expand(context, w.text.orEmpty(), counter, w.upper),
                w.size * scale * f,
                Colors.parse(w.color, 0x33FFFFFF),
                Fonts.family(w.font, w.weight),
                w.weight == "bold" || w.weight == "black",
            )
            if (wm != null) {
                val off = spec.padding * scale * f
                android.graphics.Canvas(bg).drawBitmap(wm, off * 0.6f, off, null)
            }
        }
    }

    var modifier = GlanceModifier.fillMaxSize()
    if (bg != null) modifier = modifier.background(ImageProvider(bg), ContentScale.FillBounds)
    if (glass) {
        // Passe par TapActivity : récupère la position du widget (pour aligner le flou) puis ouvre la cible.
        modifier = modifier.clickable(actionStartActivity(TapActivity.intent(context, appWidgetId, spec.tap)))
    } else {
        tapAction(context, spec.tap, appWidgetId)?.let { modifier = modifier.clickable(it) }
    }

    val ctx = Ctx(context, spec, scale, appWidgetId, counter, wDp - 2 * spec.padding * scale)
    Box(modifier = modifier.padding((spec.padding * scale).dp), contentAlignment = Alignment.Center) {
        RenderNode(spec.root, ctx, GlanceModifier.fillMaxSize(), inheritedAlign = null)
    }
}

private fun hAlign(a: String?, default: Alignment.Horizontal) = when (a) {
    "start", "left" -> Alignment.Horizontal.Start
    "center" -> Alignment.Horizontal.CenterHorizontally
    "end", "right" -> Alignment.Horizontal.End
    else -> default
}

private fun vAlign(a: String?, default: Alignment.Vertical) = when (a) {
    "top" -> Alignment.Vertical.Top
    "center" -> Alignment.Vertical.CenterVertically
    "bottom" -> Alignment.Vertical.Bottom
    else -> default
}

private fun textAlign(a: String?) = when (a) {
    "center" -> TextAlign.Center
    "end", "right" -> TextAlign.End
    else -> TextAlign.Start
}

/** Taille (dp) du texte affiché par un TextClock : texte du moment, chiffres remplacés par le plus large, + marge. */
private fun clockSize(fmt: String, n: Node, s: Float): Pair<Float, Float> {
    var sample = runCatching { java.text.SimpleDateFormat(fmt, java.util.Locale.getDefault()).format(java.util.Date()) }
        .getOrDefault("00:00")
    sample = sample.map { if (it.isDigit()) '0' else it }.joinToString("")
    if (n.upper) sample = sample.uppercase()
    val bold = n.weight == "bold" || n.weight == "black"
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = n.size * s
        typeface = android.graphics.Typeface.create(Fonts.family(n.font, n.weight), if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        if (n.upper && n.font == "mono") letterSpacing = 0.12f
    }
    val fm = p.fontMetrics
    return (p.measureText(sample) * 1.12f + 4f) to ((fm.descent - fm.ascent) * 1.05f)
}

private fun clockLayout(font: String?, weight: String?, upper: Boolean = false): Int = when (font) {
    "serif" -> R.layout.tc_serif
    "mono" -> if (upper) R.layout.tc_mono_caps else R.layout.tc_mono
    "condensed" -> R.layout.tc_condensed
    else -> when (weight) {
        "thin" -> R.layout.tc_thin
        "light" -> R.layout.tc_light
        "medium" -> R.layout.tc_medium
        "bold" -> R.layout.tc_bold
        "black" -> R.layout.tc_black
        else -> R.layout.tc_regular
    }
}

@Composable
private fun RenderNode(n: Node, r: Ctx, base: GlanceModifier, inheritedAlign: String?) {
    val s = r.scale
    var m = base
    n.width?.let { m = m.width((it * s).dp) }
    // Une ligne contenant un élément extensible occupe toute la largeur disponible.
    if (n.type == "row" && n.width == null && !n.fill && n.children.any { it.fill }) m = m.fillMaxWidth()
    n.height?.let { m = m.height((it * s).dp) }
    n.background?.let { bg ->
        val c = BackgroundPainter.colors(bg)
        if (c.isNotEmpty()) m = m.background(Color(c[0]))
        n.radius?.let { m = m.cornerRadius((it * s).dp) }
    }
    n.padding?.let { m = m.padding((it * s).dp) }
    tapAction(r.context, n.tap, r.appWidgetId)?.let { m = m.clickable(it) }
    val gap = (n.spacing * s).dp

    when (n.type) {
        "column" -> Column(
            modifier = m,
            horizontalAlignment = hAlign(n.align, Alignment.Horizontal.Start),
            verticalAlignment = vAlign(n.valign, Alignment.Vertical.CenterVertically),
        ) {
            n.children.take(10).forEachIndexed { i, c ->
                var cm: GlanceModifier = if (c.fill) GlanceModifier.defaultWeight() else GlanceModifier
                if (i > 0 && n.spacing > 0f) cm = cm.padding(top = gap)
                RenderNode(c, r, cm, n.align ?: inheritedAlign)
            }
        }

        "row" -> Row(
            modifier = m,
            horizontalAlignment = hAlign(n.align, Alignment.Horizontal.Start),
            verticalAlignment = vAlign(n.valign, Alignment.Vertical.CenterVertically),
        ) {
            n.children.take(10).forEachIndexed { i, c ->
                var cm: GlanceModifier = if (c.fill) GlanceModifier.defaultWeight() else GlanceModifier
                if (i > 0 && n.spacing > 0f) cm = cm.padding(start = gap)
                RenderNode(c, r, cm, inheritedAlign)
            }
        }

        "box", "stack" -> Box(
            modifier = m,
            contentAlignment = Alignment(
                hAlign(n.align, Alignment.Horizontal.CenterHorizontally),
                vAlign(n.valign, Alignment.Vertical.CenterVertically),
            ),
        ) {
            n.children.take(10).forEach { c -> RenderNode(c, r, GlanceModifier, n.align ?: inheritedAlign) }
        }

        "text" -> Text(
            text = Dynamic.expand(r.context, n.text.orEmpty(), r.counter, n.upper),
            modifier = m,
            maxLines = n.maxLines ?: Int.MAX_VALUE,
            style = TextStyle(
                color = ColorProvider(Color(Colors.parse(n.color, Colors.WHITE))),
                fontSize = (n.size * r.ts).sp,
                fontWeight = if (n.weight == "bold") FontWeight.Bold else FontWeight.Normal,
                fontFamily = FontFamily(Fonts.family(n.font, n.weight)),
                textAlign = textAlign(n.align ?: inheritedAlign),
            ),
        )

        "clock", "date" -> {
            val fmt = n.format ?: if (n.type == "clock") "HH:mm" else "EEEE d MMMM"
            val rv = RemoteViews(r.context.packageName, clockLayout(n.font, n.weight, n.upper))
            rv.setTextViewTextSize(R.id.clock, TypedValue.COMPLEX_UNIT_DIP, n.size * s)
            rv.setTextColor(R.id.clock, Colors.parse(n.color, Colors.WHITE))
            rv.setCharSequence(R.id.clock, "setFormat24Hour", fmt)
            rv.setCharSequence(R.id.clock, "setFormat12Hour", fmt)
            val gravity = when (n.align ?: inheritedAlign) {
                "end", "right" -> android.view.Gravity.END
                "center" -> android.view.Gravity.CENTER_HORIZONTAL
                else -> android.view.Gravity.START
            } or android.view.Gravity.CENTER_VERTICAL
            rv.setInt(R.id.clock, "setGravity", gravity)
            // Les lanceurs ne mesurent pas toujours une vue externe : on donne une taille explicite au TextClock.
            var cm = m
            if (n.width == null) {
                val (wDp, hDp) = clockSize(fmt, n, s)
                cm = cm.width(wDp.dp).height(hDp.dp)
            }
            AndroidRemoteViews(remoteViews = rv, modifier = cm)
        }

        "progress" -> {
            val h = (n.height ?: 6f) * s
            var pm = if (n.width == null) m.fillMaxWidth() else m
            pm = pm.height(h.dp).cornerRadius((h / 2f).dp)
            LinearProgressIndicator(
                progress = Dynamic.progress(r.context, n.source, r.counter, n.max),
                modifier = pm,
                color = ColorProvider(Color(Colors.parse(n.color, Colors.WHITE))),
                backgroundColor = ColorProvider(Color(Colors.parse(n.track, 0x33FFFFFF))),
            )
        }

        "image" -> {
            val file = WidgetStore.get(r.context).asset(r.spec.id, n.src)
            val bmp = file?.let { Images.decode(it, 512) }
            if (bmp != null) {
                Image(
                    provider = ImageProvider(bmp),
                    contentDescription = null,
                    modifier = m,
                    contentScale = ContentScale.Fit,
                )
            }
        }

        "vtext" -> {
            val density = r.context.resources.displayMetrics.density
            val bmp = VText.bitmap(
                Dynamic.expand(r.context, n.text.orEmpty(), r.counter, n.upper),
                n.size * s * density,
                Colors.parse(n.color, Colors.WHITE),
                Fonts.family(n.font, n.weight),
                n.weight == "bold" || n.weight == "black",
            )
            if (bmp != null) {
                Image(
                    provider = ImageProvider(bmp),
                    contentDescription = null,
                    modifier = m.width((bmp.width / density).dp).height((bmp.height / density).dp),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }
        "icon" -> {
            val sizeDp = n.size * s
            val density = r.context.resources.displayMetrics.density
            val bmp = Icons.bitmap(r.context, n.name, (sizeDp * density).toInt(), Colors.parse(n.color, Colors.WHITE))
            if (bmp != null) {
                Image(provider = ImageProvider(bmp), contentDescription = null, modifier = m.size(sizeDp.dp), contentScale = ContentScale.Fit)
            }
        }
        "dots" -> {
            val hDp = (n.height ?: 60f) * s
            val wDp = ((n.width ?: (r.innerWidthDp / s)) * s).coerceAtLeast(16f)
            val density = r.context.resources.displayMetrics.density
            val k = min(density, 900f / wDp)
            val bmp = Dots.bitmap(
                (wDp * k).toInt(), (hDp * k).toInt(), n.cols, n.rows,
                Dynamic.progress(r.context, n.source, r.counter, n.max),
                Colors.parse(n.color, Colors.WHITE), Colors.parse(n.track, 0x33FFFFFF),
            )
            if (bmp != null) {
                Image(
                    provider = ImageProvider(bmp),
                    contentDescription = null,
                    modifier = (if (n.width == null) m.fillMaxWidth() else m).height(hDp.dp),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }
        "sunarc" -> {
            val hDp = (n.height ?: 48f) * s
            val wDp = ((n.width ?: (r.innerWidthDp / s)) * s).coerceAtLeast(16f)
            val density = r.context.resources.displayMetrics.density
            val k = min(density, 900f / wDp)
            val bmp = SunArc.bitmap(
                r.context,
                (wDp * k).toInt(),
                (hDp * k).toInt(),
                Colors.parse(n.color, 0xFFFFC86B.toInt()),
                Colors.parse(n.track, 0x80FFFFFF.toInt()),
                k,
                if (n.labels) n.size * s * k else 0f,
            )
            if (bmp != null) {
                Image(
                    provider = ImageProvider(bmp),
                    contentDescription = null,
                    modifier = (if (n.width == null) m.fillMaxWidth() else m).height(hDp.dp),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }

        "hourly" -> {
            val slots = Dynamic.hourly(r.context, n.count, n.step)
            val main = ColorProvider(Color(Colors.parse(n.color, Colors.WHITE)))
            val muted = ColorProvider(Color(Colors.parse(n.track, 0xB3FFFFFF.toInt())))
            val family = FontFamily(Fonts.family(n.font, n.weight))
            Row(modifier = (if (n.width == null) m.fillMaxWidth() else m), verticalAlignment = Alignment.Vertical.CenterVertically) {
                slots.forEach { slot ->
                    Column(modifier = GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.Horizontal.CenterHorizontally) {
                        Text(slot.label, style = TextStyle(color = muted, fontSize = (n.size * 0.85f * r.ts).sp, fontFamily = family, textAlign = TextAlign.Center), maxLines = 1)
                        Text(slot.icon, style = TextStyle(fontSize = (n.size * 1.15f * r.ts).sp, textAlign = TextAlign.Center), maxLines = 1)
                        Text(slot.temp, style = TextStyle(color = main, fontSize = (n.size * r.ts).sp, fontWeight = FontWeight.Bold, fontFamily = family, textAlign = TextAlign.Center), maxLines = 1)
                    }
                }
            }
        }

        "spacer" -> Spacer(modifier = if (n.width == null && n.height == null) m.size((n.size * s).dp) else m)
    }
}
