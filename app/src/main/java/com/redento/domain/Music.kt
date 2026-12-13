package com.redento.domain

data class Track(
    val id: String, val title: String, val artist: String, val artistId: String,
    val album: String, val albumId: String, val art: String,
    val seconds: Int = 0, val isrc: String = "", val genre: String = ""
)

enum class Kind(val route: String, val label: String) {
    TRACK("track", "Faixas"), ALBUM("album", "Álbuns"),
    ARTIST("artist", "Artistas"), PLAYLIST("playlist", "Playlists")
}

data class MusicCollection(val id: String, val kind: Kind, val name: String, val art: String, val subtitle: String = "")
data class Results(val tracks: List<Track> = emptyList(), val collections: List<MusicCollection> = emptyList())
data class Details(val collection: MusicCollection, val tracks: List<Track>)
data class Lyrics(val plain: String, val lines: List<LyricLine>)
data class LyricLine(val ms: Long, val text: String, val cues: List<WordCue> = emptyList())
data class Canonical(val recordingId: String, val cover: String?)

interface Catalog {
    suspend fun search(query: String, kind: Kind): Results
    suspend fun detail(kind: Kind, id: String): Details
    suspend fun releases(): List<MusicCollection>
    suspend fun mixes(): List<MusicCollection>
    suspend fun mix(id: String): Details
}

interface SimilarArtists { suspend fun similar(artist: String): List<String> }
interface ArtistGenres { suspend fun genres(artist: String): List<String> }
interface CanonicalMusic { suspend fun identify(track: Track): Canonical? }
interface LyricsSource { suspend fun lyrics(track: Track): Lyrics? }
interface VideoSearch { suspend fun find(track: Track): String? }

fun parseLyrics(value: String): List<LyricLine> {
    val stamp = Regex("""\[(\d+):(\d{2})(?:[.:](\d{1,3}))?]""")
    val offset = Regex("""\[offset:([+-]?\d+)]""").find(value)?.groupValues?.get(1)?.toLongOrNull() ?: 0
    return value.lineSequence().flatMap { line ->
        val matches = stamp.findAll(line).toList()
        val words = line.substring((matches.lastOrNull()?.range?.last ?: -1) + 1).trim()
        val times = matches.mapNotNull { match ->
            val (minute, second, fraction) = match.destructured
            val minutes = minute.toLongOrNull() ?: return@mapNotNull null
            if (second.toInt() >= 60) return@mapNotNull null
            val remainder = second.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
            if (minutes > (Long.MAX_VALUE - remainder) / 60_000) return@mapNotNull null
            val time = minutes * 60_000 + remainder
            if (offset > 0 && time > Long.MAX_VALUE - offset) return@mapNotNull null
            time
        }
        times.asSequence().map { time ->
            // Repeated LRC stamps share word timings relative to the first verse.
            val shifted = time + offset
            val base = times.first()
            val cueOffset = if (shifted < Long.MIN_VALUE + base) Long.MIN_VALUE else shifted - base
            timedLine(shifted.coerceAtLeast(0), words, cueOffset)
        }
    }.sortedBy { it.ms }.toList().let { sorted ->
        val result = ArrayList<LyricLine>(sorted.size)
        for (line in sorted) {
            val prev = result.lastOrNull()
            if (prev == null || prev.ms != line.ms) result.add(line)
            else if (prev.text.isBlank()) result[result.lastIndex] = line
            else if (line.text.isNotBlank() && line.text != prev.text)
                result[result.lastIndex] = LyricLine(line.ms, prev.text + "\n" + line.text)
        }
        result
    }
}

// Upper bound keeps the last verse when several lines share a timestamp.
internal fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (lines[mid].ms <= positionMs) low = mid + 1 else high = mid
    }
    return low - 1
}
