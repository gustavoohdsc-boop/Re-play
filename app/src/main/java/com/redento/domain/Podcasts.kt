package com.redento.domain

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

internal val Track.isEpisode get() = id.startsWith("pod:")
internal fun audioLink(raw: String): String? = raw.takeIf { it.length <= 2048 }
    ?.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()
internal fun Track.episodeUrl() = requireNotNull(audioLink(id.removePrefix("pod:"))) { "Episódio sem endereço HTTPS." }

internal fun episodeSeconds(text: String): Int {
    val parts = text.trim().split(':')
    if (parts.size !in 1..3) return 0
    var seconds = 0
    for ((i, field) in parts.withIndex()) {
        val n = field.toIntOrNull() ?: return 0
        if (n !in 0..(if (i == 0) 604800 else 59)) return 0
        seconds = seconds * 60 + n
        if (seconds > 604800) return 0
    }
    return seconds
}

internal fun readEpisodes(xml: XmlPullParser, input: InputStream, show: String, cover: String): List<Track> {
    xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    if (xml.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
        xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    }
    xml.setInput(input, null)
    val episodes = linkedMapOf<String, Track>()
    var item = 0
    var title = ""
    var url = ""
    var art = cover
    var seconds = 0
    var field = ""
    val text = StringBuilder()
    while (episodes.size < 60) {
        when (xml.nextToken()) {
            XmlPullParser.END_DOCUMENT -> break
            XmlPullParser.DOCDECL -> error("Feed RSS incompatível.")
            XmlPullParser.START_TAG -> {
                if (xml.name == "item" && item == 0) {
                    item = xml.depth
                    title = ""; url = ""; art = cover; seconds = 0
                } else if (item > 0 && xml.depth == item + 1) {
                    when (xml.name) {
                        "title", "duration" -> { field = xml.name; text.clear() }
                        "image" -> art = audioLink(xml.getAttributeValue(null,"href").orEmpty()) ?: cover
                        "enclosure" -> {
                            val type = xml.getAttributeValue(null,"type").orEmpty()
                            val link = audioLink(xml.getAttributeValue(null,"url").orEmpty())
                            if (link != null && (type.startsWith("audio/", true) ||
                                type.isBlank() && link.substringBefore('?').lowercase().endsWith(".mp3"))) url = link
                        }
                    }
                }
            }
            XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF ->
                if (field.isNotEmpty() && text.length < 512) text.append(xml.text.orEmpty().take(512))
            XmlPullParser.END_TAG -> {
                if (item > 0 && xml.depth == item + 1 && field == xml.name) {
                    if (field == "title") title = text.toString().trim().take(240)
                    else seconds = episodeSeconds(text.toString())
                    field = ""
                }
                if (item > 0 && xml.depth == item) {
                    if (url.isNotEmpty() && title.isNotBlank()) episodes.putIfAbsent(url,
                        Track("pod:$url", title, show, "", show, "", art, seconds, genre = "Podcast"))
                    item = 0
                }
            }
        }
    }
    return episodes.values.toList()
}

internal val Track.bookmarkKey: String get() =
    "episode-" + java.util.UUID.nameUUIDFromBytes(id.toByteArray())

internal fun episodeBookmark(position: Long, duration: Long): Long =
    if (position < 5000 || duration > 0 && position >= duration - 5000) 0 else position

private val episodeKeyPattern = Regex("episode-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")

internal fun validBookmarks(values: Map<String, *>): Map<String, Long> = buildMap {
    for ((key, value) in values) {
        if (value is Long && value in 5000L..604800000L && episodeKeyPattern.matches(key)) put(key, value)
    }
}

internal fun Track.resumePosition(position: Long): Long =
    if (isEpisode) episodeBookmark(position, seconds * 1000L) else 0L

internal data class UnfinishedEpisode(val track: Track, val position: Long)

internal fun unfinishedEpisodes(events: List<Listening>, positions: Map<String, Long>): List<UnfinishedEpisode> {
    if (positions.isEmpty()) return emptyList()
    return events.asSequence().map { it.track }.filter { it.isEpisode }.distinctBy { it.id }
        .mapNotNull { track ->
            val position = track.resumePosition(positions[track.bookmarkKey] ?: 0L)
            if (position > 0) UnfinishedEpisode(track, position) else null
        }
        .take(minOf(5, positions.size)).toList()
}
