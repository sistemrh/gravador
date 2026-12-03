package com.sistemrh.sentinel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat

object LocationProvider : LocationListener {

    @Volatile
    var lastFix: Pair<Double, Double>? = null
        private set

    fun lastKnown(context: Context): Pair<Double, Double>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return lastFix
        }
        if (lastFix == null) {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val fix = runCatching { manager?.getLastKnownLocation(LocationManager.GPS_PROVIDER) }
                .getOrNull()
                ?: runCatching { manager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }
                    .getOrNull()
            fix?.let { lastFix = Pair(it.latitude, it.longitude) }
        }
        return lastFix
    }

    fun startUpdates(context: Context) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 30_000L, 0f, this, Looper.getMainLooper()
            )
            manager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, 30_000L, 0f, this, Looper.getMainLooper()
            )
        } catch (_: Exception) {
        }
    }

    fun stopUpdates(context: Context) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        runCatching { manager.removeUpdates(this) }
    }

    override fun onLocationChanged(location: Location) {
        lastFix = Pair(location.latitude, location.longitude)
    }

    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
