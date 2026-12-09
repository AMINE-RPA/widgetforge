package app.widgetforge.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Position du téléphone (même source que l'app Météo d'origine) : dernière position connue du système,
 * sans GPS actif ni service Google. Mise à jour quand l'app est ouverte ou qu'un widget est touché.
 */
object DeviceLocation {
    fun hasPermission(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Met à jour la position enregistrée. Renvoie vrai si elle a changé de plus de ~2 km. */
    suspend fun update(c: Context): Boolean = withContext(Dispatchers.IO) {
        if (!hasPermission(c)) return@withContext false
        val lm = c.getSystemService(LocationManager::class.java) ?: return@withContext false
        val best: Location = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time } ?: return@withContext false

        val old = WeatherStore.deviceLocation(c)
        if (old != null) {
            val d = FloatArray(1)
            Location.distanceBetween(old.lat, old.lon, best.latitude, best.longitude, d)
            if (d[0] < 2000f) return@withContext false
        }
        val name = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(c, Locale.getDefault()).getFromLocation(best.latitude, best.longitude, 1)
                ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
        }.getOrNull() ?: "Ma position"
        WeatherStore.setDeviceLocation(c, WeatherLocation(name, "Position du téléphone", best.latitude, best.longitude))
        true
    }
}
