package com.redento.domain

private val unsupportedFilenameChars = Regex("""[\p{Cntrl}\\/:*?"<>|]""")

// Limit the stem to 80 UTF-16 units: even three-byte characters leave room for the prefix and suffix.
internal fun exportStem(title: String, fallback: String): String =
    title.replace(unsupportedFilenameChars, "_").trim().trim('.').take(80)
        .dropLastWhile { it.isHighSurrogate() || it == '.' || it.isWhitespace() }.ifBlank { fallback }

internal fun portableAudioName(position: Int, title: String, extension: String): String {
    val cleaned = exportStem(title, "Faixa")
    return "${(position + 1).toString().padStart(3, '0')} - $cleaned.$extension"
}

internal fun m3uPlaylist(entries: List<Pair<Track,String>>) = buildString {
    appendLine("#EXTM3U")
    for ((track, filename) in entries) {
        val description = "${track.artist} - ${track.title}".replace(Regex("[\r\n]+"), " ")
        appendLine("#EXTINF:${track.seconds.takeIf { it > 0 } ?: -1},$description")
        appendLine(filename)
    }
}
