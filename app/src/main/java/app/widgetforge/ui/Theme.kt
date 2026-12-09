package app.widgetforge.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Composable
fun ForgeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFFA9B0FF), secondary = Color(0xFF6EE7C8), background = Color(0xFF101318), surface = Color(0xFF101318))
        else -> lightColorScheme(primary = Color(0xFF4F5BD5), secondary = Color(0xFF00A383))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun formatBytes(b: Long): String = when {
    b < 1024 -> "$b o"
    b < 1024 * 1024 -> "%.1f Ko".format(b / 1024.0)
    else -> "%.1f Mo".format(b / 1048576.0)
}
