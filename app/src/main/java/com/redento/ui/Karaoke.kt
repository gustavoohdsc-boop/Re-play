package com.redento.ui

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.sp
import com.redento.domain.LyricLine
import com.redento.domain.sungUntil
import kotlin.math.ceil

/** Follow the player on every frame, damping small jitter but never hiding a seek. */
internal class VerseClock {
    private var frame = -1L
    private var last = 0L
    fun sample(now: Long, media: Long, speed: Float): Long {
        val delta = now - frame
        val predicted = last + kotlin.math.round(delta * speed).toLong()
        val error = media - predicted
        last = if (frame < 0 || delta !in 1..100 || kotlin.math.abs(error) > 80) media
            else (predicted + error / 4).coerceIn(last.coerceAtMost(media + 30), media + 30)
        frame = now
        return last
    }
}

private class VerseImage(val layout: TextLayoutResult, palette: VersePalette, density: Float) {
    private val inset = ceil(6f*density).toInt()
    private val bitmap = createBitmap(layout.size.width+2*inset,layout.size.height+2*inset,Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val wave = VerseWave(bitmap.width,bitmap.height,layout.lineCount,density,
        palette.sung.last().toArgb(),palette.sung.first().toArgb(),palette.waiting.toArgb())

    init {
        val canvas = android.graphics.Canvas(bitmap)
        canvas.translate(inset.toFloat(),inset.toFloat())
        layout.multiParagraph.paint(androidx.compose.ui.graphics.Canvas(canvas),color=Color.White)
    }

    // Interpolate by painted distance between timestamps so narrow and wide glyphs
    // do not cause speed changes. Never cross a word cue while interpolating.
    private val widths = FloatArray(layout.layoutInput.text.length + 1).also { distances ->
        for (i in 1 until distances.size)
            distances[i] = distances[i-1] + layout.getBoundingBox(i-1).width.coerceAtLeast(.01f)
    }
    private fun cursor(line: LyricLine, raw: Float): Float {
        var start = 0
        var stop = line.text.length
        for (cue in line.cues) {
            if (cue.index > raw) { stop = cue.index; break }
            start = cue.index
        }
        if (stop <= start || raw <= start || raw >= stop) return raw
        val target = widths[start] + (widths[stop]-widths[start]) * (raw-start)/(stop-start)
        val hit = widths.binarySearch(target,start,stop+1)
        if (hit >= 0) return hit.toFloat()
        val left = (-hit-2).coerceIn(start,stop-1)
        return left + (target-widths[left])/(widths[left+1]-widths[left]).coerceAtLeast(.001f)
    }

    fun draw(canvas: android.graphics.Canvas, raw: Float, line: LyricLine) {
        val length = line.text.length
        val progress = cursor(line,raw).coerceIn(0f,length.toFloat())
        val index = progress.toInt().coerceIn(0,length-1)
        val row = layout.getLineForOffset(index)
        val box = layout.getBoundingBox(index)
        val rtl = layout.getBidiRunDirection(index)==ResolvedTextDirection.Rtl
        val fraction = progress-index
        val x = if (rtl) box.right-box.width*fraction else box.left+box.width*fraction
        wave.update(x+inset,layout.getLineTop(row)+inset,layout.getLineBottom(row)+inset,rtl,progress,length)
        val save = canvas.save()
        try {
            canvas.translate(-inset.toFloat(),-inset.toFloat())
            canvas.drawBitmapMesh(bitmap,wave.columns,wave.rows,wave.points,0,wave.colors,0,paint)
        } finally { canvas.restoreToCount(save) }
    }
}

@Composable
internal fun verseStyle() = androidx.compose.material3.LocalTextStyle.current.copy(
    fontSize=26.sp,lineHeight=36.sp,letterSpacing=(-.55).sp,fontWeight=FontWeight.Black,
    lineBreak=androidx.compose.ui.text.style.LineBreak.Heading
)

@Composable
internal fun SungLine(line: LyricLine, end: Long, position: State<Long>, palette: VersePalette) {
    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current.density
    val image = remember(layout,palette,density) {
        layout?.takeIf {
            it.layoutInput.text.text == line.text && it.size.width in 1..3800 &&
                it.size.height in 1..3800 && it.size.width.toLong()*it.size.height<=2_000_000
        }?.let { VerseImage(it,palette,density) }
    }
    Text(line.text, Modifier.fillMaxWidth().drawWithContent {
        if (image == null || image.layout.size.width != size.width.toInt() || image.layout.size.height != size.height.toInt())
            drawContent()
        else image.draw(drawContext.canvas.nativeCanvas,line.sungUntil(position.value,end),line)
    },onTextLayout={layout=it},style=verseStyle(),color=palette.waiting)
}
