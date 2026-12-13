package com.redento.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth
import kotlin.math.roundToInt

data class Listening(val track: Track, val timestamp: Long, val ms: Long)
enum class Period(val label: String) {
    WEEKS("4 semanas"), HALF("6 meses"), YEAR("12 meses"), ALL("Sempre")
}
data class Rank(val id: String, val name: String, val plays: Int, val ms: Long, val songs: List<Track>) {
    val cover get() = songs.firstOrNull { it.art.isNotBlank() }?.art.orEmpty()
}

enum class ChartKind(val label: String) {
    TRACK("Faixas"), ARTIST("Artistas"), ALBUM("Álbuns"), GENRE("Gêneros")
}

fun Statistics.chart(kind: ChartKind, byTime: Boolean): List<Rank> {
    val ranked = when (kind) {
        ChartKind.TRACK -> tracks
        ChartKind.ARTIST -> artists
        ChartKind.ALBUM -> albums
        ChartKind.GENRE -> genres
    }
    return if (byTime) ranked.sortedByDescending { it.ms } else ranked
}

fun calendarCells(month: YearMonth): List<LocalDate?> {
    val first = month.atDay(1)
    val offset = first.dayOfWeek.ordinal
    val count = ((offset + month.lengthOfMonth() + 6) / 7) * 7
    return List(count) { index -> (index - offset).takeIf { it in 0 until month.lengthOfMonth() }
        ?.let { first.plusDays(it.toLong()) } }
}

fun hourAt(fraction: Float) = (fraction * 24).toInt().coerceIn(0, 23)

fun growthPercent(now: Long, previous: Long?): Int? = previous?.takeIf { it > 0 }
    ?.let { ((now.toDouble() / it - 1) * 100).roundToInt() }

data class Statistics(
    val tracks: List<Rank>, val artists: List<Rank>, val albums: List<Rank>, val genres: List<Rank>,
    val totalMs: Long, val dailyMs: Long, val peakHour: Int?, val peakDay: DayOfWeek?,
    val streak: Int, val calendar: Map<LocalDate, Long>, val hours: List<Long>, val previousMs: Long?,
    val podcasts: Boolean = false
)
private val nonGenres = setOf(
    "music", "música", "entertainment", "entretenimento", "people & blogs", "pessoas e blogs",
    "gaming", "jogos", "film & animation", "filmes e desenhos", "autos & vehicles", "automóveis",
    "pets & animals", "animais", "sports", "esportes", "travel & events", "viagens e eventos",
    "comedy", "comédia", "news & politics", "notícias e política", "howto & style", "como fazer e estilo",
    "education", "educação", "science & technology", "ciência e tecnologia",
    "nonprofits & activism", "sem fins lucrativos e ativismo"
)
internal fun musicGenre(value: String) = value.trim().takeUnless { it.lowercase() in nonGenres }.orEmpty()

private val collaboration = Regex("""(?i),|;|\s+(?:feat\.?|ft\.?|&|x|×)\s+""")
internal fun primaryArtist(value: String) = value.split(collaboration, limit = 2).first().trim()
private const val edition = """(?:(?:super\s+)?deluxe(?:\s+(?:edition|version))?|expanded(?:\s+edition)?|(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?)"""
private val editionSuffix = Regex("""(?i)\s*(?:\($edition\)|\[$edition\]|[-–—]\s*$edition)$""")
private fun albumKey(track: Track): String {
    if (track.album.isBlank()) return ""
    val artist = primaryArtist(track.artist).lowercase().ifBlank { track.artistId.ifBlank { track.albumId } }
    val album = track.album.trim().replace(editionSuffix, "").trim().lowercase()
    return "album:${artist.length}:$artist:$album"
}

private const val PLAY_MS = 30_000L

fun periodStart(period: Period, today: LocalDate): LocalDate? = when (period) {
    Period.WEEKS -> today.minusWeeks(4).plusDays(1)
    Period.HALF -> today.plusDays(1).minusMonths(6)
    Period.YEAR -> today.plusDays(1).minusMonths(12)
    Period.ALL -> null
}

fun statistics(
    events: List<Listening>, first: LocalDate?, last: LocalDate, zone: ZoneId, podcasts: Boolean = false
): Statistics {
    val previousStart = first?.minusDays((last.toEpochDay() - first.toEpochDay() + 1).coerceAtLeast(0))
    var previous = 0L
    val counted = ArrayList<Listening>()
    val calendar = mutableMapOf<LocalDate, Long>()
    val hours = LongArray(24)
    val weekdays = LongArray(7)
    var total = 0L
    val floor = (previousStart ?: first)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
    val ceiling = last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    for (event in events) {
        if (event.track.isEpisode != podcasts) continue
        if (event.ms <= 0 || event.timestamp >= ceiling || event.timestamp < 0 || event.ms > 366L*86400000) continue
        val startDay = Instant.ofEpochMilli(event.timestamp).atZone(zone).toLocalDate()
        if (event.ms >= PLAY_MS && (first == null || startDay >= first)) counted.add(event)
        // Attribute elapsed listening to local hours, counting the session only once.
        var cursor = maxOf(event.timestamp, floor)
        val end = minOf(ceiling, if (event.timestamp > Long.MAX_VALUE-event.ms) Long.MAX_VALUE else event.timestamp+event.ms)
        var transition = zone.rules.nextTransition(Instant.ofEpochMilli(cursor))?.instant?.toEpochMilli()
        while (cursor < end) {
            val date = Instant.ofEpochMilli(cursor).atZone(zone)
            val day = date.toLocalDate()
            // Split at the next wall-clock hour or offset change, whichever comes first.
            val elapsed = date.minute * 60_000L + date.second * 1000L + date.nano / 1_000_000
            val next = minOf(end, cursor + 3_600_000L - elapsed, transition ?: Long.MAX_VALUE)
            if (next == transition && next < end) {
                transition = zone.rules.nextTransition(Instant.ofEpochMilli(next))?.instant?.toEpochMilli()
            }
            val part = next-cursor
            cursor = next
            if (first != null && day < first) { previous += part; continue }
            calendar[day] = calendar.getOrDefault(day, 0L) + part
            hours[date.hour] += part
            weekdays[date.dayOfWeek.ordinal] += part
            total += part
        }
    }
    fun rank(key: (Track) -> String, label: (Track) -> String): List<Rank> =
        counted.groupBy { key(it.track) }.filterKeys { it.isNotBlank() }
            .map { (id, matches) ->
                val newest = matches.maxBy { it.timestamp }.track
                val songs = if (matches.size == 1) listOf(newest) else
                    matches.groupBy { it.track.id }.values
                        .sortedWith(compareByDescending<List<Listening>> { it.size }.thenBy { it.first().track.id })
                        .map { group -> group.maxBy { it.timestamp }.track }
                Rank(id, label(newest), matches.size, matches.sumOf { it.ms }, songs)
            }
            .sortedWith(compareByDescending<Rank> { it.plays }.thenBy { it.name }.thenBy { it.id })
    val start = first ?: calendar.keys.minOrNull() ?: last
    val days = (last.toEpochDay() - start.toEpochDay() + 1).coerceAtLeast(1)
    var day = if (last in calendar) last else last.minusDays(1)
    var streak = 0
    while (day in calendar) { streak++; day = day.minusDays(1) }
    // Prefer a known channel ID over a name supplied by another engine.
    val channels = counted.asSequence().map { it.track }.filter { it.artistId.startsWith("UC") }
        .groupBy { it.artist.trim().lowercase() }.mapValues { (_, tracks) -> tracks.map { it.artistId }.distinct().singleOrNull() }
    fun artistKey(track: Track): String {
        val name = track.artist.trim().lowercase()
        if (track.artistId.startsWith("UC")) return track.artistId
        return channels[name] ?: track.artistId.takeUnless { it.isBlank() || it.removeSuffix(" - Topic").trim().lowercase() == name } ?: name
    }
    return Statistics(
        rank(Track::id, Track::title), rank(::artistKey, Track::artist),
        if (podcasts) emptyList() else rank(::albumKey, Track::album),
        if (podcasts) emptyList() else rank({ musicGenre(it.genre).lowercase() }, Track::genre),
        total, total / days,
        hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] > 0 },
        weekdays.indices.maxByOrNull { weekdays[it] }?.takeIf { weekdays[it] > 0 }?.let { DayOfWeek.entries[it] },
        streak, calendar, hours.toList(), previous.takeIf { first != null }, podcasts
    )
}

internal fun dailyMixSeeds(events: List<Listening>, day: Long): List<Track> {
    val groups = events.filter { it.ms >= PLAY_MS && it.track.id.startsWith("yt:") && it.track.artist.isNotBlank() }
        .groupBy { it.track.artist.trim().lowercase() }.entries
        .sortedWith(compareByDescending<Map.Entry<String, List<Listening>>> { it.value.size }.thenBy { it.key })
        .take(6)
    val random = kotlin.random.Random(day)
    return groups.shuffled(random).take(3).map { (_, events) ->
        events.map { it.track }.distinctBy { it.id }.sortedBy { it.id }.random(random)
    }
}
