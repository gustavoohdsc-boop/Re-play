package com.redento.data

import androidx.core.content.edit
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.redento.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class ServerAccount(val address: String, val id: String, val user: String)
data class ServerPlaylist(val name: String, val ids: List<String>)
data class ServerJob(val title: String, val status: String, val message: String)

internal fun serverAddress(input: String): HttpUrl {
    val url = input.trim().toHttpUrl()
    val octets = url.host.split('.').map { part -> part.toIntOrNull()?.takeIf { it in 0..255 && it.toString() == part } }
    val local = octets.size == 4 && octets.all { it != null } &&
        (octets[0] == 10 || octets[0] == 192 && octets[1] == 168 || octets[0] == 172 && octets[1] in 16..31)
    require((url.isHttps || local) && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
        "Use HTTPS ou o IP privado do servidor na sua rede Wi-Fi."
    }
    return url.newBuilder().apply { if (!url.encodedPath.endsWith('/')) addPathSegment("") }.build()
}

internal fun serverTrackId(track: Track, server: String): String {
    val parts = track.id.split(':')
    require(parts.size == 3 && parts[0] == "downtify" && parts[1] == server && parts[2].matches(Regex("[A-Za-z0-9_-]+"))) {
        "Esta faixa pertence a outro servidor."
    }
    return parts[2]
}

private fun JSONArray.objects() = (0 until length()).mapNotNull(::optJSONObject)

@Singleton class Downtify @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).readTimeout(90, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("downtify", Context.MODE_PRIVATE)
    val account = MutableStateFlow(prefs.getString("address", null)?.let {
        ServerAccount(it, prefs.getString("id", "").orEmpty(), prefs.getString("user","").orEmpty())
    })
    private val keyAlias = "redento-downtify-device"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(keyAlias, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    private fun decrypt(): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(prefs.getString("token", ""), Base64.NO_WRAP)), Charsets.UTF_8)
    }
    private fun credential(a: ServerAccount): String = synchronized(this) {
        check(account.value == a) { "Conecte novamente o servidor Downtify." }
        decrypt()
    }
    private fun request(base: HttpUrl, path: String, params: Map<String,String>, body: JSONObject?, token: String?): Request {
        val url = requireNotNull(base.resolve(path)).newBuilder()
        params.forEach { (k,v) -> url.addQueryParameter(k,v) }
        return Request.Builder().url(url.build()).apply {
            if (token != null) header("Authorization", "Bearer $token")
            if (body != null) post(body.toString().toRequestBody("application/json".toMediaType()))
        }.build()
    }
    private fun read(base: HttpUrl, path: String, params: Map<String,String> = emptyMap(), body: JSONObject? = null,
                     a: ServerAccount? = null): String {
        val req = request(base, path, params, body, a?.let(::credential))
        http.newCall(req).execute().use { res ->
            if (res.code == 401 && a != null) synchronized(this) { if (account.value == a) disconnect() }
            check(res.isSuccessful) { when (res.code) {
                401 -> "Código expirado ou pareamento revogado. Gere um novo código."
                429 -> "Muitas solicitações. Aguarde antes de tentar novamente."
                403 -> "Esta conta não tem permissão para a ação."
                507 -> "A cota de armazenamento do servidor acabou."
                else -> "O servidor respondeu HTTP ${res.code}."
            } }
            return requireNotNull(res.body).string()
        }
    }
    private fun current() = checkNotNull(account.value) { "Pareie seu servidor no Perfil." }
    suspend fun pair(input: String, code: String) = withContext(Dispatchers.IO) {
        val base = serverAddress(input)
        val info = JSONObject(read(base, "api/server/info"))
        require(info.optString("product").equals("Downtify", true) && info.optInt("api_version") == 1) { "Servidor Downtify incompatível." }
        val data = JSONObject(read(base, "api/auth/pair", body = JSONObject().put("code", code.trim())
            .put("platform", "android").put("device_name", "Re-play · ${android.os.Build.MODEL}")))
        val id = info.getString("server_id")
        require(data.getJSONObject("server").getString("server_id") == id) { "A identidade do servidor mudou." }
        val a = ServerAccount(base.toString(), id, data.getJSONObject("user").getString("username"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(data.getString("token").toByteArray())
        synchronized(this@Downtify) {
            prefs.edit {
                putString("address", a.address)
                putString("id", id)
                putString("user", a.user)
                putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                putString("token", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            }
            account.value = a
        }
    }
    @Synchronized fun disconnect() { prefs.edit { clear() }; account.value = null }
    suspend fun library(): List<Track> = withContext(Dispatchers.IO) {
        val a = current()
        val json = JSONObject(read(serverAddress(a.address), "api/v1/library", mapOf("since" to "0"), a = a))
        json.getJSONArray("tracks").objects().map { row ->
            val id = "downtify:${a.id}:${row.getString("id")}"
            Track(id, row.getString("title"), row.optString("artist"), row.optString("artist_id"), row.optString("album"),
                row.optString("album_id"), if (row.optBoolean("has_cover")) id else "", row.optInt("duration"), genre = row.optString("genre"))
        }
    }
    suspend fun playlists(): List<ServerPlaylist> = withContext(Dispatchers.IO) {
        val a = current()
        JSONArray(read(serverAddress(a.address), "api/v1/playlists", a = a)).objects().map { row ->
            val ids = row.optJSONArray("track_ids") ?: JSONArray()
            ServerPlaylist(row.getString("name"), (0 until ids.length()).map { "downtify:${a.id}:${ids.getString(it)}" })
        }
    }
    suspend fun jobs(): List<ServerJob> = withContext(Dispatchers.IO) {
        val a = current()
        JSONArray(read(serverAddress(a.address), "api/queue", a = a)).objects().map {
            ServerJob(it.optJSONObject("song")?.optString("name").orEmpty(), it.optString("status"), it.optString("message"))
        }
    }
    suspend fun spotifyPlaylist(id: String): Details = withContext(Dispatchers.IO) {
        require(spotifyId.matches(id))
        val a = current()
        val result = JSONObject(read(serverAddress(a.address), "api/url/resolve",
            mapOf("url" to "https://open.spotify.com/playlist/$id"), a = a))
        require(result.optString("kind") == "playlist") { "O servidor não encontrou a playlist." }
        val tracks = result.getJSONArray("tracks").objects().mapNotNull { row ->
            val song = row.optString("song_id").takeIf(spotifyId::matches) ?: return@mapNotNull null
            val artist = row.optString("artist")
            val title = row.optString("name")
            if (artist.isBlank() || title.isBlank()) return@mapNotNull null
            Track("spotify:track:$song", title, artist, artist, row.optString("album_name"), "",
                row.optString("cover_url"), row.optInt("duration"))
        }.distinctBy { it.id }
        Details(MusicCollection("spotify:$id", Kind.PLAYLIST, result.optString("name").ifBlank { "Playlist do Spotify" },
            result.optString("cover_url")), tracks)
    }

    suspend fun submit(link: String): Int = withContext(Dispatchers.IO) {
        val a = current()
        val base = serverAddress(a.address)
        val resolved = JSONObject(read(base, "api/url/resolve", mapOf("url" to link.trim()), a = a))
        val songs = resolved.getJSONArray("tracks")
        require(songs.length() > 0) { "O link precisa conter faixas, um álbum ou uma playlist." }
        val data = JSONObject().put("songs", songs).put("skip_if_in_library", true)
        if (resolved.optString("kind") == "playlist") data.put("playlist_url", link.trim()).put("generate_m3u", true)
        JSONObject(read(base, "api/download/batch", body = data, a = a)).getInt("count")
    }
    private fun path(t: Track, a: ServerAccount, action: String) = "api/v1/tracks/${serverTrackId(t,a.id)}/$action"
    fun stream(t: Track): String {
        val a = current()
        val base = serverAddress(a.address)
        val item = JSONObject().put("path", "/" + path(t,a,"stream"))
        val data = JSONObject().put("items", JSONArray().put(item)).put("ttl", 3600)
        val signed = JSONObject(read(base, "api/v1/sign", body = data, a = a)).getJSONArray("urls").getString(0)
        require(signed.startsWith("/api/v1/tracks/")) { "Link de reprodução inválido." }
        return requireNotNull(base.resolve(signed.removePrefix("/"))).toString()
    }
    suspend fun lyrics(t: Track): Lyrics? = withContext(Dispatchers.IO) {
        val a = current()
        val json = JSONObject(read(serverAddress(a.address), path(t,a,"lyrics"), a = a))
        val text = json.optString("synced").ifBlank { json.optString("plain") }
        text.takeIf(String::isNotBlank)?.let { Lyrics(it, parseLyrics(it)) }
    }
    suspend fun cover(id: String): File? = withContext(Dispatchers.IO) {
        val a = current()
        val parts = id.split(':')
        if (parts.size != 3 || parts[1] != a.id || !parts[2].matches(Regex("[A-Za-z0-9_-]+"))) return@withContext null
        val dir = File(context.cacheDir, "downtify-art").apply { mkdirs() }
        val file = File(dir, java.util.UUID.nameUUIDFromBytes(id.toByteArray()).toString())
        if (!file.isFile) {
            val req = request(serverAddress(a.address), "api/v1/tracks/${parts[2]}/cover", mapOf("size" to "600"), null, credential(a))
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                val tmp = File.createTempFile("cover", ".tmp", dir)
                try { tmp.outputStream().use { requireNotNull(r.body).byteStream().copyTo(it) }; tmp.renameTo(file) } finally { tmp.delete() }
            }
        }
        file
    }
    fun download(t: Track, stage: File, progress: (Int) -> Unit) {
        val a = current()
        val req = request(serverAddress(a.address), path(t,a,"stream"), mapOf("download" to "true"), null, credential(a))
        http.newCall(req).execute().use { res ->
            check(res.isSuccessful) { "Falha ao baixar do servidor (HTTP ${res.code})." }
            val body = requireNotNull(res.body)
            val ext = when (body.contentType()?.subtype) {
                "flac", "x-flac" -> "flac"; "mpeg" -> "mp3"; "ogg", "opus" -> "ogg"; "mp4", "x-m4a" -> "m4a"
                "wav", "x-wav" -> "wav"; "webm" -> "webm"; else -> "bin"
            }
            val length = body.contentLength()
            if (length >= 0) context.ensureDownloadSpace(stage, length, 8L * 1024 * 1024)
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            File(stage, "audio.$ext").outputStream().use { out ->
                val input = body.byteStream()
                while (true) {
                    if (Thread.interrupted()) throw InterruptedException()
                    val n = input.read(buffer)
                    if (n == -1) break
                    out.write(buffer,0,n); bytes += n
                    if (length > 0) progress((bytes * 100 / length).toInt().coerceIn(0,99))
                }
            }
            check(bytes > 0 && (length < 0 || bytes == length)) { "Transferência incompleta." }
        }
    }
}
