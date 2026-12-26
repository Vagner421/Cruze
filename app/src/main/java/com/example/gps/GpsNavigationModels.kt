package com.example.gps

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan

enum class OfflineMapStorageTarget(val label: String) {
    INTERNAL("Memória interna"),
    USB("Pendrive USB")
}

data class StorageDestinationInfo(
    val target: OfflineMapStorageTarget,
    val label: String,
    val freeBytes: Long,
    val available: Boolean,
    val needsSafAuthorization: Boolean = false
)

data class TileCoordinate(
    val z: Int,
    val x: Int,
    val y: Int
)

data class MapBoundingBox(
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double
) {
    fun normalized(): MapBoundingBox = MapBoundingBox(
        north = max(north, south).coerceIn(-85.0511, 85.0511),
        south = min(north, south).coerceIn(-85.0511, 85.0511),
        east = east.coerceIn(-180.0, 180.0),
        west = west.coerceIn(-180.0, 180.0)
    )
}

data class GpsNavigationState(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val bearingDegrees: Float? = null,
    val speedKmh: Float? = null,
    val hasFix: Boolean = false,
    val providerEnabled: Boolean = true,
    val hasPermission: Boolean = false,
    val isNetworkAvailable: Boolean = true,
    val lastUpdateMs: Long = 0L
)

data class OfflineMapRegion(
    val id: String,
    val name: String,
    val fileName: String,
    val sizeBytes: Long,
    val tileCount: Int,
    val zoomMin: Int,
    val zoomMax: Int,
    val bounds: MapBoundingBox,
    val createdAtMs: Long,
    val storageTarget: OfflineMapStorageTarget = OfflineMapStorageTarget.INTERNAL,
    val storageRootPath: String? = null,
    val safDocumentUri: String? = null
)

data class OfflineAreaEstimate(
    val bounds: MapBoundingBox,
    val zoomMin: Int,
    val zoomMax: Int,
    val totalTiles: Int,
    val estimatedBytes: Long,
    val exceedsSafeLimit: Boolean
) {
    val estimatedMb: Float
        get() = estimatedBytes / (1024f * 1024f)
}

sealed interface OfflineDownloadState {
    data object Idle : OfflineDownloadState
    data class Downloading(
        val regionName: String,
        val target: OfflineMapStorageTarget,
        val completedTiles: Int,
        val totalTiles: Int,
        val currentZoom: Int
    ) : OfflineDownloadState {
        val progressFraction: Float
            get() = if (totalTiles > 0) (completedTiles.toFloat() / totalTiles.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Completed(val region: OfflineMapRegion) : OfflineDownloadState
    data class Failed(val message: String) : OfflineDownloadState
}

object GpsNavigationMath {
    const val DEFAULT_OFFLINE_ZOOM_MIN = 10
    const val DEFAULT_OFFLINE_ZOOM_MAX = 15
    const val MAX_OFFLINE_TILES = 2500
    const val ESTIMATED_BYTES_PER_TILE = 18_500L
    const val MIN_BEARING_SPEED_KMH = 3.0f

    // Faixas de zoom dinâmico para visão de direção (heading-up)
    const val ZOOM_STOPPED_MANEUVER = 17.2
    const val ZOOM_URBAN = 16.5
    const val ZOOM_AVENUE = 15.8
    const val ZOOM_HIGHWAY = 14.8
    private const val ZOOM_HYSTERESIS_KMH = 4.0f

    // Inclinação de câmera em perspectiva 3D de condução (graus)
    const val TILT_3D_MIN_DEGREES = 42f
    const val TILT_3D_MAX_DEGREES = 50f
    private const val TILT_SPEED_FULL_KMH = 80f

    private val CARDINALS = arrayOf("N", "NE", "L", "SE", "S", "SO", "O", "NO")

    fun normalizeDegrees(rawDegrees: Float): Float {
        var deg = rawDegrees % 360f
        if (deg < 0f) deg += 360f
        return deg
    }

    fun cardinalLabel(degrees: Float?): String {
        if (degrees == null) return "--"
        val normalized = normalizeDegrees(degrees)
        val index = ((normalized + 22.5f) / 45f).toInt() % 8
        return CARDINALS[index]
    }

    /**
     * Calcula a inclinação 3D da câmera de navegação:
     * - Retorna 0° quando em modo 2D, Norte para cima ou ao arrastar o mapa manualmente.
     * - Em visão de direção 3D, inclina suavemente entre 42° (parado/manobra) e 50° (rodovia).
     */
    fun computeDrivingTiltDegrees(
        speedKmh: Float?,
        is3dMode: Boolean,
        headingUp: Boolean,
        followVehicle: Boolean
    ): Float {
        if (!is3dMode || !headingUp || !followVehicle) return 0f
        val speed = (speedKmh ?: 0f).coerceIn(0f, TILT_SPEED_FULL_KMH)
        val fraction = speed / TILT_SPEED_FULL_KMH
        return TILT_3D_MIN_DEGREES + (TILT_3D_MAX_DEGREES - TILT_3D_MIN_DEGREES) * fraction
    }

    /**
     * Calcula o zoom ideal de direção conforme a velocidade, com histerese de ±4 km/h
     * para evitar oscilações constantes em semáforos ou trânsito lento.
     */
    fun computeDynamicZoom(speedKmh: Float?, currentTargetZoom: Double): Double {
        val speed = speedKmh?.coerceAtLeast(0f) ?: return ZOOM_URBAN
        return when {
            currentTargetZoom >= ZOOM_STOPPED_MANEUVER - 0.05 -> {
                if (speed > 15f + ZOOM_HYSTERESIS_KMH) tierZoomFor(speed) else ZOOM_STOPPED_MANEUVER
            }
            currentTargetZoom >= ZOOM_URBAN - 0.05 -> {
                when {
                    speed < 15f - ZOOM_HYSTERESIS_KMH -> ZOOM_STOPPED_MANEUVER
                    speed > 45f + ZOOM_HYSTERESIS_KMH -> tierZoomFor(speed)
                    else -> ZOOM_URBAN
                }
            }
            currentTargetZoom >= ZOOM_AVENUE - 0.05 -> {
                when {
                    speed < 45f - ZOOM_HYSTERESIS_KMH -> tierZoomFor(speed)
                    speed > 75f + ZOOM_HYSTERESIS_KMH -> ZOOM_HIGHWAY
                    else -> ZOOM_AVENUE
                }
            }
            else -> {
                if (speed < 75f - ZOOM_HYSTERESIS_KMH) tierZoomFor(speed) else ZOOM_HIGHWAY
            }
        }
    }

    private fun tierZoomFor(speedKmh: Float): Double = when {
        speedKmh < 15f -> ZOOM_STOPPED_MANEUVER
        speedKmh < 45f -> ZOOM_URBAN
        speedKmh < 75f -> ZOOM_AVENUE
        else -> ZOOM_HIGHWAY
    }

    /**
     * Chave numérica usada pelo `DatabaseFileArchive` / `SqliteArchiveTileWriter` do osmdroid:
     * `(((z << z) + x) << z) + y` — compatível com `OfflineTileProvider`.
     */
    fun osmdroidArchiveKey(z: Int, x: Int, y: Int): Long {
        val zl = z.toLong()
        return (((zl shl z) + x.toLong()) shl z) + y.toLong()
    }

    /**
     * Conta exatamente os tiles Web Mercator (EPSG:3857) dentro do retângulo visível
     * entre [zoomMin] e [zoomMax] para estimar tamanho e proteger contra downloads excessivos.
     */
    fun estimateOfflineTiles(
        box: MapBoundingBox,
        zoomMin: Int = DEFAULT_OFFLINE_ZOOM_MIN,
        zoomMax: Int = DEFAULT_OFFLINE_ZOOM_MAX
    ): OfflineAreaEstimate {
        val normalized = box.normalized()
        val zMin = min(zoomMin, zoomMax).coerceIn(1, 18)
        val zMax = max(zoomMin, zoomMax).coerceIn(1, 18)

        var total = 0L
        for (zoom in zMin..zMax) {
            val n = 1 shl zoom
            val xWest = lonToTileX(normalized.west, n)
            val xEast = lonToTileX(normalized.east, n)
            val yNorth = latToTileY(normalized.north, n)
            val ySouth = latToTileY(normalized.south, n)

            val xCount = if (xEast >= xWest) {
                (xEast - xWest + 1).toLong()
            } else {
                (n - xWest + xEast + 1).toLong()
            }
            val yCount = (max(yNorth, ySouth) - min(yNorth, ySouth) + 1).toLong()
            total += xCount * yCount
            if (total > 1_000_000L) break
        }

        val clampedTotal = total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return OfflineAreaEstimate(
            bounds = normalized,
            zoomMin = zMin,
            zoomMax = zMax,
            totalTiles = clampedTotal,
            estimatedBytes = clampedTotal.toLong() * ESTIMATED_BYTES_PER_TILE,
            exceedsSafeLimit = clampedTotal > MAX_OFFLINE_TILES
        )
    }

    fun enumerateTiles(
        box: MapBoundingBox,
        zoomMin: Int = DEFAULT_OFFLINE_ZOOM_MIN,
        zoomMax: Int = DEFAULT_OFFLINE_ZOOM_MAX,
        maxCount: Int = MAX_OFFLINE_TILES
    ): List<TileCoordinate> {
        val normalized = box.normalized()
        val zMin = min(zoomMin, zoomMax).coerceIn(1, 18)
        val zMax = max(zoomMin, zoomMax).coerceIn(1, 18)
        val result = ArrayList<TileCoordinate>()

        for (zoom in zMin..zMax) {
            val n = 1 shl zoom
            val xWest = lonToTileX(normalized.west, n)
            val xEast = lonToTileX(normalized.east, n)
            val yMin = min(latToTileY(normalized.north, n), latToTileY(normalized.south, n))
            val yMax = max(latToTileY(normalized.north, n), latToTileY(normalized.south, n))

            val xSequence: List<Int> = if (xEast >= xWest) {
                (xWest..xEast).toList()
            } else {
                (xWest until n).toList() + (0..xEast).toList()
            }

            for (x in xSequence) {
                for (y in yMin..yMax) {
                    result.add(TileCoordinate(zoom, x, y))
                    if (result.size >= maxCount) return result
                }
            }
        }
        return result
    }

    private fun lonToTileX(lon: Double, n: Int): Int {
        val x = floor((lon + 180.0) / 360.0 * n).toInt()
        return x.coerceIn(0, n - 1)
    }

    private fun latToTileY(lat: Double, n: Int): Int {
        val rad = lat * PI / 180.0
        val y = floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n).toInt()
        return y.coerceIn(0, n - 1)
    }

    fun formatBytesMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb < 0.1) {
            "< 0,1 MB"
        } else {
            val rounded = (mb * 10.0).roundToInt() / 10.0
            String.format(Locale.forLanguageTag("pt-BR"), "%.1f MB", rounded)
        }
    }

    fun formatFreeSpace(bytes: Long): String {
        if (bytes <= 0L) return "Indisponível"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.forLanguageTag("pt-BR"), "%.1f GB livres", gb)
        } else {
            val mb = (bytes / (1024.0 * 1024.0)).roundToInt()
            "$mb MB livres"
        }
    }
}
