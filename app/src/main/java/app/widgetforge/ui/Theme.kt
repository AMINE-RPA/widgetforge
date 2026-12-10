package app.widgetforge.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design minimaliste noir et blanc, dans l'esprit des widgets. Suit le thème clair/sombre du téléphone. */
private val Light = lightColorScheme(
    primary = Color(0xFF1C1C1C),
    onPrimary = Color(0xFFF4F4F1),
    primaryContainer = Color(0xFF1C1C1C),
    onPrimaryContainer = Color(0xFFF4F4F1),
    secondary = Color(0xFF5C5C58),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E2DE),
    onSecondaryContainer = Color(0xFF1C1C1C),
    tertiaryContainer = Color(0xFFE2E2DE),
    onTertiaryContainer = Color(0xFF1C1C1C),
    background = Color(0xFFEDEDEA),
    onBackground = Color(0xFF1C1C1C),
    surface = Color(0xFFEDEDEA),
    onSurface = Color(0xFF1C1C1C),
    surfaceVariant = Color(0xFFCFCFCB),
    onSurfaceVariant = Color(0xFF6B6B67),
    surfaceContainer = Color(0xFFF7F7F5),
    surfaceContainerLow = Color(0xFFF7F7F5),
    surfaceContainerHigh = Color(0xFFF7F7F5),
    surfaceContainerHighest = Color(0xFFE2E2DE),
    outline = Color(0xFFB9B9B5),
    outlineVariant = Color(0xFFD6D6D2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF2F2F2),
    onPrimary = Color(0xFF141414),
    primaryContainer = Color(0xFFF2F2F2),
    onPrimaryContainer = Color(0xFF141414),
    secondary = Color(0xFFA5A5A1),
    onSecondary = Color(0xFF141414),
    secondaryContainer = Color(0xFF262626),
    onSecondaryContainer = Color(0xFFF2F2F2),
    tertiaryContainer = Color(0xFF262626),
    onTertiaryContainer = Color(0xFFF2F2F2),
    background = Color(0xFF0F0F0F),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF0F0F0F),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color(0xFF9A9A96),
    surfaceContainer = Color(0xFF1A1A1A),
    surfaceContainerLow = Color(0xFF1A1A1A),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF262626),
    outline = Color(0xFF4A4A4A),
    outlineVariant = Color(0xFF2E2E2E),
)

private val Mono = FontFamily.Monospace

private val Type = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Light, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Light),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Light),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontFamily = Mono, fontSize = 11.sp, letterSpacing = 1.2.sp),
        labelMedium = t.labelMedium.copy(fontFamily = Mono, letterSpacing = 1.sp),
    )
}

private val Shape = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(30.dp),
)

@Composable
fun ForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Type,
        shapes = Shape,
        content = content,
    )
}

fun formatBytes(b: Long): String = when {
    b < 1024 -> "$b o"
    b < 1024 * 1024 -> "%.1f Ko".format(b / 1024.0)
    else -> "%.1f Mo".format(b / 1048576.0)
}
