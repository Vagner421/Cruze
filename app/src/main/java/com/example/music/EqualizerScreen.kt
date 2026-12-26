package com.example.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.AudioEqMath
import com.example.models.AudioEqSettings
import com.example.models.EqPreset
import com.example.models.EqualizerBandInfo
import com.example.models.EqualizerUiState
import com.example.theme.LocalCruzeTokens
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    eqState: EqualizerUiState,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onBandLevelChanged: (Int, Int) -> Unit,
    onBassBoostChanged: (Int) -> Unit,
    onVirtualizerChanged: (Int) -> Unit,
    onLoudnessChanged: (Int) -> Unit,
    onBalanceChanged: (Float) -> Unit,
    onResetFlat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val settings = eqState.settings
    val isEnabled = settings.enabled

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 6.dp)
            .testTag("equalizer_screen")
    ) {
        val compactHeight = maxHeight < 380.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(if (compactHeight) 6.dp else 8.dp)
        ) {
            EqualizerHeader(
                enabled = isEnabled,
                onBack = onBack,
                onResetFlat = onResetFlat,
                onToggleEnabled = onToggleEnabled
            )

            PresetChipsRow(
                selectedPreset = settings.preset,
                enabled = isEnabled,
                onSelectPreset = onSelectPreset
            )

            if (!eqState.isAttachedToSession) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.accentGlow.copy(alpha = 0.16f))
                        .border(1.dp, tokens.accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = tokens.accentBright,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.eq_waiting_session_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // COLUNA ESQUERDA: Bandas reais do hardware em faders verticais
                BandsFaderPanel(
                    bands = eqState.bands,
                    enabled = isEnabled,
                    supported = !eqState.isAttachedToSession || eqState.equalizerSupported,
                    compactHeight = compactHeight,
                    onBandLevelChanged = onBandLevelChanged,
                    modifier = Modifier
                        .weight(0.57f)
                        .fillMaxHeight()
                )

                // COLUNA DIREITA: Bass Boost, Virtualizer 3D, Loudness, Balanço E/D
                Column(
                    modifier = Modifier
                        .weight(0.43f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(if (compactHeight) 6.dp else 8.dp)
                ) {
                    val bassSupported = !eqState.isAttachedToSession || eqState.bassBoostSupported
                    val virtSupported = !eqState.isAttachedToSession || eqState.virtualizerSupported
                    val loudnessSupported = !eqState.isAttachedToSession || eqState.loudnessSupported

                    EffectSliderCard(
                        title = stringResource(R.string.eq_bass_boost),
                        valueLabel = "${((settings.bassBoostStrength / AudioEqSettings.MAX_EFFECT_STRENGTH.toFloat()) * 100f).roundToInt()}%",
                        icon = Icons.Rounded.GraphicEq,
                        value = settings.bassBoostStrength.toFloat(),
                        valueRange = 0f..AudioEqSettings.MAX_EFFECT_STRENGTH.toFloat(),
                        enabled = isEnabled && bassSupported,
                        supported = bassSupported,
                        compactHeight = compactHeight,
                        testTag = "eq_bass_boost_slider",
                        onValueChange = { onBassBoostChanged(it.roundToInt()) },
                        modifier = Modifier.weight(1f)
                    )

                    EffectSliderCard(
                        title = stringResource(R.string.eq_virtualizer),
                        valueLabel = "${((settings.virtualizerStrength / AudioEqSettings.MAX_EFFECT_STRENGTH.toFloat()) * 100f).roundToInt()}%",
                        icon = Icons.Rounded.SurroundSound,
                        value = settings.virtualizerStrength.toFloat(),
                        valueRange = 0f..AudioEqSettings.MAX_EFFECT_STRENGTH.toFloat(),
                        enabled = isEnabled && virtSupported,
                        supported = virtSupported,
                        compactHeight = compactHeight,
                        testTag = "eq_virtualizer_slider",
                        onValueChange = { onVirtualizerChanged(it.roundToInt()) },
                        modifier = Modifier.weight(1f)
                    )

                    EffectSliderCard(
                        title = stringResource(R.string.eq_loudness),
                        valueLabel = "+${String.format("%.1f", settings.loudnessGainMb / 100f)} dB",
                        icon = Icons.Rounded.VolumeUp,
                        value = settings.loudnessGainMb.toFloat(),
                        valueRange = 0f..AudioEqSettings.MAX_LOUDNESS_GAIN_MB.toFloat(),
                        enabled = isEnabled && loudnessSupported,
                        supported = loudnessSupported,
                        compactHeight = compactHeight,
                        testTag = "eq_loudness_slider",
                        onValueChange = { onLoudnessChanged(it.roundToInt()) },
                        modifier = Modifier.weight(1f)
                    )

                    BalanceSliderCard(
                        balance = settings.audioBalance,
                        enabled = true,
                        compactHeight = compactHeight,
                        onBalanceChanged = onBalanceChanged,
                        onCenter = { onBalanceChanged(0f) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EqualizerHeader(
    enabled: Boolean,
    onBack: () -> Unit,
    onResetFlat: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val tokens = LocalCruzeTokens.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("eq_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = tokens.textPrimary
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.eq_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (enabled) tokens.accentBright else tokens.border)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tokens.surface.copy(alpha = 0.65f))
                        .border(1.dp, tokens.border.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onResetFlat)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("eq_reset_flat_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.eq_reset_flat),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.textPrimary,
                        maxLines = 1
                    )
                }

                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = tokens.playDiscContent,
                        checkedTrackColor = tokens.accentBright,
                        uncheckedThumbColor = tokens.textSecondary,
                        uncheckedTrackColor = tokens.surfaceElevated
                    ),
                    modifier = Modifier
                        .semantics { contentDescription = "Ativar ou desativar equalizador" }
                        .testTag("eq_master_switch")
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = tokens.divider.copy(alpha = 0.75f))
    }
}

@Composable
private fun PresetChipsRow(
    selectedPreset: EqPreset,
    enabled: Boolean,
    onSelectPreset: (EqPreset) -> Unit
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EqPreset.entries.forEach { preset ->
            val selected = preset == selectedPreset
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        when {
                            selected && enabled -> tokens.accentGlow.copy(alpha = 0.42f)
                            selected -> tokens.surfaceElevated
                            else -> tokens.surface.copy(alpha = 0.55f)
                        }
                    )
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = when {
                            selected && enabled -> tokens.accentBright
                            selected -> tokens.border
                            else -> tokens.border.copy(alpha = 0.6f)
                        },
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable(enabled = enabled || preset == EqPreset.CUSTOM) {
                        if (preset != EqPreset.CUSTOM) {
                            onSelectPreset(preset)
                        }
                    }
                    .padding(horizontal = 14.dp)
                    .testTag("eq_preset_${preset.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = when {
                        selected && enabled -> tokens.accentBright
                        enabled -> tokens.textPrimary
                        else -> tokens.textMuted
                    },
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun BandsFaderPanel(
    bands: List<EqualizerBandInfo>,
    enabled: Boolean,
    supported: Boolean,
    compactHeight: Boolean,
    onBandLevelChanged: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.surface.copy(alpha = 0.60f))
            .border(1.dp, tokens.border.copy(alpha = 0.75f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = if (compactHeight) 8.dp else 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = if (enabled && supported) tokens.accentBright else tokens.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.eq_bands_title),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.8.sp),
                    color = tokens.textPrimary
                )
            }
            if (!supported) {
                Text(
                    text = stringResource(R.string.eq_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.warning
                )
            } else if (bands.isNotEmpty()) {
                val minDb = bands.first().minLevelMb / 100
                val maxDb = bands.first().maxLevelMb / 100
                Text(
                    text = "${minDb} dB  •  0 dB  •  +${maxDb} dB",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = tokens.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(if (compactHeight) 6.dp else 10.dp))

        if (!supported || bands.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.eq_bands_unavailable_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textMuted,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                bands.forEachIndexed { idx, band ->
                    VerticalBandFader(
                        band = band,
                        enabled = enabled,
                        onLevelChanged = { newMb -> onBandLevelChanged(idx, newMb) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("eq_band_slider_$idx")
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalBandFader(
    band: EqualizerBandInfo,
    enabled: Boolean,
    onLevelChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val minMb = band.minLevelMb.toFloat()
    val maxMb = band.maxLevelMb.toFloat().coerceAtLeast(minMb + 1f)
    val latestOnChange by rememberUpdatedState(onLevelChanged)
    var trackHeightPx by remember { mutableFloatStateOf(1f) }

    val normalized = ((band.currentLevelMb - minMb) / (maxMb - minMb)).coerceIn(0f, 1f)
    val zeroNorm = ((0f - minMb) / (maxMb - minMb)).coerceIn(0f, 1f)

    fun emitFromY(y: Float) {
        val frac = (1f - (y / trackHeightPx.coerceAtLeast(1f))).coerceIn(0f, 1f)
        val rawMb = minMb + frac * (maxMb - minMb)
        // Arredonda para passos de 50 mB (0.5 dB) para ajuste fino e limpo
        val snapped = ((rawMb / 50f).roundToInt() * 50).coerceIn(band.minLevelMb, band.maxLevelMb)
        latestOnChange(snapped)
    }

    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = AudioEqMath.formatDecibelsFromMb(band.currentLevelMb),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = if (band.currentLevelMb != 0 && enabled) tokens.accentBright else tokens.textSecondary,
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .widthIn(min = 48.dp)
                .fillMaxWidth()
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .semantics {
                    contentDescription = "Banda ${AudioEqMath.formatFrequencyHz(band.centerFreqHz)} em ${AudioEqMath.formatDecibelsFromMb(band.currentLevelMb)}"
                }
                .then(
                    if (enabled) {
                        Modifier
                            .pointerInput(band.index, minMb, maxMb) {
                                detectTapGestures { offset -> emitFromY(offset.y) }
                            }
                            .pointerInput(band.index, minMb, maxMb) {
                                detectVerticalDragGestures { change, _ ->
                                    change.consume()
                                    emitFromY(change.position.y)
                                }
                            }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            val activeColor = if (enabled) tokens.accentBright else tokens.textMuted
            val inactiveColor = tokens.border.copy(alpha = 0.8f)
            val thumbColor = if (enabled) tokens.textPrimary else tokens.textMuted
            val zeroColor = tokens.textMuted.copy(alpha = 0.55f)

            Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 10.dp)) {
                val centerX = size.width / 2f
                val trackWidth = 8.dp.toPx()
                val usableHeight = size.height

                // Linha guia de 0 dB
                val zeroY = usableHeight * (1f - zeroNorm)
                drawLine(
                    color = zeroColor,
                    start = Offset(centerX - 18.dp.toPx(), zeroY),
                    end = Offset(centerX + 18.dp.toPx(), zeroY),
                    strokeWidth = 1.5.dp.toPx()
                )

                // Trilho de fundo
                drawRoundRect(
                    color = inactiveColor,
                    topLeft = Offset(centerX - trackWidth / 2f, 0f),
                    size = Size(trackWidth, usableHeight),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                )

                // Faixa ativa entre 0 dB e o nível atual
                val thumbY = usableHeight * (1f - normalized)
                val fillTop = minOf(zeroY, thumbY)
                val fillHeight = kotlin.math.abs(zeroY - thumbY)
                if (fillHeight > 1f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                        size = Size(trackWidth, fillHeight),
                        cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                    )
                }

                // Polegar circular amplo e tátil
                drawCircle(
                    color = if (enabled) tokens.accentGlow.copy(alpha = 0.5f) else Color.Transparent,
                    radius = 15.dp.toPx(),
                    center = Offset(centerX, thumbY)
                )
                drawCircle(
                    color = thumbColor,
                    radius = 10.dp.toPx(),
                    center = Offset(centerX, thumbY)
                )
                drawCircle(
                    color = activeColor,
                    radius = 4.dp.toPx(),
                    center = Offset(centerX, thumbY)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = AudioEqMath.formatFrequencyHz(band.centerFreqHz),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = tokens.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun EffectSliderCard(
    title: String,
    valueLabel: String,
    icon: ImageVector,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    supported: Boolean,
    compactHeight: Boolean,
    testTag: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.surface.copy(alpha = 0.60f))
            .border(1.dp, tokens.border.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = if (compactHeight) 6.dp else 8.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) tokens.accentBright else tokens.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = if (supported) tokens.textPrimary else tokens.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (supported) valueLabel else stringResource(R.string.eq_unavailable),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = when {
                    !supported -> tokens.warning
                    enabled -> tokens.accentBright
                    else -> tokens.textMuted
                }
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = tokens.textPrimary,
                activeTrackColor = tokens.accentBright,
                inactiveTrackColor = tokens.border.copy(alpha = 0.8f),
                disabledThumbColor = tokens.textMuted,
                disabledActiveTrackColor = tokens.border,
                disabledInactiveTrackColor = tokens.border.copy(alpha = 0.4f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compactHeight) 32.dp else 38.dp)
                .testTag(testTag)
        )
    }
}

@Composable
private fun BalanceSliderCard(
    balance: Float,
    enabled: Boolean,
    compactHeight: Boolean,
    onBalanceChanged: (Float) -> Unit,
    onCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.surface.copy(alpha = 0.60f))
            .border(1.dp, tokens.border.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = if (compactHeight) 6.dp else 8.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.eq_balance),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                color = tokens.textPrimary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = AudioEqMath.formatBalanceLabel(balance),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = tokens.accentBright
                )
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.surfaceElevated.copy(alpha = 0.85f))
                        .border(1.dp, tokens.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onCenter)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("eq_balance_center_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.eq_balance_center),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textPrimary
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "E",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = tokens.textSecondary
            )
            Slider(
                value = balance.coerceIn(-1f, 1f),
                onValueChange = { raw ->
                    val snapped = if (kotlin.math.abs(raw) < 0.04f) 0f else raw
                    onBalanceChanged(snapped)
                },
                valueRange = -1f..1f,
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = tokens.textPrimary,
                    activeTrackColor = tokens.accentBright,
                    inactiveTrackColor = tokens.border.copy(alpha = 0.8f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(if (compactHeight) 32.dp else 38.dp)
                    .testTag("eq_balance_slider")
            )
            Text(
                text = "D",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = tokens.textSecondary
            )
        }
    }
}
