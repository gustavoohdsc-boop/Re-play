package com.redento.domain

internal fun playbackTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val minutes = total / 60
    val prefix = if (minutes < 60) "$minutes" else
        "${minutes / 60}:" + (minutes % 60).toString().padStart(2, '0')
    return "$prefix:" + (total % 60).toString().padStart(2, '0')
}

internal fun displayedPosition(time: Float, duration: Float): Float =
    if (duration > 0f) time.coerceIn(0f, duration) else time.coerceAtLeast(0f)
