package com.redento.domain

internal const val PODCAST_MIX = "daily-podcasts"
internal const val MUSIC_MIX_TITLE = "Mix de músicas"

internal fun podcastMixCard() = MusicCollection(PODCAST_MIX, Kind.PLAYLIST, "Mix de podcasts", "",
    "Episódios dos seus programas e novas descobertas")

// Favorites created by the old genre shelf used the label itself as the mix ID.
internal fun isPodcastMix(source: String, id: String) =
    source == "daily" && id == PODCAST_MIX ||
        source == "mix" && id.trim().lowercase() in setOf("podcast", "podcasts")

internal fun preferredShows(events: List<Listening>, likes: List<Track>, downloads: List<Track>): List<String> {
    val recent = events.asSequence().filter { it.track.isEpisode && it.ms >= 30_000 }
        .sortedByDescending { it.timestamp }.map { it.track }
    return (recent + likes.asSequence() + downloads.asSequence())
        .filter { it.isEpisode }.map { it.artist.trim() }.filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }.take(2).toList()
}

// Alternate programs, keeping unplayed episodes ahead of repeats even across different feeds.
internal fun podcastQueue(groups: List<List<Track>>, events: List<Listening>, day: Long): List<Track> {
    val heard = events.asSequence().filter { it.track.isEpisode && it.ms >= 30_000 }
        .mapTo(hashSetOf()) { it.track.id }
    val episodes = groups.flatten().filter { it.isEpisode && it.title.isNotBlank() }
        .distinctBy { it.id }.groupBy { it.artist.trim().lowercase() }
    val random = kotlin.random.Random(day)
    val programs = episodes.values.map { rows ->
        val pool = rows.take(12)
        // Keep the latest release at the front, vary the rest every day.
        pool.take(1) + pool.drop(1).shuffled(random) + rows.drop(12)
    }
    return buildList {
        for (replay in listOf(false, true)) {
            val buckets = programs.map { row -> row.filter { (it.id in heard) == replay } }
            for (index in 0 until 12) {
                for (bucket in buckets) {
                    bucket.getOrNull(index)?.let { add(it) }
                    if (size == 12) return@buildList
                }
            }
        }
    }
}

internal fun offlineMusic(downloads: List<Track>, day: Long) =
    downloads.filterNot { it.isEpisode }.distinctBy { it.id }.shuffled(kotlin.random.Random(day)).take(25)
