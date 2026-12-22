package com.redento.ui

import android.graphics.Bitmap
import androidx.compose.foundation.gestures.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val tones = android.util.LruCache<String, Int>(64)

@Composable
internal fun artworkTone(url: String) = remember(url) { mutableStateOf(tones.get(url)?.let { Color(it) }) }

@Composable
internal fun artworkSurface(tone: Color?): Color {
    val colors = MaterialTheme.colorScheme
    val animated by animateColorAsState(if (tone == null) colors.surfaceContainerHigh else lerp(colors.surface, tone, .8f),
        animationSpec=tween(480),label="Cor da capa")
    return readableSurface(animated, colors.surface, colors.onSurface, colors.onSurfaceVariant)
}

@Composable
internal fun artworkGradient(tone:Color?):Brush {
    val top=artworkSurface(tone)
    val base=MaterialTheme.colorScheme.surface
    return Brush.verticalGradient(0f to top, .31f to top, .62f to lerp(top,base,.63f), .92f to base)
}

internal suspend fun extractTone(url: String, bitmap: Bitmap): Color? = withContext(Dispatchers.Default) {
    tones.get(url)?.let { return@withContext Color(it) }
    if(bitmap.isRecycled) return@withContext null
    val palette=Palette.from(bitmap).resizeBitmapArea(96*96).maximumColorCount(20).clearFilters().generate()
    val samples=palette.swatches.map { Color(it.rgb) to it.population }
    val color=coverColor(samples) ?: return@withContext null
    tones.put(url,color.toArgb())
    color
}

@Composable
internal fun Modifier.trackSwipe(key: String, action: (Float) -> Unit): Modifier {
    val latest by rememberUpdatedState(action)
    return pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val edge = 24.dp.toPx()
            if (down.position.x < edge || down.position.x > size.width - edge) return@awaitEachGesture
            var distance = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                distance = over
                change.consume()
            } ?: return@awaitEachGesture
            val completed = horizontalDrag(drag.id) { change ->
                distance += change.positionChange().x
                change.consume()
            }
            if (completed && kotlin.math.abs(distance) >= 64.dp.toPx()) latest(distance)
        }
    }
}
