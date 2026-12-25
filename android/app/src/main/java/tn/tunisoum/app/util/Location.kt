package tn.tunisoum.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import tn.tunisoum.domain.GeoPoint
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Position approximative, demandée seulement quand la personne active « Autour de moi ». */
object Location {
    fun allowed(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Arrondie à environ 1 km avant tout usage : le serveur ne connaît jamais la position exacte. */
    @SuppressLint("MissingPermission")
    suspend fun approximate(c: Context): GeoPoint? {
        if (!allowed(c)) return null
        val lm = c.getSystemService(LocationManager::class.java) ?: return null
        val providers = lm.getProviders(true).filter { it != LocationManager.GPS_PROVIDER }
        val known = providers.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }?.takeIf { System.currentTimeMillis() - it.time < 3_600_000 }
        val now = known ?: providers.firstOrNull()?.let { p -> withTimeoutOrNull(10_000) { suspendCancellableCoroutine { k ->
            val cancel = CancellationSignal(); k.invokeOnCancellation { cancel.cancel() }
            LocationManagerCompat.getCurrentLocation(lm, p, cancel, ContextCompat.getMainExecutor(c)) { if (k.isActive) k.resume(it) }
        } } } ?: return null
        return round(now.latitude, now.longitude)
    }
    fun round(lat: Double, lon: Double) = GeoPoint((lat * 100).roundToInt() / 100.0, (lon * 100).roundToInt() / 100.0)
}
