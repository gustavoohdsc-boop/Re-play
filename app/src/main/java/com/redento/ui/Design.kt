package com.redento.ui

import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val ink = Color(0xFF0A1A21)
internal val pool = Color(0xFF50E8F5)
internal val petal = Color(0xFFFF96B2)

@Composable
internal fun FilterRail(labels: List<String>, active: Int, select: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val reduced = LocalReduceMotion.current
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            val scale = animateFloatAsState(if (reduced || active == index) 1f else .96f, spring(.64f,510f), label = "Filtro")
            FilterChip(active == index, { select(index) }, {
                Text(label, fontWeight = if (active == index) FontWeight.Bold else FontWeight.Medium)
            }, modifier = Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }, shape = CircleShape, border = null, colors = FilterChipDefaults.filterChipColors(
                containerColor = c.surfaceContainerHigh, labelColor = c.onSurface,
                selectedContainerColor = petal, selectedLabelColor = ink))
        }
    }
}

@Composable
internal fun Eyebrow(text: String, color: Color = MaterialTheme.colorScheme.secondary) {
    Text(text.uppercase(), color = color, style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.ExtraBold, letterSpacing = 1.25.sp, modifier = Modifier.semantics { heading() })
}

// Concentric grooves, two reflected slivers of light and a contrasting centre label.
@Composable
internal fun RecordArt(modifier: Modifier, label: Color = petal, spinning: Boolean = true, continuous: Boolean = false) {
    val angle = remember { Animatable(0f) }
    val animate = spinning && animateArtwork()
    LaunchedEffect(animate, continuous) {
        if (animate && coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor != 0f) {
            if (!continuous) angle.animateTo(34f, tween(800))
            else angle.animateTo(angle.value + 360f, infiniteRepeatable(tween(12500, easing = LinearEasing)))
        }
    }
    Canvas(modifier.graphicsLayer { rotationZ = angle.value }) {
        val r = size.minDimension / 2
        drawCircle(ink, r)
        for (i in 8..19) drawCircle(Color.White.copy(alpha = if (i % 4 == 0) .23f else .1f),
            r * i / 20, style = Stroke(r * .008f))
        for (i in 0..8) {
            val color = pool.copy(alpha = .012f * (9 - i))
            for (angle in listOf(126f, 306f)) drawArc(color, angle + i*2, 38f - i*4, true)
        }
        drawCircle(label, .355f * r)
        drawCircle(ink, .065f * r)
        drawCircle(ink, .035f*r, center + Offset(0f,-.19f*r))
        drawCircle(ink.copy(alpha = .45f), .27f*r, style = Stroke(.01f*r))
    }
}

@Composable
internal fun PlayingMark() {
    val phase = rhythmPhase(1150)
    Canvas(Modifier.size(34.dp).background(ink.copy(alpha=.86f),CircleShape)
        .semantics { contentDescription="Em reprodução" }) {
        repeat(4) { i ->
            val x=size.width*(.29f+i*.14f)
            val h=size.height*(.16f+.085f*kotlin.math.sin(phase.value*(i%2+1)+i*1.75f))
            drawLine(pool,Offset(x,center.y-h),Offset(x,center.y+h),2.6.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

// Five rose petals and an aqua record centre, drawn at the device density.
@Composable
internal fun BlossomMark(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r=size.minDimension
        repeat(5) { i ->
            val angle=(i*72-90)*Math.PI/180
            val p=center+Offset(kotlin.math.cos(angle).toFloat(),kotlin.math.sin(angle).toFloat())*(r*.269f)
            drawCircle(if(i%2==0) petal else Color(0xFFFFADC6),r*.218f,p)
        }
        drawCircle(ink,r*.215f)
        drawCircle(pool,r*.11f)
        drawCircle(ink,r*.038f)
    }
}
