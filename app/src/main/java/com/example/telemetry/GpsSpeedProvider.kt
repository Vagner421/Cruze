package com.example.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.diagnostics.DiagnosticLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Provedor offline de velocidade via GPS (LocationManager.GPS_PROVIDER) utilizado exclusivamente
 * enquanto o adaptador OBD-II Bluetooth ainda não concluiu conexão.
 */
class GpsSpeedProvider(
    private val context: Context,
    private val logger: DiagnosticLogger
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _gpsSpeedKmh = MutableStateFlow<Float?>(null)
    val gpsSpeedKmh: StateFlow<Float?> = _gpsSpeedKmh.asStateFlow()

    private var listening = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            _gpsSpeedKmh.value = if (location.hasSpeed()) {
                (location.speed * 3.6f).coerceAtLeast(0f)
            } else {
                null
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) {
            logger.info("GpsSpeed", "Provedor GPS habilitado.")
        }

        override fun onProviderDisabled(provider: String) {
            _gpsSpeedKmh.value = null
            logger.warn("GpsSpeed", "Provedor GPS desabilitado.")
        }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (listening) return
        if (!hasLocationPermission()) {
            _gpsSpeedKmh.value = null
            return
        }
        val lm = locationManager ?: return
        runCatching {
            val gpsEnabled = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
            if (!gpsEnabled) {
                _gpsSpeedKmh.value = null
                return
            }
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                0f,
                locationListener,
                Looper.getMainLooper()
            )
            listening = true
            logger.info("GpsSpeed", "Velocidade via GPS iniciada aguardando conexão OBD-II.")
        }.onFailure { err ->
            logger.warn("GpsSpeed", "Falha ao iniciar GPS: ${err.message}")
            _gpsSpeedKmh.value = null
        }
    }

    fun stop() {
        if (listening) {
            runCatching { locationManager?.removeUpdates(locationListener) }
            listening = false
        }
        _gpsSpeedKmh.value = null
    }
}
