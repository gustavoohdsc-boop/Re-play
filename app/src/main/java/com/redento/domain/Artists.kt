package com.redento.domain

private val suffix = Regex("""(?i)( - Topic|VEVO)$""")
fun artistName(raw: String) = raw.trim().replace(suffix,"").trim()
    .takeUnless { it.lowercase() in setOf("artista desconhecido","unknown artist","various artists") }.orEmpty()

fun Track.artistCard(): MusicCollection? {
    if (isEpisode) return null
    val name = artistName(artist).ifBlank { return null }
    val key = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(name.toByteArray())
    return MusicCollection("artist-$key",Kind.ARTIST,name,art)
}

fun artistSuggestions(rows:List<MusicCollection>, excluded:List<String>):List<MusicCollection> {
    val seen = excluded.mapTo(hashSetOf()) { artistName(it).lowercase() }
    return rows.map { it.copy(name=artistName(it.name)) }.filter { it.name.isNotBlank() && seen.add(it.name.lowercase()) }.take(12)
}

internal fun artistFromId(id: String) =
    String(java.util.Base64.getUrlDecoder().decode(id.removePrefix("artist-")), Charsets.UTF_8)
