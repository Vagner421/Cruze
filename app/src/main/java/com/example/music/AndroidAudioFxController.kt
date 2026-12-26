package com.example.music

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import com.example.diagnostics.DiagnosticLogger
import com.example.models.AudioEqMath
import com.example.models.AudioEqSettings
import com.example.models.EqualizerBandInfo
import com.example.models.EqualizerUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Gerencia efeitos reais do Android AudioFX (Equalizer, BassBoost, Virtualizer e LoudnessEnhancer)
 * por `audioSessionId`, mantendo bandas em cache e evitando chamadas Binder IPC repetidas durante ajustes.
 */
class AndroidAudioFxController(
    private val logger: DiagnosticLogger
) {
    private class SessionEffects(
        val sessionId: Int,
        var equalizer: Equalizer? = null,
        var cachedBands: List<EqualizerBandInfo> = emptyList(),
        var bassBoost: BassBoost? = null,
        var virtualizer: Virtualizer? = null,
        var loudness: LoudnessEnhancer? = null,
        var lastAppliedEnabled: Boolean? = null,
        var lastAppliedLevels: List<Int>? = null,
        var lastAppliedBass: Int? = null,
        var lastAppliedVirt: Int? = null,
        var lastAppliedLoudness: Int? = null
    ) {
        fun release() {
            runCatching { equalizer?.release() }
            runCatching { bassBoost?.release() }
            runCatching { virtualizer?.release() }
            runCatching { loudness?.release() }
            equalizer = null
            cachedBands = emptyList()
            bassBoost = null
            virtualizer = null
            loudness = null
        }
    }

    private val activeSessions = LinkedHashMap<Int, SessionEffects>()
    private var primarySessionId: Int? = null
    private var currentSettings: AudioEqSettings = AudioEqSettings()

    private val _uiState = MutableStateFlow(
        EqualizerUiState(
            settings = currentSettings,
            bands = defaultPreviewBands(currentSettings.bandLevelsMb),
            equalizerSupported = true,
            bassBoostSupported = true,
            virtualizerSupported = true,
            loudnessSupported = true,
            isAttachedToSession = false
        )
    )
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()

    fun attachSession(sessionId: Int, isPrimary: Boolean) {
        if (sessionId <= 0) return
        val existing = activeSessions[sessionId]
        val holder = existing ?: createEffectsForSession(sessionId).also {
            activeSessions[sessionId] = it
        }
        if (isPrimary) {
            primarySessionId = sessionId
        }
        applySettingsToHolder(holder, currentSettings, force = existing == null)
        publishUiState()
    }

    fun promoteToPrimary(sessionId: Int) {
        if (sessionId <= 0) return
        if (activeSessions.containsKey(sessionId)) {
            primarySessionId = sessionId
            publishUiState()
        } else {
            attachSession(sessionId, isPrimary = true)
        }
    }

    fun detachSession(sessionId: Int) {
        activeSessions.remove(sessionId)?.release()
        if (primarySessionId == sessionId) {
            primarySessionId = activeSessions.keys.lastOrNull()
        }
        publishUiState()
    }

    fun updateSettings(settings: AudioEqSettings) {
        val normalized = settings.normalized()
        currentSettings = normalized
        activeSessions.values.forEach { holder ->
            applySettingsToHolder(holder, normalized, force = false)
        }
        publishUiState()
    }

    fun getCurrentBands(): List<EqualizerBandInfo> = _uiState.value.bands

    fun getCurrentSettings(): AudioEqSettings = currentSettings

    fun releaseAll() {
        activeSessions.values.forEach { it.release() }
        activeSessions.clear()
        primarySessionId = null
        publishUiState()
    }

    private fun createEffectsForSession(sessionId: Int): SessionEffects {
        val holder = SessionEffects(sessionId)

        holder.equalizer = runCatching {
            Equalizer(0, sessionId)
        }.onFailure { err ->
            logger.warn("AudioFX", "Equalizer indisponível na sessão $sessionId: ${err.message}")
        }.getOrNull()

        holder.cachedBands = holder.equalizer?.let { eq ->
            runCatching { readBands(eq) }.getOrDefault(emptyList())
        }.orEmpty()

        holder.bassBoost = runCatching {
            BassBoost(0, sessionId).takeIf { it.strengthSupported }
        }.onFailure { err ->
            logger.warn("AudioFX", "BassBoost indisponível na sessão $sessionId: ${err.message}")
        }.getOrNull()

        holder.virtualizer = runCatching {
            Virtualizer(0, sessionId).takeIf { it.strengthSupported }
        }.onFailure { err ->
            logger.warn("AudioFX", "Virtualizer indisponível na sessão $sessionId: ${err.message}")
        }.getOrNull()

        holder.loudness = runCatching {
            LoudnessEnhancer(sessionId)
        }.onFailure { err ->
            logger.warn("AudioFX", "LoudnessEnhancer indisponível na sessão $sessionId: ${err.message}")
        }.getOrNull()

        return holder
    }

    private fun applySettingsToHolder(
        holder: SessionEffects,
        settings: AudioEqSettings,
        force: Boolean
    ) {
        val enabled = settings.enabled

        holder.equalizer?.let { eq ->
            val bandInfos = holder.cachedBands
            val targetLevels = resolveTargetLevels(settings, bandInfos)
            val eqChanged = force || holder.lastAppliedEnabled != enabled || holder.lastAppliedLevels != targetLevels
            if (eqChanged) {
                runCatching {
                    if (force || holder.lastAppliedEnabled != enabled) {
                        eq.enabled = enabled
                    }
                    bandInfos.forEachIndexed { idx, band ->
                        val target = targetLevels.getOrElse(idx) { 0 }
                            .coerceIn(band.minLevelMb, band.maxLevelMb)
                        if (force || holder.lastAppliedLevels?.getOrNull(idx) != target) {
                            eq.setBandLevel(band.index, target.toShort())
                        }
                    }
                    holder.lastAppliedLevels = targetLevels
                }.onFailure { err ->
                    logger.warn("AudioFX", "Falha ao aplicar Equalizer: ${err.message}")
                }
            }
        }

        holder.bassBoost?.let { bb ->
            val targetStrength = if (enabled) {
                settings.bassBoostStrength.coerceIn(0, AudioEqSettings.MAX_EFFECT_STRENGTH)
            } else {
                0
            }
            if (force || holder.lastAppliedEnabled != enabled || holder.lastAppliedBass != targetStrength) {
                runCatching {
                    bb.enabled = enabled && targetStrength > 0
                    bb.setStrength(targetStrength.toShort())
                    holder.lastAppliedBass = targetStrength
                }.onFailure { err ->
                    logger.warn("AudioFX", "Falha ao aplicar BassBoost: ${err.message}")
                }
            }
        }

        holder.virtualizer?.let { virt ->
            val targetStrength = if (enabled) {
                settings.virtualizerStrength.coerceIn(0, AudioEqSettings.MAX_EFFECT_STRENGTH)
            } else {
                0
            }
            if (force || holder.lastAppliedEnabled != enabled || holder.lastAppliedVirt != targetStrength) {
                runCatching {
                    virt.enabled = enabled && targetStrength > 0
                    virt.setStrength(targetStrength.toShort())
                    holder.lastAppliedVirt = targetStrength
                }.onFailure { err ->
                    logger.warn("AudioFX", "Falha ao aplicar Virtualizer: ${err.message}")
                }
            }
        }

        holder.loudness?.let { le ->
            val targetGain = if (enabled) {
                settings.loudnessGainMb.coerceIn(0, AudioEqSettings.MAX_LOUDNESS_GAIN_MB)
            } else {
                0
            }
            if (force || holder.lastAppliedEnabled != enabled || holder.lastAppliedLoudness != targetGain) {
                runCatching {
                    le.setTargetGain(targetGain)
                    le.enabled = enabled && targetGain > 0
                    holder.lastAppliedLoudness = targetGain
                }.onFailure { err ->
                    logger.warn("AudioFX", "Falha ao aplicar LoudnessEnhancer: ${err.message}")
                }
            }
        }

        holder.lastAppliedEnabled = enabled
    }

    private fun readBands(eq: Equalizer): List<EqualizerBandInfo> {
        val count = eq.numberOfBands.toInt().coerceAtLeast(0)
        val range = eq.bandLevelRange
        val minMb = range.getOrNull(0)?.toInt() ?: -1500
        val maxMb = range.getOrNull(1)?.toInt() ?: 1500
        return (0 until count).map { i ->
            val index = i.toShort()
            val freqHz = (eq.getCenterFreq(index) / 1000).coerceAtLeast(20)
            val currentMb = runCatching { eq.getBandLevel(index).toInt() }.getOrDefault(0)
            EqualizerBandInfo(
                index = index,
                centerFreqHz = freqHz,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                currentLevelMb = currentMb
            )
        }
    }

    private fun resolveTargetLevels(
        settings: AudioEqSettings,
        bands: List<EqualizerBandInfo>
    ): List<Int> {
        if (bands.isEmpty()) return emptyList()
        return if (settings.bandLevelsMb.size == bands.size) {
            settings.bandLevelsMb.mapIndexed { idx, mb ->
                mb.coerceIn(bands[idx].minLevelMb, bands[idx].maxLevelMb)
            }
        } else {
            AudioEqMath.presetBandLevelsMb(settings.preset, bands)
        }
    }

    private fun publishUiState() {
        val primary = primarySessionId?.let { activeSessions[it] }
        if (primary == null) {
            val previewBands = defaultPreviewBands(currentSettings.bandLevelsMb)
            val resolvedLevels = resolveTargetLevels(currentSettings, previewBands)
            _uiState.update {
                it.copy(
                    settings = currentSettings,
                    bands = previewBands.mapIndexed { idx, band ->
                        band.copy(currentLevelMb = resolvedLevels.getOrElse(idx) { 0 })
                    },
                    equalizerSupported = true,
                    bassBoostSupported = true,
                    virtualizerSupported = true,
                    loudnessSupported = true,
                    isAttachedToSession = false
                )
            }
            return
        }

        val realBands = primary.cachedBands
        val bandsToShow = if (realBands.isNotEmpty()) {
            val resolved = resolveTargetLevels(currentSettings, realBands)
            realBands.mapIndexed { idx, band ->
                band.copy(currentLevelMb = resolved.getOrElse(idx) { band.currentLevelMb })
            }
        } else {
            emptyList()
        }

        _uiState.update {
            it.copy(
                settings = currentSettings,
                bands = bandsToShow,
                equalizerSupported = primary.equalizer != null && realBands.isNotEmpty(),
                bassBoostSupported = primary.bassBoost != null,
                virtualizerSupported = primary.virtualizer != null,
                loudnessSupported = primary.loudness != null,
                isAttachedToSession = true
            )
        }
    }

    private fun defaultPreviewBands(savedLevels: List<Int>): List<EqualizerBandInfo> {
        val freqs = listOf(60, 230, 910, 3600, 14000)
        return freqs.mapIndexed { idx, freqHz ->
            EqualizerBandInfo(
                index = idx.toShort(),
                centerFreqHz = freqHz,
                minLevelMb = -1500,
                maxLevelMb = 1500,
                currentLevelMb = savedLevels.getOrElse(idx) { 0 }.coerceIn(-1500, 1500)
            )
        }
    }
}
