package com.redento.data

import com.redento.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

private fun JSONObject.bestCover() = listOf("maxres","standard","high","medium","default")
    .firstNotNullOfOrNull { optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank) }.orEmpty()

@Singleton class AccountPlaylists @Inject constructor() {
    private val client = OkHttpClient()
    private suspend fun pages(token: String, resource: String, params: Map<String,String>) = withContext(Dispatchers.IO) {
        val rows = mutableListOf<JSONObject>()
        var next = ""
        val seen = mutableSetOf<String>()
        do {
            val url = "https://www.googleapis.com/youtube/v3/$resource".toHttpUrl().newBuilder()
                .addQueryParameter("part", if (resource=="videos") "contentDetails" else "snippet")
            if (resource!="videos") url.addQueryParameter("maxResults", "50")
            params.forEach { (k,v) -> url.addQueryParameter(k,v) }
            if (next.isNotEmpty()) url.addQueryParameter("pageToken", next)
            client.newCall(Request.Builder().url(url.build()).header("Authorization", "Bearer $token").build()).execute().use {
                check(it.isSuccessful) { when(it.code) {
                    401 -> "A autorização expirou. Conecte sua conta novamente."
                    403 -> "O Google recusou a consulta. Verifique a permissão e a configuração da YouTube Data API."
                    else -> "Falha ao ler as playlists (HTTP ${it.code})."
                } }
                val json = JSONObject(requireNotNull(it.body).string())
                val items = json.optJSONArray("items")
                if (items != null) for (i in 0 until items.length()) rows.add(items.getJSONObject(i))
                next = json.optString("nextPageToken")
            }
        } while (next.isNotBlank() && seen.add(next))
        rows
    }
    suspend fun lists(token: String) = pages(token, "playlists", mapOf("mine" to "true")).map {
        val s = it.getJSONObject("snippet")
        MusicCollection(it.getString("id"), Kind.PLAYLIST, s.getString("title"),
            s.optJSONObject("thumbnails")?.bestCover().orEmpty())
    }
    suspend fun tracks(token: String, list: MusicCollection) = pages(token, "playlistItems", mapOf("playlistId" to list.id)).mapNotNull {
        val s = it.getJSONObject("snippet")
        val id = s.optJSONObject("resourceId")?.optString("videoId")?.takeIf(videoKey::matches) ?: return@mapNotNull null
        val title = s.optString("title")
        val thumbnails = s.optJSONObject("thumbnails")
        if (thumbnails == null || thumbnails.length() == 0 || title in listOf("Deleted video","Private video")) return@mapNotNull null
        Track("yt:$id", title, s.optString("videoOwnerChannelTitle").removeSuffix(" - Topic"),
            s.optString("videoOwnerChannelId"), "", "", thumbnails.bestCover())
    }.distinctBy { it.id }.let { tracks ->
        val durations = mutableMapOf<String,Int>()
        for (batch in tracks.chunked(50)) {
            val ids = batch.joinToString(",") { it.id.removePrefix("yt:") }
            val rows = try { pages(token,"videos",mapOf("id" to ids)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { break } // Duration is optional. Keep the authenticated list.
            for (row in rows) {
                val iso = row.optJSONObject("contentDetails")?.optString("duration") ?: continue
                val seconds = runCatching { java.time.Duration.parse(iso).seconds }.getOrNull() ?: continue
                if (seconds in 1..Int.MAX_VALUE.toLong()) durations["yt:"+row.optString("id")] = seconds.toInt()
            }
        }
        tracks.map { song -> durations[song.id]?.let { song.copy(seconds=it) } ?: song }
    }
}
