package com.redento.ui

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/** One continuous surface. Adjacent cells share the very same vertices. */
internal class VerseWave(
    width: Int, height: Int, lines: Int, density: Float,
    private val sung: Int, private val crest: Int, private val waiting: Int
) {
    val columns = ceil(width / (3f * density)).toInt().coerceIn(8, 192)
    val rows = (lines * 6).coerceIn(6, 96)
    private val xs = FloatArray(columns + 1) { width.toFloat() * it / columns }
    private val ys = FloatArray(rows + 1) { height.toFloat() * it / rows }
    val colors = IntArray((columns + 1) * (rows + 1))
    val points = FloatArray(colors.size * 2)
    private val wave = FloatArray(columns + 1)
    private val shades = IntArray(columns + 1)
    private val radius = 38f * density
    private val maxRise = 3.6f * density
    private val fade = 6f * density

    fun update(cursor: Float, top: Float, bottom: Float, rtl: Boolean, progress: Float, length: Int) {
        val span = (bottom - top).coerceAtLeast(1f)
        val rise = min(maxRise, span * .1f) * min(progress, length-progress).coerceIn(0f,1f)
        for (column in xs.indices) {
            val d = if (rtl) xs[column]-cursor else cursor-xs[column]
            val t = (1f - abs(d)/radius).coerceAtLeast(0f)
            wave[column] = rise * t*t*(3f-2f*t)
            shades[column] = when {
                progress <= 0 -> waiting
                progress >= length -> sung
                d < -fade -> waiting
                d < 0 -> mix(waiting, crest, 1f + d/fade)
                d < radius -> mix(crest, sung, d/radius)
                else -> sung
            }
        }
        var k = 0
        for (y in ys) {
            // Decay outside the active row without inverting neighbouring triangles.
            val weight = ((min(y-top, bottom-y) / span + .10f) / .32f).coerceIn(0f,1f)
            for (column in xs.indices) {
                points[k*2] = xs[column]
                points[k*2+1] = y - weight*wave[column]
                colors[k] = when {
                    y < top -> sung
                    y > bottom -> waiting
                    else -> shades[column]
                }
                k++
            }
        }
    }

    private fun mix(a:Int,b:Int,t:Float):Int {
        fun channel(shift:Int):Int {
            val l = (a ushr shift) and 255
            val r = (b ushr shift) and 255
            return (l + t*(r-l)).toInt() shl shift
        }
        return (255 shl 24) or channel(16) or channel(8) or channel(0)
    }
}
