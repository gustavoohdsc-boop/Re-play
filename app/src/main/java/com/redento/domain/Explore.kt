package com.redento.domain

internal val styles = listOf("Pop","Rock","Funk","Hip hop","MPB","Eletrônica","Trap","Sertanejo","R&B","Indie","Samba","Pagode","Jazz","Metal","K-pop","Reggae","Forró","Lo-fi","Blues","Gospel","Punk","Soul","Phonk","Clássica")
private val styleHint = Regex("(?i)(?<![\\p{L}0-9])(" + styles.joinToString("|"){ Regex.escape(it) } + ")(?![\\p{L}0-9])")
internal fun favoriteStyles(history: List<Listening>, now: Long): List<String> {
    val scores = mutableMapOf<String,Long>()
    val labels = mutableMapOf<String,String>()
    for (play in history) {
        val age = now - play.timestamp
        if (play.track.isEpisode || play.ms < 30000 || age !in 0L..(90L*86400000)) continue
        val tag = musicGenre(play.track.genre).takeIf { it.length in 2..32 && it.none { ch -> ch in "/?#" } }
        val genre = tag ?: styleHint.find(play.track.title)?.value ?: continue
        val key = genre.lowercase()
        if (key !in labels) labels[key] = styles.find { it.equals(genre,true) } ?: genre
        scores[key] = (scores[key] ?: 0L) + play.ms.coerceAtMost(600000L) *
            (if (age < 14L*86400000) 2 else 1) * (if (tag == null) 1 else 2)
    }
    return scores.keys.sortedByDescending { scores[it] }.take(4).map { labels.getValue(it) }
}

// Room supplies newest first. Bound the window by plays as well as time so
// occasional genre tags cannot pin a mix after listening habits change.
internal fun listeningMixes(history: List<Listening>, likes: List<Track>, now: Long): List<MusicCollection> {
    val recent = history.asSequence().filter {
        !it.track.isEpisode && it.ms >= 30_000 && now - it.timestamp in 0L until 28L * 86_400_000
    }.take(40).toList()
    val genres = favoriteStyles(recent.take(20), now)
    val songs = linkedMapOf<String, Track>()
    val scores = mutableMapOf<String, Int>()
    fun vote(track: Track, weight: Int) {
        if (track.isEpisode) return
        val name = artistName(track.artist).lowercase().ifBlank { return }
        songs.putIfAbsent(track.id, track)
        scores[name] = (scores[name] ?: 0) + weight
    }
    recent.forEachIndexed { index, play ->
        vote(play.track, when (index) {
            in 0..3 -> 10
            in 4..11 -> 4
            else -> 1
        })
    }
    likes.asSequence().filterNot { it.isEpisode }.distinctBy { it.id }.take(30).forEach { vote(it, 2) }
    val artists = songs.values.groupBy { artistName(it.artist).lowercase() }.entries
        .sortedByDescending { scores[it.key] }.take(6).map { (_, tracks) ->
            val artist = requireNotNull(tracks.first().artistCard())
            artist.copy(kind = Kind.PLAYLIST, subtitle = "Mix de artista")
        }
    val byGenre = genres.map { name ->
        MusicCollection(name, Kind.PLAYLIST, name, "", "Mix por gênero")
    }
    return (artists.take(1) + byGenre.take(1) + artists.drop(1) + byGenre.drop(1))
        .distinctBy { it.name.lowercase() }.take(6)
}

internal fun mixTracks(seeds: List<Track>, suggestions: List<Track>) =
    (seeds.take(5) + suggestions + seeds.drop(5)).filterNot { it.isEpisode }.distinctBy { it.id }.take(40)

internal fun artistSeeds(name: String, history: List<Listening>, likes: List<Track>): List<Track> =
    (history.asSequence().filter { it.ms >= 30_000 }.map { it.track } + likes.asSequence())
        .filter { !it.isEpisode && artistName(it.artist).equals(name, true) }
        .distinctBy { it.id }.take(20).toList()

/** The cover of the first track found for each genre, keyed by lowercase name. No cover appears under two genres. */
internal fun genreSleeves(tracks: List<Track>): Map<String, String> {
    val sleeves = linkedMapOf<String, String>()
    val used = hashSetOf<String>()
    for (track in tracks) {
        if (track.isEpisode || track.art.isBlank()) continue
        val genre = musicGenre(track.genre).lowercase()
        if (genre.isNotBlank() && genre !in sleeves && used.add(track.art)) sleeves[genre] = track.art
    }
    return sleeves
}
