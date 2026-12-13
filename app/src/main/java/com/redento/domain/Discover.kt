package com.redento.domain

internal fun taste(events: List<Listening>, likes: List<Track>, now: Long): List<Track> {
    val favorites = likes.mapTo(hashSetOf()) { it.id }
    val recent = events.filter { !it.track.isEpisode && it.ms >= 30000 && it.timestamp in (now - 28L*86400000)..now }
        .groupBy { it.track.id }.values.sortedByDescending { group ->
            group.sumOf { if (now - it.timestamp <= 86400000) 3L else 1L } +
                if (group.first().track.id in favorites) 3 else 0
        }.map { it.maxBy { e -> e.timestamp }.track }
    return (recent.take(12) + likes.filterNot { it.isEpisode } + recent).distinctBy { it.id }.take(16)
}

internal fun offerSongs(groups: List<List<Track>>, profile: List<Track>): List<Track> {
    val used = profile.mapTo(hashSetOf()) { it.id }
    fun identity(t: Track) = t.artist.trim().lowercase() to t.title.trim().lowercase()
    val names = profile.mapTo(hashSetOf(), ::identity)
    return (0 until (groups.maxOfOrNull { it.size } ?: 0)).asSequence()
        .flatMap { i -> groups.mapNotNull { it.getOrNull(i) } }
        .filter { !it.isEpisode && it.title.isNotBlank() && used.add(it.id) && names.add(identity(it)) }.take(36).toList()
}

internal fun rankedSongs(pool: List<Track>, answer: String): List<Track> {
    val raw = answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    if (!raw.startsWith("[") || !raw.endsWith("]")) return emptyList()
    return raw.drop(1).dropLast(1).split(',').mapNotNull { it.trim().toIntOrNull()?.let(pool::getOrNull) }
        .distinctBy { it.id }.take(15)
}

internal fun allowedDay(last: String?, today: String) = last.isNullOrEmpty() || today > last
