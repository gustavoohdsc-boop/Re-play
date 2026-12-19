package com.redento.data

import com.redento.domain.*
import java.io.File
import java.io.FilterInputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

internal data class Show(val name: String, val author: String, val feed: String, val art: String = "", val category: String = "")

internal object Podcasts {
    private val http = OkHttpClient.Builder().followSslRedirects(false)
        .readTimeout(25, TimeUnit.SECONDS).build()
    private val directory = http.newBuilder().callTimeout(30,TimeUnit.SECONDS).build()
    val picks = listOf(
        Show("Hipsters Ponto Tech", "Tecnologia", "https://www.hipsters.tech/feed/", category = "Tecnologia"),
        Show("NerdCast", "Cultura pop", "https://feeds.megaphone.fm/JNPD6227286900", category = "Cultura pop")
    )

    private suspend fun <T> fetch(url: String, client: OkHttpClient, block: (ResponseBody) -> T): T =
        withContext(Dispatchers.IO) {
            val call = client.newCall(Request.Builder().url(url).header("User-Agent", "Re-play/2.2.7 Android").build())
            suspendCancellableCoroutine { result ->
                result.invokeOnCancellation { call.cancel() }
                result.resumeWith(runCatching {
                    call.execute().use { response ->
                        check(response.code == 200) { "Fonte indisponível (HTTP ${response.code})." }
                        block(checkNotNull(response.body))
                    }
                })
            }
        }

    suspend fun search(query: String): List<Show> {
        if (query.isBlank()) return picks
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("media","podcast").addQueryParameter("entity","podcast")
            .addQueryParameter("country","br").addQueryParameter("limit","20")
            .addQueryParameter("term", query).build()
        return fetch(url.toString(), directory) { body ->
            val rows = JSONObject(body.string()).getJSONArray("results")
            (0 until rows.length()).mapNotNull { i ->
                val row = rows.getJSONObject(i)
                val feed = audioLink(row.optString("feedUrl")) ?: return@mapNotNull null
                Show(row.optString("collectionName"), row.optString("artistName"), feed,
                    audioLink(row.optString("artworkUrl600")).orEmpty(), row.optString("primaryGenreName"))
            }.distinctBy { it.feed }
        }
    }

    suspend fun episodes(show: Show) = fetch(show.feed, directory) { body ->
        val bounded = object : FilterInputStream(body.byteStream()) {
            var left = 16 * 1024 * 1024
            override fun read(): Int {
                check(left-- > 0) { "Feed muito grande." }
                return super.read()
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                check(left > 0) { "Feed muito grande." }
                return super.read(b, off, minOf(len,left)).also { if (it > 0) left -= it }
            }
        }
        readEpisodes(android.util.Xml.newPullParser(), bounded, show.name, show.art)
    }

    suspend fun download(track: Track, stage: File, progress: (Int) -> Unit) =
        fetch(track.episodeUrl(), http) { body ->
            val mime = body.contentType()
            check(mime == null || mime.type == "audio" || mime.subtype == "octet-stream") { "Resposta sem áudio." }
            val ext = when (mime?.subtype) {
                "mpeg", "mp3" -> "mp3"
                "mp4", "x-m4a" -> "m4a"
                "ogg" -> "ogg"
                "aac" -> "aac"
                else -> "bin"
            }
            val total = body.contentLength()
            val limit = minOf(android.os.StatFs(stage.absolutePath).availableBytes - 16L * 1024 * 1024, 1024L * 1024 * 1024)
            check(limit > 0 && total <= limit) { "Espaço insuficiente ou episódio acima de 1 GB." }
            var copied = 0L
            val input = body.byteStream()
            File(stage, "audio.$ext").outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    check(copied <= limit) { "Episódio grande demais." }
                    output.write(buffer, 0, count)
                    if (total > 0) progress((copied * 99 / total).toInt())
                }
            }
            check(copied > 0 && (total < 0 || copied == total)) { "Download incompleto." }
        }
}
