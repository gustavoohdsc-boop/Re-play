package com.redento.domain

private val ytId = Regex("[A-Za-z0-9_-]{11}")
private val scaledArt = Regex("""(=)(?:w\d+-h\d+|s\d+)(?=-|$|\?)""")
private val appleArt = Regex("""/\d+x\d+bb(?=\.)""")
internal fun sharperArt(url: String, edge: Int): String {
    if (!url.startsWith("https://")) return url
    val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return url
    val path = url.substringBefore('?')
    val tail = url.substring(path.length)
    val requested = edge.coerceIn(192, 1600)
    return when {
        host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com") -> {
            val scale = scaledArt.find(path) ?: return url
            val size = scale.value.drop(2).takeWhile(Char::isDigit).toIntOrNull() ?: return url
            if (size >= requested) url else scaledArt.replaceFirst(path, "=w${requested}-h$requested") + tail
        }
        host.endsWith(".mzstatic.com") -> appleArt.replace(path) {
            val size = it.value.drop(1).substringBefore('x').toIntOrNull() ?: 0
            if (size >= requested) it.value else "/${requested}x${requested}bb"
        } + tail
        host.endsWith(".sndcdn.com") && requested >= 300 -> path.replace("-large.", "-t500x500.") + tail
        else -> url
    }
}

internal fun artworkOptions(song: Track, edge: Int = 1200): List<String> {
    val original = song.art.trim()
    val host = runCatching { java.net.URI(original).host }.getOrNull().orEmpty()
    val video = song.id.removePrefix("yt:")
    val yt = song.id.startsWith("yt:") && ytId.matches(video)
    return buildList {
        if (original.isNotBlank()) sharperArt(original, edge).takeIf { it != original }?.let { add(it) }
        if (yt && (original.isBlank() || host.endsWith(".ytimg.com") || host == "img.youtube.com")) {
            if (edge > 480) add("https://i.ytimg.com/vi/$video/maxresdefault.jpg")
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
