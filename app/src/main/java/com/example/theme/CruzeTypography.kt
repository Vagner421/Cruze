package com.example.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val CruzeSansFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold)
)

val CruzeMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold)
)

fun buildCruzeTypography(scale: Float): Typography {
    fun Float.scaledSp() = (this * scale).sp
    return Typography(
        displayLarge = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Light,
            fontSize = 46f.scaledSp(),
            lineHeight = 50f.scaledSp(),
            letterSpacing = (-0.5).sp,
            fontFeatureSettings = "tnum"
        ),
        displayMedium = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 32f.scaledSp(),
            lineHeight = 36f.scaledSp(),
            letterSpacing = (-0.2).sp,
            fontFeatureSettings = "tnum"
        ),
        headlineMedium = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 24f.scaledSp(),
            lineHeight = 30f.scaledSp()
        ),
        titleLarge = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 20f.scaledSp(),
            lineHeight = 26f.scaledSp()
        ),
        titleMedium = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 16f.scaledSp(),
            lineHeight = 22f.scaledSp()
        ),
        bodyLarge = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 15f.scaledSp(),
            lineHeight = 21f.scaledSp()
        ),
        bodyMedium = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13f.scaledSp(),
            lineHeight = 18f.scaledSp()
        ),
        labelLarge = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12f.scaledSp(),
            lineHeight = 16f.scaledSp(),
            letterSpacing = 1.2.sp
        ),
        labelMedium = TextStyle(
            fontFamily = CruzeSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11f.scaledSp(),
            lineHeight = 14f.scaledSp(),
            letterSpacing = 1.0.sp
        ),
        labelSmall = TextStyle(
            fontFamily = CruzeMonoFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12f.scaledSp(),
            lineHeight = 16f.scaledSp(),
            fontFeatureSettings = "tnum"
        )
    )
}
