package com.redento.data

import java.net.URI
import java.net.URLDecoder

fun supportedPlaylist(id: String) = Regex("(PL|OLAK5uy_|RD|UU|FL|LL)[A-Za-z0-9_-]{8,126}").matches(id) || id == "LL"

fun playlistFromLink(input: String): String? {
    val link = Regex("https?://[^\\s<>]+").find(input)?.value ?: return null
    val uri = runCatching { URI(link) }.getOrNull() ?: return null
    if (uri.host?.lowercase() !in setOf("music.youtube.com", "www.youtube.com", "youtube.com", "m.youtube.com", "youtu.be")) return null
    return uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("list=") }
        ?.substringAfter('=')?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.takeIf(::supportedPlaylist)
}

internal fun providerLink(text: String): String? {
    val candidate = Regex("https?://[^\\s<>]+").find(text)?.value ?: return null
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    return candidate.takeIf { uri.userInfo == null && listOf("spotify.com", "spotify.link", "deezer.com", "deezer.page.link",
        "soundcloud.com", "youtube.com", "youtu.be").any { host == it || host.endsWith(".$it") } }
}

internal val spotifyId = Regex("[A-Za-z0-9]{22}")

internal fun spotifyPlaylistId(input: String): String? {
    val uriId = input.trim().removePrefix("spotify:playlist:")
    if (input.trim().startsWith("spotify:playlist:") && spotifyId.matches(uriId)) return uriId
    val uri = spotifyUrl(input) ?: return null
    if (!uri.host.equals("open.spotify.com", true)) return null
    return Regex("/(?:intl-[A-Za-z-]+/)?(?:embed/)?playlist/([A-Za-z0-9]{22})/?")
        .matchEntire(uri.path)?.groupValues?.get(1)
}

private fun spotifyUrl(input: String): URI? {
    val url = Regex("https://[^\\s<>]+", RegexOption.IGNORE_CASE).find(input)?.value ?: return null
    return runCatching { URI(url) }.getOrNull()?.takeIf { it.userInfo == null && it.port in listOf(-1,443) }
}

internal fun shortSpotifyLink(input: String): String? = spotifyUrl(input)?.takeIf {
    it.host.equals("spotify.link", true) && it.path.matches(Regex("/[A-Za-z0-9_-]+/?"))
}?.toASCIIString()
