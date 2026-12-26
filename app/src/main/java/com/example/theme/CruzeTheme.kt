package com.example.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.models.AccentIntensity
import com.example.models.LauncherSettings
import com.example.models.ThemeMode

@Immutable
data class CruzeDesignTokens(
    val backgroundTop: Color,
    val studioMid: Color,
    val backgroundBottom: Color,
    val centerSpotlight: Color,
    val studioFloorPeak: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val navBarBackground: Color,
    val border: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentBright: Color,
    val accentGlow: Color,
    val playDiscSurface: Color,
    val playDiscContent: Color,
    val warning: Color,
    val error: Color,
    val dimAlpha: Float,
    val isLightTheme: Boolean
)

val LocalCruzeTokens = staticCompositionLocalOf {
    CruzeDesignTokens(
        backgroundTop = CruzeColors.DeepSlate,
        studioMid = CruzeColors.StudioMid,
        backgroundBottom = CruzeColors.StudioBottom,
        centerSpotlight = CruzeColors.CenterSpotlight,
        studioFloorPeak = CruzeColors.StudioFloorPeak,
        surface = CruzeColors.SurfaceSlate,
        surfaceElevated = CruzeColors.SurfaceElevated,
        navBarBackground = CruzeColors.NavBarSlate,
        border = CruzeColors.SurfaceBorder,
        divider = CruzeColors.HairlineDivider,
        textPrimary = CruzeColors.TextPrimary,
        textSecondary = CruzeColors.TextSecondary,
        textMuted = CruzeColors.TextMuted,
        accent = CruzeColors.IceBluePrimary,
        accentBright = CruzeColors.IceBlueBright,
        accentGlow = CruzeColors.IceBlueGlowTint,
        playDiscSurface = CruzeColors.PlayDiscSurface,
        playDiscContent = CruzeColors.PlayDiscContent,
        warning = CruzeColors.AmberWarning,
        error = CruzeColors.SoftRedError,
        dimAlpha = 0f,
        isLightTheme = false
    )
}

@Composable
fun CruzeLauncherTheme(
    settings: LauncherSettings = LauncherSettings(),
    isNightHours: Boolean = false,
    content: @Composable () -> Unit
) {
    val isLight = when (settings.themeMode) {
        ThemeMode.LIGHT -> true
        ThemeMode.DARK -> false
        ThemeMode.AUTO -> !isNightHours
    }

    val brightnessDim = (1f - settings.interfaceBrightness.coerceIn(0.45f, 1f)) * 0.72f
    val nightDim = if (!isLight && settings.autoNightMode && isNightHours) 0.14f else 0f
    val totalDimAlpha = (nightDim + brightnessDim).coerceIn(0f, 0.55f)

    val tokens = if (isLight) {
        val dayAccent = when (settings.accentIntensity) {
            AccentIntensity.SUBTLE -> Color(0xFF2872A8)
            AccentIntensity.BALANCED -> CruzeColors.DayIceBluePrimary
            AccentIntensity.HIGH -> Color(0xFF0D82D4)
        }
        CruzeDesignTokens(
            backgroundTop = CruzeColors.DayBackgroundTop,
            studioMid = CruzeColors.DayStudioMid,
            backgroundBottom = CruzeColors.DayBackgroundBottom,
            centerSpotlight = CruzeColors.DaySpotlight,
            studioFloorPeak = CruzeColors.DayFloorPeak,
            surface = CruzeColors.DaySurface,
            surfaceElevated = CruzeColors.DaySurfaceElevated,
            navBarBackground = CruzeColors.DayNavBarBackground,
            border = CruzeColors.DayBorder,
            divider = CruzeColors.DayDivider,
            textPrimary = CruzeColors.DayTextPrimary,
            textSecondary = CruzeColors.DayTextSecondary,
            textMuted = CruzeColors.DayTextMuted,
            accent = dayAccent,
            accentBright = CruzeColors.DayIceBlueBright,
            accentGlow = dayAccent.copy(alpha = 0.18f * settings.accentIntensity.factor),
            playDiscSurface = CruzeColors.DayTextPrimary,
            playDiscContent = Color(0xFFF2F6FA),
            warning = CruzeColors.DayAmberWarning,
            error = CruzeColors.DayRedError,
            dimAlpha = totalDimAlpha,
            isLightTheme = true
        )
    } else {
        val bgTop = if (settings.pureBlackBackground) CruzeColors.PureBlack else CruzeColors.DeepSlate
        val bgMid = if (settings.pureBlackBackground) Color(0xFF080C11) else CruzeColors.StudioMid
        val bgBottom = if (settings.pureBlackBackground) Color(0xFF030406) else CruzeColors.StudioBottom
        val accent = when (settings.accentIntensity) {
            AccentIntensity.SUBTLE -> Color(0xFF4BA2D8)
            AccentIntensity.BALANCED -> CruzeColors.IceBluePrimary
            AccentIntensity.HIGH -> Color(0xFF88D4FF)
        }
        CruzeDesignTokens(
            backgroundTop = bgTop,
            studioMid = bgMid,
            backgroundBottom = bgBottom,
            centerSpotlight = if (settings.pureBlackBackground) Color(0xFF0E151D) else CruzeColors.CenterSpotlight,
            studioFloorPeak = if (settings.pureBlackBackground) Color(0xFF101821) else CruzeColors.StudioFloorPeak,
            surface = CruzeColors.SurfaceSlate,
            surfaceElevated = CruzeColors.SurfaceElevated,
            navBarBackground = if (settings.pureBlackBackground) Color(0xFF05070A) else CruzeColors.NavBarSlate,
            border = CruzeColors.SurfaceBorder,
            divider = CruzeColors.HairlineDivider,
            textPrimary = CruzeColors.TextPrimary,
            textSecondary = CruzeColors.TextSecondary,
            textMuted = CruzeColors.TextMuted,
            accent = accent,
            accentBright = CruzeColors.IceBlueBright,
            accentGlow = accent.copy(alpha = 0.20f * settings.accentIntensity.factor),
            playDiscSurface = CruzeColors.PlayDiscSurface,
            playDiscContent = CruzeColors.PlayDiscContent,
            warning = CruzeColors.AmberWarning,
            error = CruzeColors.SoftRedError,
            dimAlpha = totalDimAlpha,
            isLightTheme = false
        )
    }

    val colorScheme = if (isLight) {
        lightColorScheme(
            primary = tokens.accent,
            onPrimary = Color(0xFFF4F7FA),
            secondary = tokens.textSecondary,
            onSecondary = tokens.surfaceElevated,
            background = tokens.backgroundTop,
            onBackground = tokens.textPrimary,
            surface = tokens.surface,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.surfaceElevated,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.border,
            error = tokens.error,
            onError = Color.White
        )
    } else {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = Color(0xFF08141E),
            secondary = tokens.textSecondary,
            onSecondary = tokens.backgroundTop,
            background = tokens.backgroundTop,
            onBackground = tokens.textPrimary,
            surface = tokens.surface,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.surfaceElevated,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.border,
            error = tokens.error,
            onError = Color.White
        )
    }

    CompositionLocalProvider(LocalCruzeTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildCruzeTypography(settings.fontScale.multiplier),
            content = content
        )
    }
}
