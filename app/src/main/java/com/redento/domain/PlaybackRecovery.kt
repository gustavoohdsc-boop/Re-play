package com.redento.domain

// Positive values are wall-clock deadlines. Zero means off.
internal const val SLEEP_AT_END = -1L

internal fun sleepTimerExpired(deadline: Long, now: Long) = deadline > 0 && now >= deadline

internal enum class Recovery { RETRY_SAME, PAUSE }

// A brief isPlaying event does not establish that the audio output works.
internal fun recovery(runtimeFailure: Boolean, compatibility: Boolean, requested: Boolean, index: Int, count: Int) =
    if (runtimeFailure && !compatibility && requested && index in 0 until count)
        Recovery.RETRY_SAME else Recovery.PAUSE

internal fun preloadTarget(next: String?, pending: String?, ready: Boolean, buffering: Boolean): String? =
    next?.takeIf { ready || buffering }

// DetailsScreen has one collection header before its song rows.
internal fun visibleYoutubeSongs(tracks: List<Track>, visibleItems: List<Int>): List<Track> =
    visibleItems.asSequence().mapNotNull { tracks.getOrNull(it - 1) }
        .filter { it.id.startsWith("yt:") }.distinctBy { it.id }.take(2).toList()
