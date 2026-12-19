package com.redento.data

import com.redento.domain.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

internal fun recentLyricMiss(saved: Long, now: Long) = now - saved in 0 until TimeUnit.DAYS.toMillis(3)

internal data class LyricResult(
    val trackName: String = "", val artistName: String = "", val albumName: String? = null,
    val duration: Double? = null, val syncedLyrics: String? = null, val plainLyrics: String? = null
) {
    fun words(): Lyrics? {
        val synced = syncedLyrics?.takeIf(String::isNotBlank)
        val lines = synced?.let(::parseLyrics).orEmpty()
        if (synced != null && lines.any { it.text.isNotBlank() } &&
            (duration == null || lines.last().ms <= duration * 1000 + 1500)) return Lyrics(synced,lines)
        val plain = plainLyrics?.takeIf(String::isNotBlank) ?: synced ?: return null
        return Lyrics(plain, emptyList())
    }
}

@Singleton class Lrclib @Inject constructor(moshi: Moshi) : LyricsSource {
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
    // The exact endpoint can block while external providers are queried.
    // Leave time for the synchronized search fallback.
    private val exactClient = client.newBuilder().callTimeout(3, TimeUnit.SECONDS).build()
    private val single = moshi.adapter(LyricResult::class.java)
    private val results = moshi.adapter<List<LyricResult>>(Types.newParameterizedType(List::class.java, LyricResult::class.java))

    private fun request(url: HttpUrl): String? = (if (url.encodedPath == "/api/get") exactClient else client).newCall(Request.Builder().url(url)
        .header("User-Agent", "Re-play (Android)").build()).execute().use { response ->
        if (response.code == 404) return@use null
        if (!response.isSuccessful) throw java.io.IOException("LRCLIB indisponível (HTTP ${response.code}).")
        requireNotNull(response.body).string()
    }

    override suspend fun lyrics(track: Track): Lyrics? = runInterruptible(Dispatchers.IO) { lookup(track, ::request) }

    internal suspend fun find(query:String):List<LyricResult> = runInterruptible(Dispatchers.IO) {
        val url="https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("q",query.trim()).build()
        request(url)?.let(results::fromJson).orEmpty().filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            .sortedByDescending { !it.syncedLyrics.isNullOrBlank() }.take(18)
    }

    internal fun lookup(original: Track, fetch: (HttpUrl) -> String?): Lyrics? {
        val track=lyricQuery(original)
        val credit = track.artist.trim()
        if (credit.isEmpty() || track.title.isBlank()) return null
        val primary = credit.split(Regex("""(?i);|\s+(?:feat\.?|ft\.?|&|x|×)\s+"""),limit=2).first().trim()
        var plain:Lyrics?=null
        var failed: Exception? = null
        fun <T> read(block: () -> T?): T? = try {
            if (Thread.currentThread().isInterrupted) throw kotlinx.coroutines.CancellationException()
            block()
        }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: java.io.IOException) { failed=e; null }
            catch (e: com.squareup.moshi.JsonDataException) { failed=e; null }
            catch (e: IllegalStateException) { failed=e; null }
        fun valid(row: LyricResult): Lyrics? = row.words()?.takeIf {
            track.seconds <= 0 || (it.lines.lastOrNull()?.ms ?: 0L) <= track.seconds * 1000L + 1500
        }
        for (artist in listOf(credit, primary).filter(String::isNotBlank).distinct()) {
            fun url(path: String) = "https://lrclib.net/api/$path".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", track.title).addQueryParameter("artist_name", artist)
            fun matches(row: LyricResult) = lyricMatch(row,track,artist)
            if (track.seconds > 0 && track.album.isNotBlank()) {
                val exact = url("get").addQueryParameter("duration", track.seconds.toString())
                    .addQueryParameter("album_name", track.album).build()
                read { fetch(exact)?.let(single::fromJson) }?.takeIf(::matches)?.let(::valid)?.let { if(it.lines.isNotEmpty()) return it else plain=it }
            }
            val rows = read { fetch(url("search").build())?.let(results::fromJson) }.orEmpty()
            rows.filter(::matches).sortedWith(compareByDescending<LyricResult> { !it.syncedLyrics.isNullOrBlank() }
                .thenByDescending { track.album.equals(it.albumName, true) }
                .thenBy { abs((it.duration ?: 0.0)-track.seconds) }).forEach { row ->
                    val lyric = valid(row) ?: return@forEach
                    if (lyric.lines.isNotEmpty()) return lyric
                    if (plain == null) plain = lyric
                }
        }
        if (plain == null) failed?.let { throw it }
        return plain
    }
}
