package com.redento.data

import com.redento.domain.Track
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.util.concurrent.TimeUnit

// WEB_REMIX follows the UTC version convention in ytmusicapi/helpers.py.
internal fun webMusicVersion(day: java.time.LocalDate) =
    "1." + day.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + ".01.00"

internal object NativeCatalog {
    private val http=OkHttpClient.Builder().callTimeout(6,TimeUnit.SECONDS).build()
    private fun read(request:Request, client:OkHttpClient=http)=body(client.newCall(request).execute())
    private fun body(response: Response) = response.use {
        if (!it.isSuccessful) throw java.io.IOException("HTTP ${it.code}")
        val bytes=requireNotNull(it.body).source().readByteArrayBounded()
        bytes.toString(Charsets.UTF_8)
    }
    private fun okio.BufferedSource.readByteArrayBounded():ByteArray {
        check(!request(4_194_305))
        return readByteArray()
    }
    private suspend fun searchText(request: Request, client: OkHttpClient = http): String =
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: java.io.IOException) =
                    continuation.resumeWith(Result.failure(e))
                override fun onResponse(call: Call, response: Response) =
                    continuation.resumeWith(runCatching { body(response) })
            })
        }
    private fun get(url: String) = read(getRequest(url))
    private fun getRequest(url:String)=Request.Builder().url(url).header("Accept","application/json").header("User-Agent","Re-play/2.2.7 (Android)").build()
    private fun JSONArray?.objects()=(0 until (this?.length()?:0)).mapNotNull { this?.optJSONObject(it) }
    private fun JSONObject.str(key:String)=opt(key) as? String ?: ""
    private fun music(method:String,payload:JSONObject) = JSONObject(read(musicRequest(method, payload)))
    private fun musicRequest(method:String,payload:JSONObject): Request {
        val client=JSONObject().put("clientName","WEB_REMIX").put("clientVersion",webMusicVersion(java.time.LocalDate.now(java.time.ZoneOffset.UTC))).put("hl","pt").put("gl","BR")
        payload.put("context",JSONObject().put("client",client))
        return Request.Builder().url("https://music.youtube.com/youtubei/v1/$method?prettyPrint=false")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
    }
    private fun song(id:String,title:String,artist:String,seconds:Int,album:String="",art:String=""):Track? {
        if(!videoKey.matches(id)||title.isBlank()) return null
        return Track("yt:$id",title,artist.removeSuffix(" - Topic"),artist,album,"",
            art.takeIf { it.startsWith("https://") }?:"https://i.ytimg.com/vi/$id/hqdefault.jpg",seconds.coerceAtLeast(0))
    }
    private val bridgeHttp = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    suspend fun songs(engine:Engine,base:String,query:String,token:String?=null):List<Track> {
        if(engine.server) {
            val piped=engine==Engine.PIPED
            val path=when {
                engine.bridge -> "/redento/search?engine="+engine.name
                piped -> "/search?filter=music_songs"
                else -> "/api/v1/search?type=video"
            }
            val url=(base+path).toHttpUrl()
                .newBuilder().addQueryParameter("q",query).build()
            val raw=if(engine.bridge) {
                require(serverOrigin(base)==base && url.isHttps && token!=null && bridgeKeyFormat.matches(token))
                searchText(Request.Builder().url(url).header("Authorization","Bearer $token").build(),bridgeHttp)
            } else searchText(getRequest(url.toString()))
            return (if(piped) JSONObject(raw).getJSONArray("items") else JSONArray(raw)).objects().mapNotNull {
                song(if(piped) it.str("url").substringAfter("v=").substringBefore('&') else it.str("videoId"),
                    it.str("title"),it.str(if(piped)"uploaderName" else "author"),it.optInt(if(piped)"duration" else "lengthSeconds"))
            }.distinctBy { it.id }.take(20)
        }
        val data=JSONObject(searchText(musicRequest("search",JSONObject().put("query",query).put("params","EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"))))
        val sections=data.getJSONObject("contents").getJSONObject("tabbedSearchResultsRenderer").getJSONArray("tabs")
            .getJSONObject(0).getJSONObject("tabRenderer").getJSONObject("content").getJSONObject("sectionListRenderer").getJSONArray("contents")
        return sections.objects().flatMap { it.optJSONObject("musicShelfRenderer")?.optJSONArray("contents").objects() }.mapNotNull {
            val row=it.optJSONObject("musicResponsiveListItemRenderer") ?: return@mapNotNull null
            val id=row.optJSONObject("playlistItemData")?.str("videoId").orEmpty()
            val columns=row.optJSONArray("flexColumns").objects().map { col ->
                col.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.optJSONArray("runs").objects()
            }
            val meta=columns.drop(1).flatten()
            fun credit(prefix:String)=meta.firstOrNull { r -> r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.str("browseId")?.startsWith(prefix)==true }?.str("text").orEmpty()
            val seconds=meta.lastOrNull()?.str("text")?.split(":")?.fold(0){ t,v -> t*60+(v.toIntOrNull()?:0) }?:0
            val cover=row.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails").objects().lastOrNull()?.str("url").orEmpty()
            song(id,columns.firstOrNull()?.firstOrNull()?.str("text").orEmpty(),credit("UC").ifBlank { meta.firstOrNull()?.str("text").orEmpty() },
                seconds,credit("MPRE"),cover)
        }.distinctBy { it.id }.take(20)
    }
    internal fun lyrics(source:VerseSource,track:Track):String {
        if(source==VerseSource.BETTER){
            val artist = com.redento.domain.primaryArtist(track.artist)
            for(strict in listOf(true,false)) {
                val url="https://lyrics-api.boidu.dev/getLyrics".toHttpUrl().newBuilder()
                    .addQueryParameter("a",if(strict) track.artist else artist).addQueryParameter("s",track.title)
                if(strict && track.seconds>0) url.addQueryParameter("d",track.seconds.toString())
                if(strict && track.album.isNotBlank()) url.addQueryParameter("al",track.album)
                val response=try { get(url.build().toString()) }
                    catch(e:java.io.IOException) { if(e.message=="HTTP 404") continue else throw e }
                val xml=JSONObject(response).str("ttml")
                if(xml.isNotBlank()) ttml(xml).takeIf { it.isNotBlank() }?.let { return it }
                if(track.album.isBlank() && track.seconds<=0 && artist==track.artist) break
            }
            return ""
        }
        val id=track.id.removePrefix("yt:")
        require(videoKey.matches(id))
        if(source==VerseSource.CAPTIONS || source==VerseSource.PT){
            val list=music("player",JSONObject().put("videoId",id)).getJSONObject("captions")
                .getJSONObject("playerCaptionsTracklistRenderer").optJSONArray("captionTracks").objects()
            val item=if(source==VerseSource.PT)
                list.firstOrNull { it.str("languageCode").startsWith("pt") }
                    ?: list.first { it.optBoolean("isTranslatable") }
                else list.firstOrNull { it.str("kind")!="asr" } ?: list.first()
            val url=item.getString("baseUrl").toHttpUrl()
            require(url.isHttps && (url.host=="youtube.com" || url.host.endsWith(".youtube.com")))
            val target=url.newBuilder().setQueryParameter("fmt","json3")
            if(source==VerseSource.PT && !item.str("languageCode").startsWith("pt")) target.setQueryParameter("tlang","pt")
            val data=JSONObject(get(target.build().toString()))
            return data.optJSONArray("events").objects().mapNotNull { event ->
                val line=event.optJSONArray("segs").objects().joinToString(""){ it.str("utf8") }.replace('\n',' ').trim()
                if(line.isBlank()) null else "[${stamp(event.getLong("tStartMs"))}]$line"
            }.joinToString("\n")
        }
        error("Fonte de letra incompatível.")
    }

    fun stream(engine:Engine,base:String,id:String,q:Quality):Pair<String,Map<String,String>> {
        require(videoKey.matches(id))
        val rows=when(engine){
            Engine.PIPED -> JSONObject(get("$base/streams/$id")).optJSONArray("audioStreams")
            Engine.INVIDIOUS -> JSONObject(get("$base/api/v1/videos/$id")).optJSONArray("adaptiveFormats")
            else -> music("player",JSONObject().put("videoId",id)).getJSONObject("streamingData").optJSONArray("adaptiveFormats")
        }
        val url=rows.objects().filter {
            (engine==Engine.PIPED || it.str("mimeType").ifBlank { it.str("type") }.startsWith("audio/")) &&
                it.str("url").startsWith("https://")
        }.pickAudio(q) { it.optInt("bitrate") / 1000 }?.str("url") ?: error("Sem áudio direto")
        http.newCall(Request.Builder().url(url).header("Range","bytes=0-1").build()).execute().use {
            if (!it.isSuccessful) throw java.io.IOException("HTTP ${it.code}")
            check(it.header("Content-Type").orEmpty().substringBefore('/') in setOf("audio","video","application"))
        }
        return url to emptyMap()
    }
}
