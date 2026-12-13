package com.redento.domain

private val ytId = Regex("[A-Za-z0-9_-]{11}")
private val scaledArt = Regex("""(=)(?:w\d+-h\d+|s\d+)(?=-|$|\?)""")
internal fun artworkOptions(song: Track): List<String> {
    val original = song.art.trim()
    val host = runCatching { java.net.URI(original).host }.getOrNull().orEmpty()
    val video = song.id.removePrefix("yt:")
    val yt = song.id.startsWith("yt:") && ytId.matches(video)
    val square = host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com")
    return buildList {
        if (square) add(scaledArt.replaceFirst(original, "=w1200-h1200"))
        if (yt && (original.isBlank() || host.endsWith(".ytimg.com") || host == "img.youtube.com")) {
            add("https://i.ytimg.com/vi/$video/maxresdefault.jpg")
            add("https://i.ytimg.com/vi/$video/hqdefault.jpg")
        }
        if (original.isNotBlank()) add(original)
        if (yt) add("https://i.ytimg.com/vi/$video/hqdefault.jpg")
    }.distinct()
}

internal fun mosaicSongs(tracks: List<Track>): List<Track> {
    val songs = tracks.asSequence().filter { it.art.isNotBlank() }
        .distinctBy { it.art }.take(4).toList()
    return if (songs.size == 4) songs else songs.take(1).ifEmpty {
        tracks.firstOrNull { it.id.startsWith("yt:") }?.let { listOf(it) }.orEmpty()
    }
}

// Kotlin Char is a UTF-16 unit. Keep a complete symbol for emoji and non-BMP scripts.
internal fun coverInitial(label: String): String {
    val value = label.trimStart()
    if (value.isEmpty()) return "♪"
    val first = value.codePointAt(0)
    if (first in 0xD800..0xDFFF) return "♪"
    return String(Character.toChars(Character.toUpperCase(first)))
}
