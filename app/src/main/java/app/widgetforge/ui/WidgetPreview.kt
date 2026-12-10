package app.widgetforge.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.widgetforge.data.WidgetStore
import app.widgetforge.render.BackgroundPainter
import app.widgetforge.render.Colors
import app.widgetforge.render.Dynamic
import app.widgetforge.render.Images
import app.widgetforge.render.SunArc
import app.widgetforge.render.DayNight
import app.widgetforge.render.Icons
import app.widgetforge.render.Dots
import app.widgetforge.render.VText
import app.widgetforge.render.Glass
import androidx.compose.ui.platform.LocalDensity
import app.widgetforge.spec.Background
import app.widgetforge.spec.Node
import app.widgetforge.spec.WidgetSpec
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fond « fond d'écran » derrière les aperçus pour juger la transparence. */
@Composable
fun PreviewFrame(spec: WidgetSpec?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
            .padding(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (spec != null) WidgetPreview(spec, Modifier.fillMaxWidth()) else Text("Aperçu indisponible")
    }
}

@Composable
fun WidgetPreview(spec: WidgetSpec, modifier: Modifier = Modifier) {
    Colors.night = DayNight.isNight(LocalContext.current, spec.id)
    val ratio = (spec.design.width / spec.design.height).coerceIn(0.4f, 4f)
    BoxWithConstraints(modifier.aspectRatio(ratio)) {
        val scale = maxWidth.value / spec.design.width
        val radius = spec.radius * scale
        val glass = spec.background.type == "glass"
        if (glass) {
            val ctx = LocalContext.current
            val d = LocalDensity.current.density
            val wPx = (maxWidth.value * d).toInt()
            val hPx = (maxHeight.value * d).toInt()
            val bmp = remember(wPx, hPx, spec.id, spec.version) { Glass.bitmap(ctx, spec.background, wPx, hPx, radius * d, null, d) }
            if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { if (!glass) drawBg(spec.background, radius * density) }
                .padding((spec.padding * scale).dp),
            contentAlignment = Alignment.Center,
        ) {
            spec.background.watermark?.let { w ->
                val ctx = LocalContext.current
                val d = LocalDensity.current.density
                val text = Dynamic.expand(ctx, w.text.orEmpty(), 0, w.upper)
                val night = Colors.night
                val wm = remember(text, scale, night, w) {
                    VText.bitmap(text, w.size * scale * d, Colors.parse(w.color, 0x33FFFFFF), app.widgetforge.render.Fonts.family(w.font, w.weight), w.weight == "bold" || w.weight == "black")
                }
                if (wm != null) {
                    Image(
                        wm.asImageBitmap(), null,
                        Modifier
                            .align(Alignment.TopStart)
                            .offset(x = (-spec.padding * scale * 0.4f).dp)
                            .size((wm.width / d).dp, (wm.height / d).dp),
                    )
                }
            }
            PNode(spec.root, spec, scale, Modifier.fillMaxSize(), null)
        }
    }
}

private fun DrawScope.drawBg(bg: Background, r: Float) {
    val cols = BackgroundPainter.colors(bg)
    if (cols.isEmpty()) return
    val brush = if (cols.distinct().size == 1) {
        SolidColor(Color(cols[0]))
    } else {
        val p = BackgroundPainter.points(bg.angle, size.width, size.height)
        Brush.linearGradient(cols.map { Color(it) }, start = Offset(p[0], p[1]), end = Offset(p[2], p[3]))
    }
    drawRoundRect(brush = brush, cornerRadius = CornerRadius(r, r))
}

@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000 - now % 1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

private fun hAlign(a: String?, d: Alignment.Horizontal) = when (a) {
    "start", "left" -> Alignment.Start
    "center" -> Alignment.CenterHorizontally
    "end", "right" -> Alignment.End
    else -> d
}

private fun vAlign(a: String?, d: Alignment.Vertical) = when (a) {
    "top" -> Alignment.Top
    "center" -> Alignment.CenterVertically
    "bottom" -> Alignment.Bottom
    else -> d
}

private fun boxAlign(h: String?, v: String?): Alignment = when (v) {
    "top" -> when (h) { "start", "left" -> Alignment.TopStart; "end", "right" -> Alignment.TopEnd; else -> Alignment.TopCenter }
    "bottom" -> when (h) { "start", "left" -> Alignment.BottomStart; "end", "right" -> Alignment.BottomEnd; else -> Alignment.BottomCenter }
    else -> when (h) { "start", "left" -> Alignment.CenterStart; "end", "right" -> Alignment.CenterEnd; else -> Alignment.Center }
}

private fun weightOf(w: String?) = when (w) {
    "thin" -> FontWeight.Thin
    "light" -> FontWeight.Light
    "medium" -> FontWeight.Medium
    "bold" -> FontWeight.Bold
    "black" -> FontWeight.Black
    else -> FontWeight.Normal
}

private fun familyOf(f: String?) = when (f) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    "cursive" -> FontFamily.Cursive
    else -> FontFamily.SansSerif
}

private fun textAlignOf(a: String?) = when (a) {
    "center" -> TextAlign.Center
    "end", "right" -> TextAlign.End
    else -> TextAlign.Start
}

@Composable
private fun PText(text: String, n: Node, s: Float, m: Modifier, inherited: String?) {
    Text(
        text = text,
        modifier = m,
        color = Color(Colors.parse(n.color, Colors.WHITE)),
        fontSize = (n.size * s / LocalDensity.current.fontScale).sp,
        fontWeight = weightOf(n.weight),
        fontFamily = familyOf(n.font),
        textAlign = textAlignOf(n.align ?: inherited),
        maxLines = n.maxLines ?: Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PNode(n: Node, spec: WidgetSpec, s: Float, base: Modifier, inherited: String?) {
    val ctx = LocalContext.current
    var m = base
    n.width?.let { m = m.width((it * s).dp) }
    if (n.type == "row" && n.width == null && !n.fill && n.children.any { it.fill }) m = m.fillMaxWidth()
    n.height?.let { m = m.height((it * s).dp) }
    n.background?.let { bg ->
        val r = (n.radius ?: 0f) * s
        m = m.drawBehind { drawBg(bg, r * density) }
    }
    n.padding?.let { m = m.padding((it * s).dp) }
    val gap = (n.spacing * s).dp

    when (n.type) {
        "column" -> Column(
            modifier = m,
            verticalArrangement = Arrangement.spacedBy(gap, vAlign(n.valign, Alignment.CenterVertically)),
            horizontalAlignment = hAlign(n.align, Alignment.Start),
        ) {
            n.children.take(10).forEach { c ->
                PNode(c, spec, s, if (c.fill) Modifier.weight(1f) else Modifier, n.align ?: inherited)
            }
        }

        "row" -> Row(
            modifier = m,
            horizontalArrangement = Arrangement.spacedBy(gap, hAlign(n.align, Alignment.Start)),
            verticalAlignment = vAlign(n.valign, Alignment.CenterVertically),
        ) {
            n.children.take(10).forEach { c ->
                PNode(c, spec, s, if (c.fill) Modifier.weight(1f) else Modifier, inherited)
            }
        }

        "box", "stack" -> Box(m, contentAlignment = boxAlign(n.align, n.valign)) {
            n.children.take(10).forEach { c -> PNode(c, spec, s, Modifier, n.align ?: inherited) }
        }

        "text" -> PText(Dynamic.expand(ctx, n.text.orEmpty(), 0, n.upper), n, s, m, inherited)

        "vtext" -> {
            val density = LocalDensity.current.density
            val text = Dynamic.expand(ctx, n.text.orEmpty(), 0, n.upper)
            val night = Colors.night
            val bmp = remember(text, s, night, n) {
                VText.bitmap(text, n.size * s * density, Colors.parse(n.color, Colors.WHITE), app.widgetforge.render.Fonts.family(n.font, n.weight), n.weight == "bold" || n.weight == "black")
            }
            if (bmp != null) Image(bmp.asImageBitmap(), null, m.size((bmp.width / density).dp, (bmp.height / density).dp))
        }
        "icon" -> {
            val sizeDp = n.size * s
            val density = LocalDensity.current.density
            val night = Colors.night
            val bmp = remember(n, sizeDp, night) { Icons.bitmap(ctx, n.name, (sizeDp * density).toInt(), Colors.parse(n.color, Colors.WHITE)) }
            if (bmp != null) Image(bmp.asImageBitmap(), null, m.size(sizeDp.dp))
        }
        "dots" -> {
            val h = (n.height ?: 60f) * s
            BoxWithConstraints((if (n.width == null) m.fillMaxWidth() else m).height(h.dp)) {
                val density = LocalDensity.current.density
                val wPx = (maxWidth.value * density).toInt()
                val hPx = (h * density).toInt()
                val minute = rememberNow() / 60_000
                val night = Colors.night
                val bmp = remember(wPx, hPx, minute, night, n) {
                    Dots.bitmap(
                        wPx, hPx, n.cols, n.rows, Dynamic.progress(ctx, n.source, 0, n.max),
                        Colors.parse(n.color, Colors.WHITE), Colors.parse(n.track, 0x33FFFFFF),
                    )
                }
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            }
        }
        "sunarc" -> {
            val h = (n.height ?: 48f) * s
            BoxWithConstraints((if (n.width == null) m.fillMaxWidth() else m).height(h.dp)) {
                val density = LocalDensity.current.density
                val wPx = (maxWidth.value * density).toInt()
                val hPx = (h * density).toInt()
                val minute = rememberNow() / 60_000
                val bmp = remember(wPx, hPx, minute) {
                    SunArc.bitmap(
                        ctx, wPx, hPx, Colors.parse(n.color, 0xFFFFC86B.toInt()), Colors.parse(n.track, 0x80FFFFFF.toInt()), density,
                        if (n.labels) n.size * s * density else 0f,
                    )
                }
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            }
        }

        "clock", "date" -> {
            val now = rememberNow()
            val pattern = n.format ?: if (n.type == "clock") "HH:mm" else "EEEE d MMMM"
            val fmt = remember(pattern) {
                runCatching { SimpleDateFormat(pattern, Locale.getDefault()) }.getOrElse { SimpleDateFormat("HH:mm", Locale.getDefault()) }
            }
            PText(fmt.format(Date(now)).let { if (n.upper) it.uppercase() else it }, n, s, m, inherited)
        }

        "progress" -> {
            val p = Dynamic.progress(ctx, n.source, 0, n.max)
            val h = (n.height ?: 6f) * s
            val shape = RoundedCornerShape(50)
            Box(
                (if (n.width == null) m.fillMaxWidth() else m)
                    .height(h.dp)
                    .clip(shape)
                    .background(Color(Colors.parse(n.track, 0x33FFFFFF))),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(p)
                        .clip(shape)
                        .background(Color(Colors.parse(n.color, Colors.WHITE))),
                )
            }
        }

        "image" -> {
            val file = WidgetStore.get(ctx).asset(spec.id, n.src)
            val bmp = remember(file?.path) { file?.let { Images.decode(it, 512) } }
            if (bmp != null) {
                Image(bmp.asImageBitmap(), contentDescription = null, modifier = m, contentScale = ContentScale.Fit)
            } else {
                Box(
                    m.size(((n.width ?: 32f) * s).dp, ((n.height ?: 32f) * s).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x33FFFFFF)),
                )
            }
        }

        "hourly" -> {
            val slots = Dynamic.hourly(ctx, n.count, n.step)
            val main = Color(Colors.parse(n.color, Colors.WHITE))
            val muted = Color(Colors.parse(n.track, 0xB3FFFFFF.toInt()))
            Row((if (n.width == null) m.fillMaxWidth() else m), verticalAlignment = Alignment.CenterVertically) {
                slots.forEach { slot ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(slot.label, color = muted, fontSize = (n.size * 0.85f * s / LocalDensity.current.fontScale).sp, fontFamily = familyOf(n.font), maxLines = 1)
                        Text(slot.icon, fontSize = (n.size * 1.15f * s / LocalDensity.current.fontScale).sp, maxLines = 1)
                        Text(slot.temp, color = main, fontSize = (n.size * s / LocalDensity.current.fontScale).sp, fontWeight = FontWeight.Bold, fontFamily = familyOf(n.font), maxLines = 1)
                    }
                }
            }
        }

        "spacer" -> Spacer(if (n.width == null && n.height == null) m.size((n.size * s).dp) else m)
    }
}
