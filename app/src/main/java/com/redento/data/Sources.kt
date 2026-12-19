package com.redento.data

import androidx.core.content.edit
import androidx.core.net.toUri
import android.content.Context
import android.net.Uri
import com.redento.domain.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import java.util.concurrent.locks.ReentrantReadWriteLock
import javax.inject.Inject
import javax.inject.Singleton

private fun JSONObject.field(name: String) = opt(name) as? String ?: ""
private fun JSONObject.rows(name: String): List<JSONObject> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull(array::optJSONObject)
}
private fun JSONObject.art() = field("thumbnail").ifEmpty { rows("thumbnails").lastOrNull()?.field("url").orEmpty() }
internal val videoKey = Regex("[A-Za-z0-9_-]{11}")
private val collectionKey = Regex("[A-Za-z0-9_-]{10,128}")

@Singleton class CommunityCatalog @Inject constructor(@param:ApplicationContext private val context: Context, private val database: MusicDb, val engines: Engines) : Catalog {
    internal val batchTurns = ExtractorTurns()
    private val extractorLock = ReentrantReadWriteLock(true)
    private val pluginDirectory by lazy {
        val root = File(context.codeCacheDir, "redento-plugins")
        val script = File(root, "music/yt_dlp_plugins/extractor/redento_music.py")
        script.parentFile?.mkdirs()
        context.assets.open("redento_music.py").use { input -> script.outputStream().use { input.copyTo(it) } }
        root
    }

    private val musicDependencies by lazy {
        val directory = File(pluginDirectory,"music/python")
        context.assets.open("ytmusicapi.zip").use { input ->
            java.util.zip.ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val file = File(directory,entry.name)
                    require(file.canonicalPath.startsWith(directory.canonicalPath + File.separator))
                    file.parentFile?.mkdirs()
                    file.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        directory
    }

    internal suspend fun execute(request: YoutubeDLRequest, progress: ((Float, Long, String) -> Unit)? = null, playback:Boolean=false): String = runInterruptible(Dispatchers.IO) {
        YoutubeDL.init(context)
        request.addOption("--socket-timeout", if(playback) 6 else 15).addOption("--retries", if(playback) 1 else 2)
        request.addOption("--plugin-dirs", pluginDirectory.absolutePath)
        extractorLock.read { YoutubeDL.execute(request, UUID.randomUUID().toString(), callback = progress).out }
    }

    suspend fun updateExtractor() = batchTurns.run { updateBetweenDownloads() }

    private suspend fun updateBetweenDownloads() = runInterruptible(Dispatchers.IO) {
        YoutubeDL.init(context)
        whenExtractorAvailable(extractorLock) {
            val active = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")
            withExtractorBackup(active) {
                val preferences = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
                try {
                    YoutubeDL.updateYoutubeDL(context)
                    val version = YoutubeDL.execute(YoutubeDLRequest("--version")).out.trim()
                    check(version.matches(Regex("""\d{4}\.\d{1,2}\.\d{1,2}.*"""))) { "Extrator atualizado inválido." }
                    val probe = YoutubeDLRequest("redento:smoke").addOption("--plugin-dirs", pluginDirectory.absolutePath)
                        .addOption("--flat-playlist").addOption("--dump-single-json")
                    val row = JSONObject(YoutubeDL.execute(probe).out).rows("entries").singleOrNull()
                    check(row?.field("artist") == "Probe Artist" && row.field("album") == "Probe Album" && row.optInt("duration") == 123) {
                        "A atualização perdeu os créditos musicais. O extrator anterior foi restaurado."
                    }
                } catch (e: Exception) {
                    // The upstream updater compares this tag before attempting a download.
                    preferences.edit { remove("dlpVersion").remove("dlpVersionName") }
                    throw e
                }
            }
        }
    }

    private val listings = File(context.cacheDir, "catalog")
    fun clearCache() { listings.deleteRecursively(); streams.evictAll(); StreamCache.clear() }

    private suspend fun listing(url: String, full: Boolean = false): JSONObject = kotlinx.coroutines.withContext(Dispatchers.IO) {
        listings.mkdirs()
        val cached = File(listings, UUID.nameUUIDFromBytes((if (full) "full:$url" else url).toByteArray()).toString())
        val previous = runCatching { JSONObject(cached.readText()) }.getOrNull()
        if (previous != null && System.currentTimeMillis() - cached.lastModified() < 900_000) return@withContext previous
        val request = YoutubeDLRequest(url).addOption("--flat-playlist").addOption("--dump-single-json")
            .addOption("--skip-download")
        if (!full) request.addOption("--playlist-end", 40)
        try {
            val raw = execute(request)
            val result = JSONObject(raw)
            val temp = File.createTempFile("pending-", ".json", listings)
            try { temp.writeText(raw); temp.renameTo(cached) } finally { temp.delete() }
            result
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { previous ?: throw e }
    }

    private fun track(row: JSONObject, parent: MusicCollection? = null): Track? {
        val id = row.field("id").takeIf(videoKey::matches) ?: return null
        val artist = row.field("artist").ifEmpty { row.field("channel") }.ifEmpty { row.field("uploader") }
        val displayArtist = artist.removeSuffix(" - Topic").removeSuffix("VEVO").ifBlank { artist }
        val album = parent?.takeIf { it.kind == Kind.ALBUM }
        return Track("yt:$id", row.field("title"), displayArtist, row.field("channel_id").ifEmpty { displayArtist },
            album?.name ?: row.field("album"), album?.id ?: row.field("album_id"), row.art().ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }, row.optInt("duration"),
            genre = musicGenre(row.field("genre").ifBlank { row.optJSONArray("genres")?.optString(0).orEmpty() }))
    }

    private fun collectionSearch(query: String, kind: Kind) = "https://www.youtube.com/results".toUri().buildUpon()
        .appendQueryParameter("search_query", query).appendQueryParameter("sp", if (kind == Kind.ARTIST) "EgIQAg==" else "EgIQAw==").build().toString()

    suspend fun artists(query:String, related:Boolean):List<MusicCollection> {
        kotlinx.coroutines.withContext(Dispatchers.IO) { musicDependencies }
        val mode = if (related) "similar" else "artists"
        return listing("redento:$mode:" + Uri.encode(query)).rows("entries").mapNotNull { row ->
            val id = row.field("id")
            if (id.startsWith("UC") && collectionKey.matches(id) && row.field("title").isNotBlank())
                MusicCollection(id,Kind.ARTIST,row.field("title"),row.art()) else null
        }.distinctBy { it.id }
    }

    override suspend fun search(query: String, kind: Kind): Results {
        if (kind == Kind.ARTIST) {
            val hits = try { artists(query,false) }
                catch (e:kotlinx.coroutines.CancellationException) { throw e }
                catch (_:Exception) { emptyList() }
            if (hits.isNotEmpty()) return Results(collections=hits)
        }
        if (kind != Kind.TRACK) {
            val phrase = if (kind == Kind.ALBUM) "$query album" else query
            val rows = listing(collectionSearch(phrase, kind)).rows("entries")
            return Results(collections = rows.filter { collectionKey.matches(it.field("id")) && (if (kind == Kind.ARTIST) it.field("id").startsWith("UC") else supportedPlaylist(it.field("id"))) }.map {
                MusicCollection(it.field("id"), kind, it.field("title"), it.art(), it.field("channel"))
            })
        }
        return routed(engines.search.value,true) { engine ->
            val songs = when(engine) {
                Engine.DLP -> dlpSongs(query)
                Engine.PIPE -> runInterruptible(Dispatchers.IO) { PipeCatalog.songs(query) }
                Engine.MUSIC -> {
                    kotlinx.coroutines.withContext(Dispatchers.IO) { musicDependencies }
                    val response = listing("redento:ytmusicapi:" + Uri.encode(query))
                    response.getJSONArray("entries")
                    response.rows("entries").mapNotNull { track(it) }
                }
                else -> kotlinx.coroutines.withContext(Dispatchers.IO) { val base = engines.server(engine)
                    NativeCatalog.songs(engine,base,query,engines.bridgeToken(engine,base)) }
            }
            Results(tracks=songs)
        }
    }

    private val health=RouteHealth()
    private suspend fun <T> routed(mode:Engine,searching:Boolean,failed:Engine?=null,block:suspend (Engine)->T):T {
        val action=if(searching) "Busca" else "Áudio"
        return routeRequest(health,mode,searching,failed,action,android.os.SystemClock::elapsedRealtime,
            engines::log, { engine ->
                engines.notice.value=if(mode!=Engine.AUTO && mode!=engine) "$action por ${engine.label} como reserva." else ""
            },block)
    }

    private suspend fun dlpSongs(query:String):List<Track> {
        val url = "https://music.youtube.com/search".toUri().buildUpon().appendQueryParameter("q", query).fragment("songs").build()
        val tracks = try {
            val response = listing(url.toString())
            if (response.getJSONArray("entries").length() == 0) return emptyList()
            response.rows("entries").mapNotNull { track(it) }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { emptyList() }
        if (tracks.none { it.artist.isNotBlank() }) {
            return listing("ytsearch20:$query música").rows("entries").mapNotNull { track(it) }
        }
        return tracks
    }

    override suspend fun detail(kind: Kind, id: String): Details {
        require(collectionKey.matches(id) && !id.all(Char::isDigit)) { "Coleção da versão anterior. Busque o nome novamente." }
        val url = if (kind == Kind.ARTIST) "https://www.youtube.com/channel/$id/videos"
            else if (kind == Kind.ALBUM && id.startsWith("MPRE")) "https://music.youtube.com/browse/$id"
            else "https://www.youtube.com/playlist?list=$id"
        val json = listing(url, full = kind != Kind.ARTIST && !id.startsWith("RD"))
        val item = MusicCollection(id, kind, json.field("title"), json.art())
        return Details(item, json.rows("entries").mapNotNull { track(it, item) })
    }
    suspend fun fullPlaylist(id: String): Details {
        require(supportedPlaylist(id)) { "Link de playlist inválido." }
        val json = JSONObject(execute(YoutubeDLRequest("https://www.youtube.com/playlist?list=$id")
            .addOption("--flat-playlist").addOption("--dump-single-json").addOption("--skip-download")))
        return Details(MusicCollection(id, Kind.PLAYLIST, json.field("title"), json.art()),
            json.rows("entries").mapNotNull { track(it) }.distinctBy { it.id })
    }
    suspend fun radio(seed: Track): List<Track> {
        val id = seed.id.removePrefix("yt:")
        require(seed.id.startsWith("yt:") && videoKey.matches(id)) { "A rádio precisa de uma faixa do YouTube." }
        return listing("https://www.youtube.com/watch?v=$id&list=RD$id").rows("entries")
            .mapNotNull { track(it) }.distinctBy { it.id }.filterNot { it.id == seed.id }
    }
    private val credits = android.util.LruCache<String, Track>(32)
    internal fun mergeMetadata(base: Track, row: JSONObject): Track {
        val richer = track(row) ?: return base
        return base.copy(artist = row.field("artist").ifBlank { base.artist.ifBlank { richer.artist } },
            artistId = base.artistId.ifBlank { richer.artistId }, album = richer.album.ifBlank { base.album },
            albumId = richer.albumId.ifBlank { base.albumId }, genre = richer.genre.ifBlank { base.genre },
            seconds = richer.seconds.takeIf { it > 0 } ?: base.seconds)
    }
    internal fun recordingCredits(base: Track): Track {
        val richer = credits.get(base.id) ?: return base
        return base.copy(artist = base.artist.ifBlank { richer.artist }, artistId = base.artistId.ifBlank { richer.artistId },
            album = base.album.ifBlank { richer.album }, albumId = base.albumId.ifBlank { richer.albumId },
            genre = base.genre.ifBlank { richer.genre })
    }
    private val resolutionLocks = KeyedLocks()
    private data class Stream(val key: String, val engine:Engine, val time: Long, val url: String, val headers: Map<String, String>)
    private val streams = android.util.LruCache<String, Stream>(12)
    private val used=android.util.LruCache<String,Stream>(16)
    private val retry=android.util.LruCache<String,Engine>(16)
    internal fun activeEngine(song: Track): Engine? = used.get(song.id)?.engine

    internal fun rejectStream(song: Track, retryOnce: Boolean): Boolean {
        val failed = used.remove(song.id) ?: return false
        synchronized(streams) {
            if (streams.get(failed.key) === failed) streams.remove(failed.key)
        }
        health.result(false, failed.engine, false, android.os.SystemClock.elapsedRealtime())
        engines.log("Leitura", failed.engine, 0, false)
        if (retryOnce) retry.put(song.id, failed.engine)
        return retryOnce
    }
    private val preparing = SharedResolution<Stream>(
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    )

    suspend fun stream(song: Track, opening:Boolean=false): Pair<String, Map<String, String>> {
        if (song.isEpisode) {
            engines.source(song.id, "Podcast · RSS")
            return song.episodeUrl() to emptyMap()
        }
        val mode = engines.audio.value
        val quality = engines.quality.value
        val base = engines.server(mode)
        val failed = if (opening) retry.remove(song.id) else null
        val stream = preparing.resolve("$mode:$base:$quality:${song.id}:$failed") {
            val id = videoId(song)
            val key = "$mode:$base:$quality:$id"
            resolutionLocks.withKey(id) {
                streams.get(key)?.takeIf { it.engine != failed && android.os.SystemClock.elapsedRealtime()-it.time < 10*60_000 }
                    ?: routed(mode,false,failed) { engine ->
                        val (uri,headers) = when(engine) {
                            Engine.PIPE -> runInterruptible(Dispatchers.IO) { PipeCatalog.stream(id,quality) }
                            Engine.DLP -> dlpAudio(id,quality)
                            else -> runInterruptible(Dispatchers.IO) { NativeCatalog.stream(engine,base,id,quality) }
                        }
                        Stream(key,engine,android.os.SystemClock.elapsedRealtime(),uri,headers)
                    }.also { streams.put(key,it) }
            }
        }
        if (opening) {
            used.put(song.id,stream)
            engines.source(song.id,stream.engine.label+" · "+quality.label)
        }
        return stream.url to stream.headers
    }
    private suspend fun dlpAudio(id:String, quality:Quality):Pair<String,Map<String,String>> {
        val json = JSONObject(execute(YoutubeDLRequest("https://www.youtube.com/watch?v=$id")
            // Playback only accepts direct HTTPS streams. HLS manifests and translated subtitles cannot be selected.
            .addOption("--no-playlist").addOption("--simulate")
            .addOption("--extractor-args", "youtube:skip=hls,translated_subs")
            .addOption("--print", "%(.{id,title,url,http_headers,artist,channel,uploader,channel_id,album,album_id,genre,genres,duration})j")
            .addOption("-f", "bestaudio[protocol=https][abr<=${quality.limit}]/bestaudio[protocol=https]/best[protocol=https][acodec!=none]"), playback=true))
        val url = json.field("url")
        require(url.startsWith("https://")) { "Áudio indisponível." }
        val headers = json.optJSONObject("http_headers")?.let { h -> h.keys().asSequence().associateWith(h::getString) }.orEmpty()
        track(json)?.let { credits.put(it.id, it) }

        return url to headers
    }

    override suspend fun releases() = listing("redento:releases").rows("entries").distinctBy { it.field("id") }.take(12).map {
        MusicCollection(it.field("id"), Kind.ALBUM, it.field("title"), it.art())
    }
    override suspend fun mixes() = styles.map {
        MusicCollection(it, Kind.PLAYLIST, it, "", "Mix por gênero")
    }
    override suspend fun mix(id: String) = Details(MusicCollection(id, Kind.PLAYLIST, id, ""),
        search("$id música hits", Kind.TRACK).tracks)

    internal suspend fun musicLyrics(id:String):String {
        require(videoKey.matches(id))
        kotlinx.coroutines.withContext(Dispatchers.IO) { musicDependencies }
        return listing("redento:lyrics:$id").field("description")
    }

    suspend fun videoId(track: Track): String {
        val id = track.id.removePrefix("yt:")
        if (track.id.startsWith("yt:") && videoKey.matches(id)) return id
        if (track.id.startsWith("spotify:track:")) {
            return resolutionLocks.withKey(track.id) {
                val dao = database.dao()
                dao.video(listOf(track.id))?.id?.takeIf(videoKey::matches)?.let { return@withKey it }
                val candidates = search("${track.artist} ${track.title}", Kind.TRACK).tracks
                val matched = spotifyRecording(track, candidates)
                    ?: error("Gravação de ${track.artist} não encontrada no YouTube Music.")
                val video = matched.id.removePrefix("yt:")
                dao.videos(listOf(Video(track.id, video, "found")))
                video
            }
        }
        val matches = search("${track.artist} ${track.title}", Kind.TRACK).tracks
        return matches.firstOrNull()?.id?.removePrefix("yt:") ?: error("Faixa não encontrada.")
    }
}

@Module @InstallIn(SingletonComponent::class)
object Sources {
    @Provides @Singleton fun moshi(): Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    @Provides @Singleton fun database(@ApplicationContext context: Context) =
        androidx.room.Room.databaseBuilder(context, MusicDb::class.java, "redento.db").build()
}
