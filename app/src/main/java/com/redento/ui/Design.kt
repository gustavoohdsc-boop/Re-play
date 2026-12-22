package com.redento.ui

import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.res.painterResource
import com.redento.R

internal val ink = Color(0xFF171518)
internal val pool = Color(0xFF50E8F5)
internal val petal = Color(0xFFFE96AF)

// Shape follows role: rectangular filters, pill actions, square sleeves.
internal val sleeveShape = RoundedCornerShape(4.dp)
internal val tileShape = RoundedCornerShape(8.dp)
private val filterShape = RoundedCornerShape(10.dp)

@Composable
internal fun FilterOption(label: String, selected: Boolean, select: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = select,
        shape = filterShape,
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@Composable
internal fun PinkButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(onClick, modifier, enabled, colors = ButtonDefaults.buttonColors(colors.primaryContainer, colors.onPrimaryContainer), content = content)
}

/** Scrolls at narrow widths and large font sizes. */
@Composable
internal fun FilterRail(labels: List<String>, active: Int, select: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, label -> FilterOption(label, active == index) { select(index) } }
    }
}

@Composable
internal fun GroupLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

// Concentric grooves, two slivers of reflected light and a contrasting centre label.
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
            val color = Color.White.copy(alpha = .008f * (9 - i))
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
            drawLine(Color.White,Offset(x,center.y-h),Offset(x,center.y+h),2.6.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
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
