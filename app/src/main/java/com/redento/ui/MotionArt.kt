package com.redento.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.*

internal enum class MotionStyle(val tint: Long) {
    RIFF(0xffffb14a), PULSE(0xff5fd4fd), GROOVE(0xfffe96af),
    TIDE(0xff8adff0), BLOOM(0xfff9b9c6), VOICE(0xffffcf80)
}

internal fun motionFor(genre: String): MotionStyle {
    val name = genre.lowercase()
    fun has(vararg tags: String) = tags.any { it in name }
    return when {
        has("podcast") -> MotionStyle.VOICE
        has("rock","metal","punk") -> MotionStyle.RIFF
        has("eletr","electr","house","techno","dance","edm") -> MotionStyle.PULSE
        has("funk","hip hop","hip-hop","rap","trap","reggae") -> MotionStyle.GROOVE
        has("mpb","bossa","jazz","cláss","classical","lo-fi","ambient","acúst","sertanej","samba") -> MotionStyle.TIDE
        else -> MotionStyle.BLOOM
    }
}

internal val LocalReduceMotion = staticCompositionLocalOf { false }

// Both destinations can be composed during a navigation transition.
// Only the resumed destination needs a continuous decorative frame clock.
@Composable
internal fun animateArtwork(): Boolean {
    if (LocalReduceMotion.current) return false
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return lifecycle == Lifecycle.State.RESUMED
}

@Composable
internal fun rhythmPhase(period: Int): State<Float> {
    if (!animateArtwork()) return remember { mutableFloatStateOf(0f) }
    val loop = rememberInfiniteTransition(label = "Ritmo")
    return loop.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(
        tween(period, easing = LinearEasing)), label = "Fase")
}

// Read this in the draw or layer phase so the list itself stays out of the frame loop.
@Composable
internal fun entrance(key: Any, duration: Int): State<Float> {
    if (LocalReduceMotion.current) return remember { mutableFloatStateOf(1f) }
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(duration, easing = LinearOutSlowInEasing)) }
    return progress.asState()
}
