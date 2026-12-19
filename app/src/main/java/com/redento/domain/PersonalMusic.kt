package com.redento.domain

import kotlin.random.Random

private const val MONTH = 28L * 86_400_000
private fun Track.artistKey() = artistName(artist).lowercase()

internal fun dailyMixSeeds(events: List<Listening>, day: Long, likes: List<Track> = emptyList()): List<Track> {
    val scores = mutableMapOf<String, Int>()
    val songs = mutableMapOf<String, Track>()
    fun vote(track: Track, weight: Int) {
        if (!track.id.startsWith("yt:") || track.artist.isBlank()) return
        songs[track.id] = track
        scores[track.id] = ((scores[track.id] ?: 0) + weight).coerceAtMost(36)
    }
    for (event in events) if (event.ms >= 30_000) {
        val age = day - event.timestamp / 86_400_000L
        vote(event.track, when (age) {
            in 0..7 -> 6
            in 8..28 -> 3
            else -> 1
        })
    }
    likes.distinctBy { it.id }.forEach { vote(it, 8) }
    val pool = songs.values.groupBy { it.artistKey() }.filterKeys { it.isNotBlank() }
        .entries.sortedWith(compareByDescending<Map.Entry<String, List<Track>>> { group ->
            group.value.sumOf { scores.getValue(it.id) }
        }.thenBy { it.key }).take(6)
    val random = Random(day)
    // Keep the strongest artist and rotate the others daily.
    return (pool.take(1) + pool.drop(1).shuffled(random).take(2)).map { group ->
        group.value.sortedWith(compareByDescending<Track> { scores[it.id] }.thenBy { it.id }).first()
    }
}

internal fun personalMusic(events: List<Listening>, likes: List<Track>, now: Long): List<Details> {
    val liked = likes.filterNot { it.isEpisode }.distinctBy { it.id }
    val likedIds = liked.mapTo(hashSetOf()) { it.id }
    val recent = mutableMapOf<String, Int>()
    val last = mutableMapOf<String, Long>()
    val songs = mutableMapOf<String, Track>()
    for ((track, time, ms) in events) {
        if (track.isEpisode || ms < 30_000 || time > now) continue
        if (now - time < MONTH) recent[track.id] = (recent[track.id] ?: 0) + 1
        if (time >= (last[track.id] ?: Long.MIN_VALUE)) {
            last[track.id] = time
            songs[track.id] = track
        }
    }
    val repeats = recent.filterValues { it >= 2 }.keys.sortedWith(
        compareByDescending<String> { recent[it] }.thenByDescending { it in likedIds }
            .thenByDescending { last[it] }.thenBy { it }).take(25).map { songs.getValue(it) }
    val artists = liked.mapTo(hashSetOf()) { it.artistKey() }
    val genres = liked.mapTo(hashSetOf()) { musicGenre(it.genre).lowercase() }
    val forgotten = songs.values.filter { track ->
        track.id !in recent && (track.id in likedIds ||
            track.artistKey().let { it.isNotBlank() && it in artists } ||
            musicGenre(track.genre).lowercase().let { it.isNotBlank() && it in genres })
    }.sortedBy { it.id }.shuffled(Random(now / 86_400_000L)).take(25)
    return buildList {
        fun playlist(id: String, name: String, subtitle: String, tracks: List<Track>) {
            if (tracks.isNotEmpty()) add(Details(MusicCollection(id, Kind.PLAYLIST, name,
                tracks.first().art, subtitle), tracks))
        }
        playlist("repeat-28", "Não sai do seu fone", "Em repetição nos últimos 28 dias", repeats)
        playlist("back-28", "Quanto tempo!", "Do seu gosto, sem tocar há pelo menos 28 dias", forgotten)
    }
}
