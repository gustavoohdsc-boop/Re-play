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

internal enum class MotionStyle(val period: Int, val tint: Long) {
    RIFF(2400, 0xffffa585), PULSE(3000, 0xffbca6ff), GROOVE(3600, 0xffff96b2),
    TIDE(6800, 0xff8aebdf), BLOOM(5400, 0xffffb0d6), VOICE(3200, 0xffffcf80)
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

// Only the canvas reads the frame clock. Text, lists and cover bitmaps remain stable.
@Composable
internal fun MotionArt(style: MotionStyle, modifier: Modifier, color: Color, continuous: Boolean = true) {
    val phase = if (continuous) rhythmPhase(style.period) else {
        val active = animateArtwork()
        val intro = remember(style) { Animatable(0f) }
        LaunchedEffect(active, intro) {
            if (active) intro.animateTo(PI.toFloat(), tween(850))
        }
        intro.asState()
    }
    Canvas(modifier) {
        val a = phase.value
        val r = size.minDimension / 2
        val w = r * .06f
        when (style) {
            MotionStyle.RIFF -> repeat(7) { i ->
                val x = (i - 3) * .23f * r
                val y = (.42f + .26f * sin(3*a + i)) * r
                drawLine(color, center + Offset(x-.14f*r,y), center + Offset(x+.14f*r,-y), w*2, StrokeCap.Square)
            }
            MotionStyle.PULSE -> repeat(4) { i ->
                val t = (a / (2f * PI.toFloat()) + i / 4f) % 1f
                drawCircle(color, r * (.1f + .86f*t), alpha = 1f-t, style = Stroke(w*1.6f))
            }
            MotionStyle.GROOVE -> repeat(5) { i ->
                val y = .43f * r * sin(2*a - i*1.25f)
                drawCircle(color, .16f*r, center + Offset((i-2)*.38f*r,y))
                drawCircle(color, .09f*r, center + Offset((i-2)*.38f*r,-y), alpha=.55f)
            }
            MotionStyle.TIDE -> repeat(3) { row ->
                var prev = Offset.Zero
                for (i in 0..32) {
                    val x = (i-16)/18f
                    val point = center + Offset(x*r, r*((row-1)*.28f + .23f*sin(x*4+a+row*.7f)))
                    if (i > 0) drawLine(color, prev, point, w, StrokeCap.Round)
                    prev = point
                }
            }
            MotionStyle.BLOOM -> rotate(a * 57.29578f) {
                repeat(8) { i ->
                    rotate(i*45f) {
                        drawCircle(color, .22f*r, center + Offset(0f,r*(.59f+.09f*sin(3*a))), style = Stroke(w))
                    }
                }
                drawCircle(color, r*.17f)
            }
            MotionStyle.VOICE -> repeat(9) { i ->
                val x = (i-4)*r*.20f
                val h = r*(.16f + .6f*abs(sin(2*a+i*.74f))*(1f-abs(i-4)/5f))
                drawLine(color, center + Offset(x,h), center + Offset(x,-h), w*1.8f, StrokeCap.Round)
            }
        }
    }
}

// Read this in the draw or layer phase so the list itself stays out of the frame loop.
@Composable
internal fun entrance(key: Any, duration: Int): State<Float> {
    if (LocalReduceMotion.current) return remember { mutableFloatStateOf(1f) }
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(duration, easing = LinearOutSlowInEasing)) }
    return progress.asState()
}
