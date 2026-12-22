package com.redento.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.redento.R

// Archivo, semi-condensed. Titles only: body text keeps the font chosen on the device.
private val archivo = FontFamily(
    Font(R.font.archivo_semibold, FontWeight.SemiBold),
    Font(R.font.archivo_extrabold, FontWeight.ExtraBold)
)

private fun TextStyle.heading(weight: FontWeight = FontWeight.ExtraBold) =
    copy(fontFamily = archivo, fontWeight = weight, letterSpacing = 0.sp)

internal val replayType = Typography().run {
    copy(
        displayLarge = displayLarge.heading(), displayMedium = displayMedium.heading(), displaySmall = displaySmall.heading(),
        headlineLarge = headlineLarge.heading(), headlineMedium = headlineMedium.heading(), headlineSmall = headlineSmall.heading(),
        titleLarge = titleLarge.heading(), titleMedium = titleMedium.heading(FontWeight.SemiBold),
        // Material spaces body text out by up to half a sp, which loosens long song titles.
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(letterSpacing = .1.sp), labelLarge = labelLarge.copy(letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(letterSpacing = .1.sp), labelSmall = labelSmall.copy(letterSpacing = .1.sp)
    )
}

// Blossom pink, sky blue and orange. Pink marks what is active, playing or liked; blue carries
// secondary information; orange is rare. Fills use primaryContainer, the same pink day and night;
// primary is the shade that stays readable as text and icons. At night they sit on near-black.
private val night = darkColorScheme(
    primary = Color(0xFFFE96AF), onPrimary = Color(0xFF3B0A20),
    primaryContainer = Color(0xFFFE96AF), onPrimaryContainer = Color(0xFF3B0A20),
    secondary = Color(0xFF03BFFC), onSecondary = Color(0xFF00202E),
    secondaryContainer = Color(0xFF07384B), onSecondaryContainer = Color(0xFFC8EFFF),
    tertiary = Color(0xFFFE9C07), onTertiary = Color(0xFF2E1A00),
    background = Color(0xFF100D0E), onBackground = Color(0xFFFFF5F7),
    surface = Color(0xFF100D0E), onSurface = Color(0xFFFFF5F7),
    surfaceContainerLowest = Color(0xFF0A0809), surfaceContainerLow = Color(0xFF181315),
    surfaceContainer = Color(0xFF20181B), surfaceContainerHigh = Color(0xFF2C1F24),
    surfaceContainerHighest = Color(0xFF3A2830), surfaceVariant = Color(0xFF3A2830),
    onSurfaceVariant = Color(0xFFD3BEC5), outline = Color(0xFF9E858E), outlineVariant = Color(0xFF523841)
)

private val day = lightColorScheme(
    primary = Color(0xFFB3265A), onPrimary = Color.White,
    primaryContainer = Color(0xFFFE96AF), onPrimaryContainer = Color(0xFF3B0A20),
    secondary = Color(0xFF00658A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC4ECFC), onSecondaryContainer = Color(0xFF00283A),
    tertiary = Color(0xFF8A5000), onTertiary = Color.White,
    background = Color(0xFFFFF9FB), onBackground = Color(0xFF23151B),
    surface = Color(0xFFFFF9FB), onSurface = Color(0xFF23151B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF2F6),
    surfaceContainer = Color(0xFFFDEAF0), surfaceContainerHigh = Color(0xFFFBE0E9),
    surfaceContainerHighest = Color(0xFFF7D3DF), surfaceVariant = Color(0xFFFBE0E9),
    onSurfaceVariant = Color(0xFF66484F), outline = Color(0xFF957079), outlineVariant = Color(0xFFE6C3CE)
)

internal fun replayColors(theme: String, dark: Boolean): ColorScheme = when {
    theme == "Rosa" && dark -> night.copy(
        background = Color(0xFF2A0D1A), surface = Color(0xFF2A0D1A),
        surfaceContainerLowest = Color(0xFF1F0812), surfaceContainerLow = Color(0xFF331322),
        surfaceContainer = Color(0xFF3B1728), surfaceContainerHigh = Color(0xFF491E33),
        surfaceContainerHighest = Color(0xFF5A2840), surfaceVariant = Color(0xFF5A2840),
        onSurfaceVariant = Color(0xFFDDBECB), outlineVariant = Color(0xFF5C3A4A)
    )
    theme == "Rosa" -> day.copy(
        primary = Color(0xFFA01F4E), secondary = Color(0xFF005C7E), background = Color(0xFFFFE6EE), surface = Color(0xFFFFE6EE),
        surfaceContainerLow = Color(0xFFFFDDE8), surfaceContainer = Color(0xFFFFD5E2),
        surfaceContainerHigh = Color(0xFFFFCBDB), surfaceContainerHighest = Color(0xFFFDBBCF),
        surfaceVariant = Color(0xFFFFCBDB), onSurfaceVariant = Color(0xFF633C4B), outlineVariant = Color(0xFFE39FB6)
    )
    theme == "OLED" -> night.copy(background = Color.Black, surface = Color.Black,
        surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0B0B0B), surfaceContainer = Color(0xFF101010))
    dark -> night
    else -> day
}
