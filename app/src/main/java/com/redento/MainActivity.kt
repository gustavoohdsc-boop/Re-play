package com.redento

import androidx.core.content.edit
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.ui.MusicModel
import com.redento.ui.Redento
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model: MusicModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared(intent)
        if (android.os.Build.VERSION.SDK_INT >= 33 && !getPreferences(MODE_PRIVATE).getBoolean("requestedNotifications", false)) {
            getPreferences(MODE_PRIVATE).edit { putBoolean("requestedNotifications", true) }
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        enableEdgeToEdge()
        setContent {
            val choice by model.theme.collectAsStateWithLifecycle()
            val dark = choice in listOf("Escuro", "OLED") || (choice in listOf("Dinâmico", "Material You", "Rosa") && isSystemInDarkTheme())
            val colors = if (dark) darkColorScheme(
                primary = Color(0xFF52E9F5), onPrimary = Color(0xFF002F36),
                primaryContainer = Color(0xFF124950), onPrimaryContainer = Color(0xFFAEF9FF),
                secondary = Color(0xFFFF96B6), onSecondary=Color(0xFF3B0A20),
                secondaryContainer = Color(0xFF5B263D), onSecondaryContainer = Color(0xFFFFDFEB),
                tertiary = Color(0xFFFFBC72), onTertiary=Color(0xFF452200),
                background = Color(0xFF110F15), surface = Color(0xFF110F15),
                surfaceContainerLowest=Color(0xFF0B0A0E), surfaceContainerLow=Color(0xFF1B171E),
                surfaceContainer = Color(0xFF211B24), surfaceContainerHigh = Color(0xFF2C242E),
                surfaceContainerHighest=Color(0xFF392F3A), surfaceVariant = Color(0xFF382D39),
                onSurface = Color(0xFFFFF7FA), onBackground=Color(0xFFFFF7FA),
                onSurfaceVariant = Color(0xFFDBCFD9), outline=Color(0xFFA895A3), outlineVariant=Color(0xFF51424F)
            ) else lightColorScheme(
                primary = Color(0xFF006573), onPrimary = Color.White,
                primaryContainer = Color(0xFFA2F6FF), onPrimaryContainer = Color(0xFF00343B),
                secondary = Color(0xFF9B2456), onSecondary=Color.White, secondaryContainer = Color(0xFFFFD9E5),
                onSecondaryContainer = Color(0xFF4E142B), tertiary = Color(0xFF894C00),
                tertiaryContainer = Color(0xFFFFBB58), background = Color(0xFFFFF9FC),
                surface = Color(0xFFFFF9FC), surfaceVariant = Color(0xFFF8DEE7),
                surfaceContainerLow=Color(0xFFFFF2F7),surfaceContainer=Color(0xFFFBEAF2),
                surfaceContainerHigh = Color(0xFFF5E2EC),surfaceContainerHighest=Color(0xFFEFDAE5),
                onSurface = Color(0xFF23151E), onSurfaceVariant = Color(0xFF58424E)
            )
            LaunchedEffect(dark) {
                val bar = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            val selectedColors = when {
                choice == "Rosa" -> if (dark) colors.copy(
                    primary = Color(0xFFFFABCC), onPrimary = Color(0xFF43142B),
                    primaryContainer = Color(0xFF60203F), onPrimaryContainer = Color(0xFFFFDBE8),
                    background = Color(0xFF190F16), surface = Color(0xFF190F16),
                    surfaceContainer = Color(0xFF24131E), surfaceContainerHigh = Color(0xFF38202D)
                ) else colors.copy(
                    primary = Color(0xFF94154F), onPrimary = Color.White,
                    primaryContainer = Color(0xFFFFDBE8), onPrimaryContainer = Color(0xFF583346),
                    background = Color(0xFFFFF8FB), surface = Color(0xFFFFF8FB),
                    surfaceContainer = Color(0xFFFFE7F0), surfaceContainerHigh = Color(0xFFFFDBE8)
                )
                choice == "OLED" -> colors.copy(background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF101010))
                choice == "Material You" && android.os.Build.VERSION.SDK_INT >= 31 ->
                    if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                else -> colors
            }
            MaterialTheme(colorScheme = selectedColors) { Redento(model) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        shared(intent)
    }
    private fun shared(intent: android.content.Intent?) {
        if (intent?.action == android.content.Intent.ACTION_SEND) {
            intent.getStringExtra(android.content.Intent.EXTRA_TEXT)?.let { model.importLink.value = it }
        }
    }
}
