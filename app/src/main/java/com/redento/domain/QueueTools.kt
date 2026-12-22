package com.redento.domain

import java.text.Normalizer

private val accents = Regex("\\p{M}+")
private fun String.searchText() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(accents, "")

private val spaces = Regex("\\s+")

// Each instance belongs to one immutable queue snapshot. Skip indexing until the first search.
internal class QueueSearch(private val queue: List<Track>) {
    private val searchable by lazy {
        queue.map { "${it.title} ${it.artist} ${it.album}".searchText() }
    }

    // The unfiltered LazyColumn needs only the rows on screen.
    val all = object : AbstractList<IndexedValue<Track>>() {
        override val size get() = queue.size
        override fun get(index: Int) = IndexedValue(index, queue[index])
    }

    fun matches(query: String): List<IndexedValue<Track>> {
        if (query.isBlank()) return all
        val terms = query.trim().searchText().split(spaces).distinct()
        val keys = searchable
        return buildList {
            for (index in keys.indices) {
                if (terms.all { it in keys[index] }) add(all[index])
            }
        }
    }
}

internal fun queueSummary(queue: List<Track>): String {
    val episodes = queue.count { it.isEpisode }
    val count = when {
        episodes > 0 -> mediaCount(queue.size, episodes)
        else -> songCount(queue.size)
    }
    val seconds = queue.sumOf { it.seconds.coerceAtLeast(0).toLong() }
    if (seconds == 0L) return count
    val duration = when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min"
        else -> "${seconds / 3600} h ${seconds / 60 % 60} min"
    }
    return "$count · $duration" + if (queue.any { it.seconds <= 0 }) "+" else ""
}

internal fun Track.shareText(startSeconds: Long = 0): String {
    val link = when {
        isEpisode -> audioLink(id.removePrefix("pod:")).orEmpty()
        id.startsWith("yt:") -> "https://music.youtube.com/watch?v=" + id.removePrefix("yt:") +
            if (startSeconds > 0) "&t=${startSeconds}s" else ""
        id.startsWith("spotify:track:") -> "https://open.spotify.com/track/" + id.substringAfterLast(':')
        else -> ""
    }
    return "$title — $artist $link".trim()
}

// A touch can reach the controller after playback advanced or a previous tap removed a row.
internal inline fun verifiedQueue(
    displayed: List<Track>, indices: List<Int>, trackAt: (Int) -> Track?
): List<Int>? {
    if (displayed.size != indices.size) return null
    for (row in indices.indices) {
        if (displayed[row] != trackAt(indices[row])) return null
    }
    return indices
}

// Only delete ranges that appeared in the confirmation. A media item can fail to decode.
internal fun removalRanges(indices: List<Int>): List<IntRange> = buildList {
    for (index in indices.sortedDescending()) {
        val previous = lastOrNull()
        if (previous != null && index == previous.first - 1) {
            this[lastIndex] = index..previous.last
        } else {
            add(index..index)
        }
    }
}

// Null means identity mapping. A playlist search locates a row without slicing the queue.
internal fun playlistPositions(tracks: List<Track>, query: String): List<Int>? {
    val text = query.trim()
    if (text.isEmpty()) return null
    return tracks.indices.filter { i ->
        tracks[i].title.contains(text, true) || tracks[i].artist.contains(text, true)
    }
}

/** Row where a dragged item lands. Offset and row height use the same unit. */
internal fun dropIndex(from: Int, offset: Float, rowHeight: Int, last: Int): Int {
    if (rowHeight <= 0 || last < 0) return from
    return (from + kotlin.math.round(offset / rowHeight).toInt()).coerceIn(0, last)
}
