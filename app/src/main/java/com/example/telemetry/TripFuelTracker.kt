package com.example.telemetry

import com.example.diagnostics.DiagnosticLogger
import com.example.models.FuelEconomySummary
import com.example.models.SensorHealthState
import com.example.models.TelemetrySnapshot
import com.example.models.TripHistoryRecord
import com.example.storage.FuelAccumulatorEntity
import com.example.storage.FuelTripDao
import com.example.storage.TripEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TripFuelTracker(
    private val fuelTripDao: FuelTripDao,
    private val logger: DiagnosticLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private var state = FuelAccumulatorEntity()
    private var stationarySinceMs: Long = 0L
    private var lastPersistedAtMs: Long = 0L
    private var initialized = false

    private val _summary = MutableStateFlow(FuelEconomySummary())
    val summary: StateFlow<FuelEconomySummary> = _summary.asStateFlow()

    val trips: StateFlow<List<TripHistoryRecord>> = fuelTripDao.observeTrips()
        .map { entities -> entities.map { it.toDomain() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val sampleChannel = Channel<TelemetrySnapshot>(capacity = Channel.CONFLATED)

    init {
        scope.launch {
            mutex.withLock {
                if (!initialized) {
                    val saved = fuelTripDao.getAccumulatorOnce()
                    if (saved != null) {
                        // Limpa timestamp antigo para não calcular delta gigante após reinicialização
                        state = saved.copy(lastSampleAtMs = 0L)
                        _summary.value = state.toSummary()
                    }
                    initialized = true
                }
            }
            for (snapshot in sampleChannel) {
                processTelemetrySample(snapshot)
            }
        }
    }

    fun onTelemetrySample(snapshot: TelemetrySnapshot) {
        sampleChannel.trySend(snapshot)
    }

    suspend fun processTelemetrySample(snapshot: TelemetrySnapshot) {
        val nowMs = snapshot.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        mutex.withLock {
            if (!initialized) {
                val saved = fuelTripDao.getAccumulatorOnce()
                if (saved != null) {
                    state = saved.copy(lastSampleAtMs = 0L)
                }
                initialized = true
            }

            val isSensorConnected = snapshot.healthState == SensorHealthState.CONNECTED
            val speed = snapshot.speedKmh
            val fuelRate = if (isSensorConnected) snapshot.fuelRateLitersPerHour else null

            val updated = accumulateSample(
                current = state,
                speedKmh = speed,
                fuelRateLph = fuelRate,
                nowMs = nowMs
            )
            val wasActive = state.isTripActive
            state = updated

            // Detecta parada prolongada (>= 3 min sem movimento) para salvar viagem automaticamente
            if (state.isTripActive) {
                val moving = speed != null && speed >= AUTO_START_SPEED_KMH
                if (moving) {
                    stationarySinceMs = 0L
                } else {
                    if (stationarySinceMs == 0L) {
                        stationarySinceMs = nowMs
                    } else if (
                        nowMs - stationarySinceMs >= AUTO_SAVE_IDLE_MS &&
                        state.currentTripDistanceKm >= MIN_AUTOSAVE_DISTANCE_KM
                    ) {
                        finalizeAndSaveTripLocked(nowMs = nowMs, wasAutoSaved = true)
                        stationarySinceMs = 0L
                    }
                }
            } else {
                stationarySinceMs = 0L
            }

            _summary.value = state.toSummary()

            val startedNow = !wasActive && state.isTripActive
            if (startedNow || nowMs - lastPersistedAtMs >= PERSIST_INTERVAL_MS) {
                lastPersistedAtMs = nowMs
                fuelTripDao.upsertAccumulator(state)
            }
        }
    }

    suspend fun saveCurrentTrip(wasAutoSaved: Boolean = false): Boolean = mutex.withLock {
        val nowMs = System.currentTimeMillis()
        if (!canSaveTrip(state)) {
            return@withLock false
        }
        finalizeAndSaveTripLocked(nowMs = nowMs, wasAutoSaved = wasAutoSaved)
        stationarySinceMs = 0L
        _summary.value = state.toSummary()
        true
    }

    suspend fun resetCurrentTrip() = mutex.withLock {
        state = state.copy(
            currentTripStartedAtMs = 0L,
            currentTripActiveMs = 0L,
            currentTripDistanceKm = 0f,
            currentTripFuelLiters = 0f,
            currentTripMaxSpeedKmh = 0f,
            isTripActive = false,
            lastSampleAtMs = 0L
        )
        stationarySinceMs = 0L
        lastPersistedAtMs = System.currentTimeMillis()
        fuelTripDao.upsertAccumulator(state)
        _summary.value = state.toSummary()
    }

    suspend fun resetOverallConsumption(alsoClearHistory: Boolean = false) = mutex.withLock {
        state = state.copy(
            overallDistanceKm = 0f,
            overallFuelLiters = 0f
        )
        lastPersistedAtMs = System.currentTimeMillis()
        fuelTripDao.upsertAccumulator(state)
        if (alsoClearHistory) {
            fuelTripDao.deleteAllTrips()
        }
        _summary.value = state.toSummary()
    }

    suspend fun deleteTrip(id: Long) {
        fuelTripDao.deleteTripById(id)
    }

    private suspend fun finalizeAndSaveTripLocked(nowMs: Long, wasAutoSaved: Boolean) {
        val durationMs = state.currentTripActiveMs.coerceAtLeast(
            if (state.currentTripStartedAtMs > 0L) (nowMs - state.currentTripStartedAtMs).coerceAtLeast(1000L) else 0L
        )
        val avgConsumption = computeConsumptionKmPerL(
            distanceKm = state.currentTripDistanceKm,
            fuelLiters = state.currentTripFuelLiters
        )
        val avgSpeed = computeAverageSpeedKmh(
            distanceKm = state.currentTripDistanceKm,
            durationMs = durationMs
        )
        val tripEntity = TripEntity(
            startedAtMs = if (state.currentTripStartedAtMs > 0L) state.currentTripStartedAtMs else nowMs,
            endedAtMs = nowMs,
            durationMs = durationMs,
            distanceKm = state.currentTripDistanceKm,
            fuelLiters = state.currentTripFuelLiters,
            avgConsumptionKmPerL = avgConsumption,
            avgSpeedKmh = avgSpeed,
            maxSpeedKmh = state.currentTripMaxSpeedKmh,
            wasAutoSaved = wasAutoSaved
        )
        fuelTripDao.insertTrip(tripEntity)
        logger.info(
            "TripFuel",
            "Viagem salva (${String.format(java.util.Locale.US, "%.2f", state.currentTripDistanceKm)} km, " +
                "${String.format(java.util.Locale.US, "%.2f", state.currentTripFuelLiters)} L, auto=$wasAutoSaved)"
        )

        state = state.copy(
            currentTripStartedAtMs = 0L,
            currentTripActiveMs = 0L,
            currentTripDistanceKm = 0f,
            currentTripFuelLiters = 0f,
            currentTripMaxSpeedKmh = 0f,
            isTripActive = false,
            lastSampleAtMs = nowMs
        )
        lastPersistedAtMs = nowMs
        fuelTripDao.upsertAccumulator(state)
    }

    companion object {
        const val AUTO_START_SPEED_KMH = 3.0f
        const val MIN_AUTOSAVE_DISTANCE_KM = 0.2f
        const val AUTO_SAVE_IDLE_MS = 180_000L
        const val PERSIST_INTERVAL_MS = 5_000L
        private const val MAX_SAMPLE_GAP_SEC = 10.0f

        fun canSaveTrip(state: FuelAccumulatorEntity): Boolean {
            return state.currentTripDistanceKm >= 0.05f || state.currentTripFuelLiters >= 0.01f
        }

        fun computeConsumptionKmPerL(distanceKm: Float, fuelLiters: Float): Float? {
            if (distanceKm < 0.05f || fuelLiters < 0.005f) return null
            return (distanceKm / fuelLiters).coerceIn(0.5f, 99.9f)
        }

        fun computeAverageSpeedKmh(distanceKm: Float, durationMs: Long): Float? {
            if (distanceKm < 0.05f || durationMs < 5_000L) return null
            val hours = durationMs / 3_600_000f
            if (hours <= 0f) return null
            return (distanceKm / hours).coerceIn(0f, 300f)
        }

        fun accumulateSample(
            current: FuelAccumulatorEntity,
            speedKmh: Float?,
            fuelRateLph: Float?,
            nowMs: Long
        ): FuelAccumulatorEntity {
            val prevTs = current.lastSampleAtMs
            val dtSec = if (prevTs > 0L && nowMs > prevTs) {
                ((nowMs - prevTs) / 1000f)
            } else {
                0f
            }

            var isTripActive = current.isTripActive
            var startedAt = current.currentTripStartedAtMs
            if (!isTripActive && speedKmh != null && speedKmh >= AUTO_START_SPEED_KMH) {
                isTripActive = true
                startedAt = nowMs
            }

            if (dtSec <= 0f || dtSec > MAX_SAMPLE_GAP_SEC) {
                return current.copy(
                    isTripActive = isTripActive,
                    currentTripStartedAtMs = startedAt,
                    currentTripMaxSpeedKmh = if (isTripActive && speedKmh != null) {
                        maxOf(current.currentTripMaxSpeedKmh, speedKmh)
                    } else {
                        current.currentTripMaxSpeedKmh
                    },
                    lastSampleAtMs = nowMs
                )
            }

            val validFuelRate = fuelRateLph?.takeIf { it > 0.01f }
            val hasValidFuel = validFuelRate != null
            val deltaLiters = if (validFuelRate != null) (validFuelRate * dtSec) / 3600f else 0f
            val deltaKm = if (speedKmh != null && speedKmh >= 1.0f && hasValidFuel) {
                (speedKmh * dtSec) / 3600f
            } else {
                0f
            }

            val hasEnergyOrMotion = deltaKm > 0f || deltaLiters > 0f
            val nextOverallKm = current.overallDistanceKm + deltaKm
            val nextOverallLiters = current.overallFuelLiters + deltaLiters

            val nextTripActiveMs = if (isTripActive && (hasEnergyOrMotion || (speedKmh != null && speedKmh >= 1.0f))) {
                current.currentTripActiveMs + (dtSec * 1000f).toLong()
            } else {
                current.currentTripActiveMs
            }
            val nextTripKm = if (isTripActive) current.currentTripDistanceKm + deltaKm else current.currentTripDistanceKm
            val nextTripLiters = if (isTripActive) current.currentTripFuelLiters + deltaLiters else current.currentTripFuelLiters
            val nextTripMaxSpeed = if (isTripActive && speedKmh != null) {
                maxOf(current.currentTripMaxSpeedKmh, speedKmh)
            } else {
                current.currentTripMaxSpeedKmh
            }

            return current.copy(
                overallDistanceKm = nextOverallKm,
                overallFuelLiters = nextOverallLiters,
                currentTripStartedAtMs = startedAt,
                currentTripActiveMs = nextTripActiveMs,
                currentTripDistanceKm = nextTripKm,
                currentTripFuelLiters = nextTripLiters,
                currentTripMaxSpeedKmh = nextTripMaxSpeed,
                isTripActive = isTripActive,
                lastSampleAtMs = nowMs
            )
        }

        fun FuelAccumulatorEntity.toSummary(): FuelEconomySummary {
            return FuelEconomySummary(
                overallDistanceKm = overallDistanceKm,
                overallFuelLiters = overallFuelLiters,
                overallConsumptionKmPerL = computeConsumptionKmPerL(overallDistanceKm, overallFuelLiters),
                currentTripStartedAtMs = currentTripStartedAtMs,
                currentTripDurationMs = currentTripActiveMs,
                currentTripDistanceKm = currentTripDistanceKm,
                currentTripFuelLiters = currentTripFuelLiters,
                currentTripConsumptionKmPerL = computeConsumptionKmPerL(currentTripDistanceKm, currentTripFuelLiters),
                currentTripAvgSpeedKmh = computeAverageSpeedKmh(currentTripDistanceKm, currentTripActiveMs),
                currentTripMaxSpeedKmh = currentTripMaxSpeedKmh,
                isTripActive = isTripActive
            )
        }

        fun TripEntity.toDomain(): TripHistoryRecord {
            return TripHistoryRecord(
                id = id,
                startedAtMs = startedAtMs,
                endedAtMs = endedAtMs,
                durationMs = durationMs,
                distanceKm = distanceKm,
                fuelLiters = fuelLiters,
                avgConsumptionKmPerL = avgConsumptionKmPerL,
                avgSpeedKmh = avgSpeedKmh,
                maxSpeedKmh = maxSpeedKmh,
                wasAutoSaved = wasAutoSaved
            )
        }
    }
}
