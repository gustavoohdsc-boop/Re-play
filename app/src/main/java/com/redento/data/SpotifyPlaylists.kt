package com.redento.data

import com.redento.domain.Details
import com.redento.domain.Kind
import com.redento.domain.MusicCollection
import com.redento.domain.Track
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private val pageState = Regex("""<script\b[^>]*\bid=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private fun Any?.field(key: String) = (this as? Map<*, *>)?.get(key)
private fun Any?.string(key: String) = field(key) as? String ?: ""

internal fun spotifyDetails(html: String, playlistId: String, moshi: Moshi): Details {
    val state = pageState.find(html)?.groupValues?.get(1)
        ?: error("O Spotify não exibiu as músicas. Confira se a playlist é pública.")
    val props = moshi.adapter(Any::class.java).fromJson(state)
        .field("props").field("pageProps")
    val entity = props.field("state").field("data").field("entity") ?: props.field("entity") ?: props.field("data").field("entity")
    require(entity.string("uri") == "spotify:playlist:$playlistId") { "Playlist do Spotify indisponível." }
    val cover = (entity.field("coverArt").field("sources") as? List<*>)?.firstOrNull().string("url")
        .takeIf { it.startsWith("https://") }.orEmpty()
    val rows = entity.field("trackList") as? List<*> ?: error("O Spotify não forneceu a lista de músicas.")
    val tracks = rows.mapNotNull { entry ->
        val row = entry.field("track") ?: entry
        val uri = row.string("uri")
        val title = row.string("title").ifBlank { row.string("name") }
        val artist = row.string("subtitle").ifBlank { entry.string("subtitle") }.ifBlank {
            (row.field("artists") as? List<*>)?.map { it.string("name") }?.filter(String::isNotBlank)?.joinToString(", ").orEmpty()
        }
        if (!uri.startsWith("spotify:track:") || !spotifyId.matches(uri.substringAfterLast(':')) ||
            title.isBlank() || artist.isBlank()) return@mapNotNull null
        Track(uri, title, artist, artist, "", "", cover, ((row.field("duration") as? Number)?.toLong()?.div(1000) ?: 0L).toInt())
    }.distinctBy { it.id }
    return Details(MusicCollection("spotify:$playlistId", Kind.PLAYLIST, entity.string("name").ifBlank { "Playlist do Spotify" }, cover), tracks)
}

@Singleton class SpotifyPlaylists @Inject constructor(private val moshi: Moshi) {
    private val http = OkHttpClient.Builder().followRedirects(false).callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun read(input: String): Details = runInterruptible(Dispatchers.IO) {
        val id = spotifyPlaylistId(input) ?: expand(requireNotNull(shortSpotifyLink(input)) { "Link do Spotify inválido." })
        val request = Request.Builder().url("https://open.spotify.com/embed/playlist/$id").build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { if (response.code == 429) "O Spotify limitou as consultas. Tente mais tarde."
                else "Não foi possível abrir a playlist do Spotify (HTTP ${response.code}). Confira se ela é pública." }
            spotifyDetails(requireNotNull(response.body).string(), id, moshi)
        }
    }

    private fun expand(link: String): String {
        var current = link
        repeat(4) {
            http.newCall(Request.Builder().url(current).build()).execute().use { response ->
                val location = response.header("Location")?.takeIf { response.isRedirect }
                    ?: error("Abra o link no Spotify e copie o endereço open.spotify.com da playlist.")
                val target = URI(current).resolve(location).toASCIIString()
                spotifyPlaylistId(target)?.let { return it }
                current = shortSpotifyLink(target) ?: error("Copie o link completo da playlist no Spotify.")
            }
        }
        error("Não foi possível expandir o link do Spotify.")
    }
}

private val words = Regex("[^\\p{L}\\p{N}]+")
private fun normalized(name: String) = words.replace(name.lowercase(java.util.Locale.ROOT), " ").trim()

internal fun spotifyRecording(source: Track, candidates: List<Track>): Track? {
    fun artists(value: String) = (value.split(Regex(",|;| & | feat[.]? ", RegexOption.IGNORE_CASE)) + value)
        .map(::normalized).filter(String::isNotBlank).toSet()
    val artists = artists(source.artist)
    val title = normalized(source.title.substringBefore(" (feat.", source.title))
    return candidates.filter { track ->
        val sameArtist = artists(track.artist).any { it in artists }
        val song = normalized(track.title.substringBefore(" (feat.", track.title))
        track.id.startsWith("yt:") && sameArtist && song == title &&
            (source.seconds <= 0 || track.seconds <= 0 || kotlin.math.abs(source.seconds - track.seconds) <= 15)
    }.minByOrNull { track ->
        if (source.seconds > 0 && track.seconds > 0) kotlin.math.abs(source.seconds - track.seconds) else Int.MAX_VALUE
    }
}
