package app.widgetforge.data

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Ouvre l'app Météo d'origine du téléphone (selon la marque), sinon la météo Google. */
object WeatherApps {
    val PACKAGES = listOf(
        "com.sec.android.daemonapp",            // Samsung Météo
        "com.miui.weather2",                    // Xiaomi / Redmi / POCO
        "com.huawei.android.totemweather",      // Huawei
        "com.hihonor.android.totemweather",     // Honor
        "com.oplus.weather.service",            // OPPO / OnePlus / realme (récents)
        "com.coloros.weather2",                 // OPPO (ColorOS)
        "net.oneplus.weather",                  // OnePlus (anciens)
        "com.oneplus.weather",
        "com.vivo.weather",                     // vivo
        "com.asus.weathertime",                 // ASUS
        "com.sonymobile.xperiaweather",         // Sony
        "com.motorola.timeweatherwidget",       // Motorola
        "com.lge.sizechangable.weather",        // LG
        "com.google.android.apps.weather",      // Google (Pixel, versions récentes)
    )

    fun launchIntent(context: Context): Intent {
        val pm = context.packageManager
        for (p in PACKAGES) {
            pm.getLaunchIntentForPackage(p)?.let { return it }
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=m%C3%A9t%C3%A9o"))
    }
}
