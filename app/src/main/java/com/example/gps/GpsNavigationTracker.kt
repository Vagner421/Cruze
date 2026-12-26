package com.example.gps

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.diagnostics.DiagnosticLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Rastreador leve de GPS ao vivo para a tela de Mapa GPS.
 * Fica ativo exclusivamente enquanto o usuário está na tela do mapa e é desligado
 * imediatamente ao sair ou colocar a launcher em segundo plano.
 */
class GpsNavigationTracker(
    private val context: Context,
    private val logger: DiagnosticLogger
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _state = MutableStateFlow(GpsNavigationState())
    val state: StateFlow<GpsNavigationState> = _state.asStateFlow()

    private var listening = false
    private var lastStableBearing: Float? = null

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            applyLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) {
            _state.value = _state.value.copy(
                providerEnabled = true,
                isNetworkAvailable = checkNetworkAvailable()
            )
        }

        override fun onProviderDisabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                _state.value = _state.value.copy(
                    providerEnabled = false,
                    hasFix = false,
                    speedKmh = null
                )
            }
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
        val permitted = hasLocationPermission()
        val networkOk = checkNetworkAvailable()
        if (!permitted) {
            _state.value = GpsNavigationState(
                hasPermission = false,
                providerEnabled = isGpsEnabled(),
                isNetworkAvailable = networkOk
            )
            return
        }
        if (listening) {
            _state.value = _state.value.copy(
                hasPermission = true,
                providerEnabled = isGpsEnabled(),
                isNetworkAvailable = networkOk
            )
            return
        }

        val lm = locationManager ?: return
        val gpsEnabled = isGpsEnabled()
        _state.value = _state.value.copy(
            hasPermission = true,
            providerEnabled = gpsEnabled,
            isNetworkAvailable = networkOk
        )

        runCatching {
            // Usa última posição conhecida apenas para centralizar rápido enquanto busca satélite
            val lastKnown = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (lastKnown != null && !_state.value.hasFix) {
                applyLocation(lastKnown, fromLastKnown = true)
            }

            if (gpsEnabled) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1f,
                    locationListener,
                    Looper.getMainLooper()
                )
                listening = true
                logger.info("GpsMap", "Rastreamento GPS ao vivo iniciado.")
            } else {
                logger.warn("GpsMap", "Provedor GPS desativado no dispositivo.")
            }
        }.onFailure { err ->
            logger.warn("GpsMap", "Falha ao iniciar Mapa GPS: ${err.message}")
        }
    }

    fun refreshConnectivityAndStatus() {
        _state.value = _state.value.copy(
            hasPermission = hasLocationPermission(),
            providerEnabled = isGpsEnabled(),
            isNetworkAvailable = checkNetworkAvailable()
        )
    }

    fun stop() {
        if (listening) {
            runCatching { locationManager?.removeUpdates(locationListener) }
            listening = false
            logger.info("GpsMap", "Rastreamento GPS ao vivo encerrado.")
        }
    }

    private fun applyLocation(location: Location, fromLastKnown: Boolean = false) {
        val speedKmh = if (location.hasSpeed()) {
            (location.speed * 3.6f).coerceAtLeast(0f)
        } else {
            null
        }
        val effectiveBearing = if (
            location.hasBearing() && (speedKmh == null || speedKmh >= GpsNavigationMath.MIN_BEARING_SPEED_KMH)
        ) {
            GpsNavigationMath.normalizeDegrees(location.bearing).also { lastStableBearing = it }
        } else {
            lastStableBearing ?: if (location.hasBearing()) GpsNavigationMath.normalizeDegrees(location.bearing) else null
        }

        _state.value = GpsNavigationState(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
            bearingDegrees = effectiveBearing,
            speedKmh = if (fromLastKnown) null else speedKmh,
            hasFix = !fromLastKnown || location.provider == LocationManager.GPS_PROVIDER,
            providerEnabled = true,
            hasPermission = true,
            isNetworkAvailable = checkNetworkAvailable(),
            lastUpdateMs = System.currentTimeMillis()
        )
    }

    private fun isGpsEnabled(): Boolean {
        val lm = locationManager ?: return false
        return runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun checkNetworkAvailable(): Boolean {
        val cm = connectivityManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return@runCatching false
                val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                cm.activeNetworkInfo?.isConnected == true
            }
        }.getOrDefault(false)
    }
}
