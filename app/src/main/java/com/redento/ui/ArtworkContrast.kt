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
internal val nightVerse=VersePalette(Color(0xFF130F17),
    listOf(Color(0xFF53F7FF),Color(0xFFFFD8E7),Color(0xFFFF91BA)),
    Color(0xFFF5FAFF),Color(0xFFB5C1CC),Color(0xFFDCE6EF))
internal val dayVerse=VersePalette(Color(0xFFFFF8FB),
    listOf(Color(0xFF00616E),Color(0xFF39358A),Color(0xFF982155)),
    Color(0xFF172432),Color(0xFF556574),Color(0xFF334452))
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
