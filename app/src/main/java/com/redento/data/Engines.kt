package com.redento.data

import androidx.core.content.edit
import android.content.Context
import com.redento.domain.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.stream.*
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import java.util.concurrent.TimeUnit



@Singleton class Engines @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("engines",0)
    private fun read(key: String) = Engine.entries.find { it.name == prefs.getString(key,null) } ?: Engine.AUTO
    val search = MutableStateFlow(read("search"))
    val audio = MutableStateFlow(read("audio").takeUnless { !it.audioSupported } ?: Engine.AUTO)
    val notice = MutableStateFlow("")
    val quality = MutableStateFlow(Quality.entries.find { it.name==prefs.getString("quality",null) } ?: Quality.BEST)
    val activity = MutableStateFlow(prefs.getString("history","").orEmpty())
    val sources = MutableStateFlow<Map<String,String>>(emptyMap())
    @Synchronized fun source(key:String, label:String) {
        sources.value = (sources.value.minus(key).entries.toList().takeLast(15).associate { it.toPair() } + (key to label))
    }
    fun server(mode:Engine)=prefs.getString(mode.name,"").orEmpty()
    internal fun bridgeToken(mode:Engine, origin:String): String? {
        if (!mode.bridge) return null
        val saved = prefs.getString("key-"+mode.name,null) ?: error("Configure a chave da ponte.")
        return BridgeKey.open(origin,saved)
    }
    internal val revision = MutableStateFlow(0)
    fun configure(mode:Engine, origin:String, token:String) {
        require(mode.server)
        val base = requireNotNull(serverOrigin(origin))
        prefs.commitChecked {
            putString(mode.name, base)
            if (mode.bridge) putString("key-" + mode.name, BridgeKey.seal(base, token))
        }
        revision.value++
    }
    fun quality(value:Quality) {
        prefs.edit { putString("quality",value.name) }
        quality.value=value
    }
    @Synchronized fun log(action:String, engine:Engine, ms:Long, ok:Boolean) {
        val row="$action · ${engine.label} · ${if(ok) "OK" else "falha"} · ${ms} ms"
        val text=(listOf(row)+activity.value.lines().filter(String::isNotEmpty)).take(12).joinToString("\n")
        prefs.edit { putString("history",text) }
        activity.value=text
    }
    fun choose(searching: Boolean, mode: Engine) {
        require(searching || mode.audioSupported)
        prefs.edit { putString(if (searching) "search" else "audio",mode.name) }
        notice.value = ""
        if (searching) search.value = mode else audio.value = mode
    }
}

internal object PipeCatalog {
    private val client = OkHttpClient.Builder().callTimeout(12,TimeUnit.SECONDS).build()
    private const val agent = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"
    init {
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response {
                val method = request.httpMethod()
                val payload = request.dataToSend() ?: if (method == "POST") byteArrayOf() else null
                val req = okhttp3.Request.Builder().url(request.url()).method(method,payload?.toRequestBody())
                req.header("User-Agent", agent)
                request.headers().forEach { (k,values) ->
                    req.removeHeader(k)
                    values.forEach { req.addHeader(k,it) }
                }
                return client.newCall(req.build()).execute().use {
                    Response(it.code,it.message,it.headers.toMultimap(),it.body.string(),it.request.url.toString())
                }
            }
        })
    }

    fun songs(query: String): List<Track> {
        val source = ServiceList.YouTube.getSearchExtractor(query,listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),"")
        source.fetchPage()
        return source.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { row ->
            val id = row.url.toHttpUrlOrNull()?.queryParameter("v")?.takeIf(videoKey::matches) ?: return@mapNotNull null
            val artist = row.uploaderName.orEmpty().removeSuffix(" - Topic")
            Track("yt:$id", row.name, artist, row.uploaderUrl.orEmpty().substringAfterLast('/').ifBlank { artist },
                "", "", row.thumbnails.lastOrNull()?.url ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",row.duration.toInt().coerceAtLeast(0))
        }.distinctBy { it.id }.take(20)
    }

    fun download(context: Context, id:String,file:java.io.File,progress:(Int)->Unit, original:Boolean) {
        val url=stream(id,Quality.BEST,m4a=!original).first
        val request=okhttp3.Request.Builder().url(url).header("User-Agent",agent).build()
        client.newBuilder().callTimeout(5,TimeUnit.MINUTES).build().newCall(request).execute().use { response ->
            check(response.code==200) { "HTTP ${response.code}" }
            val body=requireNotNull(response.body)
            val total=body.contentLength()
            check(total > 0) { "Tamanho do áudio indisponível." }
            context.ensureDownloadSpace(requireNotNull(file.parentFile), total, 8L * 1024 * 1024)
            val input=body.byteStream()
            var count=0L
            var last=-1
            file.outputStream().use { out ->
                val bytes=ByteArray(65536)
                while(true){
                    if(Thread.interrupted()) throw InterruptedException()
                    val n=input.read(bytes)
                    if(n<0) break

                    out.write(bytes,0,n)
                    count+=n
                    val percent=(count*99/total).toInt()
                    if(percent!=last){ progress(percent); last=percent }
                }
            }
            check(count==total)
            file.inputStream().use {
                val header=ByteArray(8)
                java.io.DataInputStream(it).readFully(header)
                if (original && header.take(4).map { it.toInt() and 255 } == listOf(26,69,223,163)) {
                    check(file.renameTo(java.io.File(file.parentFile,"audio.webm")))
                } else check(String(header,4,4,Charsets.US_ASCII)=="ftyp")
            }
        }
    }
    fun stream(id: String, quality:Quality, m4a:Boolean=false): Pair<String,Map<String,String>> {
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
        extractor.fetchPage()
        val url = extractor.audioStreams.orEmpty().filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
            it.content.startsWith("https://") && (!m4a || it.format?.suffix=="m4a") }.pickAudio(quality) { it.averageBitrate }?.content ?: error("Sem áudio direto")
        val probe = okhttp3.Request.Builder().url(url).header("Range","bytes=0-1").header("User-Agent",agent).build()
        client.newCall(probe).apply { timeout().timeout(4,TimeUnit.SECONDS) }.execute().use {
            if (!it.isSuccessful) throw java.io.IOException("HTTP ${it.code}")
        }
        return url to mapOf("User-Agent" to agent)
    }
}
