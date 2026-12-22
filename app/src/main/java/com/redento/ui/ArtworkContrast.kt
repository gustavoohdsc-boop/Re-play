package com.redento.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal fun readableSurface(tint: Color, surface: Color, primaryText: Color, secondaryText: Color): Color {
    val foregrounds = listOf(primaryText.luminance(), secondaryText.luminance())
    fun readable(color: Color): Boolean {
        val background = color.luminance()
        return foregrounds.all { (maxOf(it, background) + .05f) / (minOf(it, background) + .05f) >= 4.5f }
    }
    if (readable(tint)) return tint
    val base = when {
        readable(surface) -> surface
        readable(Color.Black) -> Color.Black
        else -> Color.White
    }
    for (step in 1..20) {
        val adjusted = lerp(tint, base, step / 20f)
        if (readable(adjusted)) return adjusted
    }
    return base
}

internal data class VersePalette(val base:Color,val sung:List<Color>,val waiting:Color,val previous:Color,val upcoming:Color)
internal val nightVerse=VersePalette(Color(0xFF100D0E),
    listOf(Color(0xFFFE96AF),Color(0xFFFFD8E4),Color(0xFF5FD4FD)),
    Color(0xFFFFF5F7),Color(0xFFC4B2B8),Color(0xFFE8DADF))
internal val dayVerse=VersePalette(Color(0xFFFFF9FB),
    listOf(Color(0xFFB3265A),Color(0xFF7D2742),Color(0xFF00658A)),
    Color(0xFF23151B),Color(0xFF66484F),Color(0xFF4A3038))
internal fun verseScroll(motion:Boolean,smooth:Boolean,follow:Boolean):Boolean = motion && smooth && follow

// Score visible pigments. Thin black bars and tiny saturated logos should not tint the player.
internal fun coverColor(samples:List<Pair<Color,Int>>):Color? {
    val visible=samples.filter { it.second>0 && it.first.alpha>=.5f }
    val total=visible.sumOf { it.second }.coerceAtLeast(1)
    val substantial=visible.filter { it.second.toFloat()/total>=.025f }
    val mid=substantial.filter { it.first.luminance() in .012f.. .89f }
    val candidates=mid.ifEmpty { substantial.ifEmpty { visible } }
    return candidates.maxByOrNull { (color,n) ->
        val chroma=maxOf(color.red,color.green,color.blue)-minOf(color.red,color.green,color.blue)
        kotlin.math.sqrt(n.toFloat()/total)*(.24f+chroma*1.8f)
    }?.first
}
