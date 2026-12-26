package com.example.models

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

enum class EqPreset(val label: String) {
    FLAT("Flat"),
    BASS("Grave"),
    ROCK("Rock"),
    POP("Pop"),
    ELECTRONIC("Eletrônico"),
    JAZZ("Jazz"),
    CLASSICAL("Clássico"),
    VOCAL("Vocal"),
    CUSTOM("Personalizado")
}

data class AudioEqSettings(
    val enabled: Boolean = true,
    val preset: EqPreset = EqPreset.FLAT,
    val bandLevelsMb: List<Int> = emptyList(),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val loudnessGainMb: Int = 0,
    val audioBalance: Float = 0f
) {
    fun normalized(): AudioEqSettings = copy(
        bassBoostStrength = bassBoostStrength.coerceIn(0, MAX_EFFECT_STRENGTH),
        virtualizerStrength = virtualizerStrength.coerceIn(0, MAX_EFFECT_STRENGTH),
        loudnessGainMb = loudnessGainMb.coerceIn(0, MAX_LOUDNESS_GAIN_MB),
        audioBalance = audioBalance.coerceIn(-1f, 1f)
    )

    companion object {
        const val MAX_EFFECT_STRENGTH = 1000
        const val MAX_LOUDNESS_GAIN_MB = 1000

        fun flat(bandCount: Int = 0): AudioEqSettings = AudioEqSettings(
            enabled = true,
            preset = EqPreset.FLAT,
            bandLevelsMb = List(bandCount.coerceAtLeast(0)) { 0 },
            bassBoostStrength = 0,
            virtualizerStrength = 0,
            loudnessGainMb = 0,
            audioBalance = 0f
        )

        fun encodeBandLevels(levels: List<Int>): String =
            levels.joinToString(",")

        fun decodeBandLevels(raw: String?): List<Int> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
        }
    }
}

data class EqualizerBandInfo(
    val index: Short,
    val centerFreqHz: Int,
    val minLevelMb: Int,
    val maxLevelMb: Int,
    val currentLevelMb: Int
)

data class EqualizerUiState(
    val settings: AudioEqSettings = AudioEqSettings(),
    val bands: List<EqualizerBandInfo> = emptyList(),
    val equalizerSupported: Boolean = true,
    val bassBoostSupported: Boolean = true,
    val virtualizerSupported: Boolean = true,
    val loudnessSupported: Boolean = true,
    val isAttachedToSession: Boolean = false
)

/**
 * Curvas de referência em fração da faixa máxima (-1.0..+1.0) mapeadas por frequência (Hz),
 * permitindo adaptação fiel a qualquer quantidade de bandas reais reportada pelo hardware Android.
 */
object AudioEqMath {
    private val presetAnchors: Map<EqPreset, List<Pair<Double, Double>>> = mapOf(
        EqPreset.FLAT to listOf(60.0 to 0.0, 230.0 to 0.0, 910.0 to 0.0, 3600.0 to 0.0, 14000.0 to 0.0),
        EqPreset.BASS to listOf(60.0 to 0.72, 230.0 to 0.48, 910.0 to 0.0, 3600.0 to -0.08, 14000.0 to 0.12),
        EqPreset.ROCK to listOf(60.0 to 0.48, 230.0 to 0.20, 910.0 to -0.18, 3600.0 to 0.30, 14000.0 to 0.52),
        EqPreset.POP to listOf(60.0 to 0.20, 230.0 to 0.38, 910.0 to 0.22, 3600.0 to -0.06, 14000.0 to 0.28),
        EqPreset.ELECTRONIC to listOf(60.0 to 0.58, 230.0 to 0.32, 910.0 to -0.12, 3600.0 to 0.28, 14000.0 to 0.56),
        EqPreset.JAZZ to listOf(60.0 to 0.26, 230.0 to 0.14, 910.0 to -0.14, 3600.0 to 0.20, 14000.0 to 0.34),
        EqPreset.CLASSICAL to listOf(60.0 to 0.32, 230.0 to 0.18, 910.0 to -0.10, 3600.0 to 0.24, 14000.0 to 0.36),
        EqPreset.VOCAL to listOf(60.0 to -0.22, 230.0 to 0.08, 910.0 to 0.44, 3600.0 to 0.34, 14000.0 to -0.08)
    )

    fun presetBandLevelsMb(preset: EqPreset, bands: List<EqualizerBandInfo>): List<Int> {
        if (bands.isEmpty()) return emptyList()
        if (preset == EqPreset.CUSTOM) return bands.map { it.currentLevelMb }
        val anchors = presetAnchors[preset] ?: presetAnchors.getValue(EqPreset.FLAT)
        return bands.map { band ->
            val ratio = interpolateLogFreq(band.centerFreqHz.coerceAtLeast(20).toDouble(), anchors)
            val targetMb = if (ratio >= 0.0) {
                (ratio * band.maxLevelMb.coerceAtLeast(0)).roundToInt()
            } else {
                (-ratio * band.minLevelMb.coerceAtMost(0)).roundToInt()
            }
            targetMb.coerceIn(band.minLevelMb, band.maxLevelMb)
        }
    }

    private fun interpolateLogFreq(freqHz: Double, anchors: List<Pair<Double, Double>>): Double {
        if (freqHz <= anchors.first().first) return anchors.first().second
        if (freqHz >= anchors.last().first) return anchors.last().second
        val targetLog = ln(freqHz)
        for (i in 0 until anchors.lastIndex) {
            val (f0, v0) = anchors[i]
            val (f1, v1) = anchors[i + 1]
            if (freqHz in f0..f1) {
                val l0 = ln(f0)
                val l1 = ln(f1)
                val t = if (l1 - l0 > 0.0) (targetLog - l0) / (l1 - l0) else 0.0
                return v0 + (v1 - v0) * t
            }
        }
        return 0.0
    }

    fun computeStereoVolumes(baseVolume: Float, balance: Float): Pair<Float, Float> {
        val vol = baseVolume.coerceIn(0f, 1f)
        val bal = balance.coerceIn(-1f, 1f)
        val left = if (bal > 0f) vol * (1f - bal) else vol
        val right = if (bal < 0f) vol * (1f + bal) else vol
        return left.coerceIn(0f, 1f) to right.coerceIn(0f, 1f)
    }

    fun formatFrequencyHz(freqHz: Int): String {
        return when {
            freqHz >= 1000 -> {
                val khz = freqHz / 1000.0
                if (khz % 1.0 == 0.0 || khz >= 10.0) {
                    "${khz.roundToInt()}kHz"
                } else {
                    String.format("%.1fkHz", khz)
                }
            }
            else -> "${freqHz}Hz"
        }
    }

    fun formatDecibelsFromMb(millibels: Int): String {
        val db = millibels / 100f
        return when {
            millibels > 0 -> String.format("+%.1f dB", db)
            millibels < 0 -> String.format("%.1f dB", db)
            else -> "0.0 dB"
        }
    }

    fun formatBalanceLabel(balance: Float): String {
        val pct = (abs(balance) * 100f).roundToInt()
        return when {
            pct < 2 -> "Centro"
            balance < 0f -> "${pct}% E"
            else -> "${pct}% D"
        }
    }

    fun presetDefaultBassBoost(preset: EqPreset): Int = when (preset) {
        EqPreset.BASS -> 650
        EqPreset.ELECTRONIC -> 500
        EqPreset.ROCK -> 320
        EqPreset.POP -> 200
        else -> 0
    }
}
