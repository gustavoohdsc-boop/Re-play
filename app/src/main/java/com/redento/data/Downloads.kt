package com.redento.data

import android.content.Context
import android.net.Uri
import androidx.work.*
import com.redento.domain.*
import com.squareup.moshi.Moshi
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton class AudioLibrary @Inject constructor(
    @param:ApplicationContext private val context: Context, moshi: Moshi, private val catalog: CommunityCatalog, private val remote: Downtify, private val settings: Settings, private val lrclib: Lrclib, private val queue: DownloadQueue
) {
    private val adapter = moshi.adapter(Track::class.java)
    private val root = File(context.filesDir, "audio")
    private fun key(track: Track) = UUID.nameUUIDFromBytes(track.id.toByteArray()).toString()
    private val audioExtensions = setOf("m4a", "mp4", "webm", "mkv", "mka", "opus", "ogg", "mp3", "flac", "wav", "aac", "bin")
    private fun audioFile(dir: File) = dir.listFiles()?.firstOrNull {
        it.nameWithoutExtension == "audio" && it.extension in audioExtensions && it.isFile && completeAudioFile(it)
    }
    private val index = MutableStateFlow(OfflineIndex(emptyList()))
    val offlineIndex = index.asStateFlow()
    fun local(track: Track): File? = audioFile(File(root, key(track))) ?:
        index.value.match(track)?.takeIf { it.id != track.id }?.let { audioFile(File(root, key(it))) }

    fun indexed(track: Track) = track in index.value
    private var initialized = false
    private suspend fun loadIndex() = libraryLock.withLock {
        if (!initialized) {
            val saved = publishedDirectories(root).asSequence()
                .filter { audioFile(it) != null }.mapNotNull(::metadata).toList()
            index.value = OfflineIndex(saved)
            initialized = true
        }
    }
    val offlineTracks = index.onStart { loadIndex() }.map { it.sorted }.flowOn(Dispatchers.IO)

    private fun metadata(dir: File): Track? = runCatching {
        adapter.fromJson(File(dir,"track.json").readText())?.takeIf { key(it) == dir.name }
    }.getOrNull()

    private suspend fun reuse(track: Track): Boolean = libraryLock.withLock {
        val dir = File(root, key(track))
        recoverAudioDirectory(dir)
        if (audioFile(dir) == null) {
            if (index.value.owns(track)) index.value = index.value.removed(track.id)
            val other = index.value.match(track) ?: return@withLock false
            return@withLock audioFile(File(root,key(other))) != null
        }
        if (index.value.owns(track)) return@withLock true
        val saved = metadata(dir) ?: track.also { writeTrackMetadata(dir, adapter.toJson(it)) }
        index.value = index.value.updated(saved)
        true
    }
    private val stageCleanup = StageCleanup()
    private val libraryLock = Mutex()
    suspend fun remove(track: Track) = withContext(Dispatchers.IO) {
        libraryLock.withLock {
            val dir = File(root, key(track))
            val backup = File(root, ".${dir.name}.previous")
            check(!backup.exists() || backup.deleteRecursively()) { "Falha ao apagar a cópia de recuperação." }
            check(!dir.exists() || dir.deleteRecursively()) { "Falha ao apagar a cópia offline." }
            index.value = index.value.removed(track.id)
        }
    }

    suspend fun export(track: Track, uri: Uri) = withContext(Dispatchers.IO) {
        val file = requireNotNull(local(track)) { "Áudio indisponível." }
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
            file.inputStream().use { it.copyTo(output) }
        }
    }

    suspend fun exportPlaylist(tracks: List<Track>, uri: Uri) = withContext(Dispatchers.IO) {
        require(tracks.isNotEmpty()) { "A playlist está vazia." }
        val entries = tracks.mapIndexed { i, track ->
            val file = requireNotNull(local(track)) { "Baixe todas as faixas antes de exportar a playlist." }
            Triple(track, file, portableAudioName(i, track.title, file.extension))
        }
        val out = requireNotNull(context.contentResolver.openOutputStream(uri)) { "Não foi possível abrir o arquivo." }
        try {
            java.util.zip.ZipOutputStream(out.buffered()).use { zip ->
                zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
                for ((_, file, name) in entries) {
                    zip.putNextEntry(java.util.zip.ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                zip.putNextEntry(java.util.zip.ZipEntry("playlist.m3u8"))
                zip.write(m3uPlaylist(entries.map { it.first to it.third }).toByteArray())
                zip.closeEntry()
            }
        } catch (e: Exception) {
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
                .exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
    }

    fun freeBytes() = context.filesDir.freeForApp()
    val jobs = queue.jobs
    val pauseUntil = queue.pauseUntil
    private val requests = File(context.filesDir, "audio-requests")
    fun jobTag(track: Track) = "track-" + key(track)

    suspend fun enqueue(track: Track) = enqueueTracks(listOf(track), best = false)

    suspend fun enqueueTracks(tracks: List<Track>, best: Boolean = true) = withContext(Dispatchers.IO) {
        loadIndex()
        requests.mkdirs()
        val songs = tracks.distinctBy(Track::id).mapNotNull { track ->
            if (reuse(track)) return@mapNotNull null
            val id = key(track)
            val request = File(requests, id)
            val tmp = File.createTempFile("track-", ".tmp", requests)
            try {
                tmp.writeText(adapter.toJson(track))
                check(tmp.renameTo(request)) { "Falha ao preparar o download." }
            } finally { tmp.delete() }
            AudioRequest(id, track.title, !track.isEpisode && !track.id.startsWith("downtify:"), best)
        }
        queue.append(songs)
    }

    suspend fun downloadPlaylist(id: String) {
        val work = OneTimeWorkRequestBuilder<PlaylistDownload>().setInputData(workDataOf("playlist" to id)).build()
        WorkManager.getInstance(context).enqueueUniqueWork("playlist-$id", ExistingWorkPolicy.KEEP, work).await()
    }

    suspend fun cancel(id: UUID) = queue.cancel(id)

    internal suspend fun adopt(input: Data) = withContext(Dispatchers.IO) {
        val id = input.getString("request")
        if (id == null) {
            enqueue(requireNotNull(adapter.fromJson(requireNotNull(input.getString("track")))))
        } else {
            val request = File(requests, UUID.fromString(id).toString())
            if (audioFile(File(root, request.name)) == null) enqueue(requireNotNull(adapter.fromJson(request.readText())))
        }
    }

    suspend fun retry(rows: List<WorkInfo>): Int = withContext(Dispatchers.IO) {
        loadIndex()
        val songs = rows.mapNotNull { row ->
            val id = row.trackTag()?.removePrefix("track-") ?: return@mapNotNull null
            
            val track = runCatching { adapter.fromJson(File(requests, UUID.fromString(id).toString()).readText()) }.getOrNull()
                ?: return@mapNotNull null
            if (reuse(track)) return@mapNotNull null
            AudioRequest(id, track.title, !track.isEpisode && !track.id.startsWith("downtify:"), "playlist-best" in row.tags)
        }
        queue.append(songs)
    }

    internal suspend fun save(input: Data, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        loadIndex()
        val request = input.getString("request")?.let { File(requests, UUID.fromString(it).toString()) }
        if (request != null && !request.exists() && audioFile(File(root, request.name)) != null) return@withContext
        val json = request?.readText() ?: requireNotNull(input.getString("track"))
        val track = requireNotNull(adapter.fromJson(json))
        val destination = File(root, key(track))
        if (reuse(track)) {
            request?.delete()
            return@withContext
        }
        root.mkdirs()
        stageCleanup.runIfDue(root, android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis())
        context.ensureDownloadSpace(root, 16L * 1024 * 1024)
        var savedTrack = track
        val stage = java.nio.file.Files.createTempDirectory(root.toPath(), "." + key(track)).toFile()
        try {
            if (track.isEpisode) {
                Podcasts.download(track, stage, progress)
            } else if (track.id.startsWith("downtify:")) {
                kotlinx.coroutines.runInterruptible { remote.download(track, stage, progress) }
            } else {
                val id = catalog.videoId(track)
                val original = input.getBoolean("best", false) || settings.originalAudio.first()
                com.yausername.ffmpeg.FFmpeg.init(context)
                val options = YoutubeDLRequest("https://www.youtube.com/watch?v=$id")
                    .addOption("--no-playlist").addOption("-f", if (original) "bestaudio" else "bestaudio[ext=m4a]/bestaudio/best[acodec!=none]")
                    .addOption("--embed-metadata").addOption("--embed-thumbnail").addOption("--write-info-json").addOption("--no-embed-info-json")
                    .addOption("--newline").addOption("--progress").addOption("--abort-on-unavailable-fragments")
                    .addOption("-o", File(stage, "audio.%(ext)s").absolutePath)
                if (!original) options.addOption("--extract-audio").addOption("--audio-format", "m4a").addOption("--audio-quality", "0")
                else options.addOption("--remux-video", "webm>mkv")
                try {
                    catalog.execute(options, progress = { percent, _, _ ->
                        if (percent >= 0) progress(percent.toInt().coerceIn(0, 99))
                    })
                } catch(e:kotlinx.coroutines.CancellationException){ throw e }
                catch(e:Exception) {
                    val detail=e.message.orEmpty()
                    if(classifyDownloadFailure(detail)!=DownloadFailure.PERMANENT ||
                        !hasForbiddenStatus(detail) && listOf("format is not available","extract","signature").none { detail.contains(it,true) }) throw e
                    stage.listFiles()?.forEach { it.deleteRecursively() }
                    val start=android.os.SystemClock.elapsedRealtime()
                    var success=false
                    try {
                        kotlinx.coroutines.runInterruptible { PipeCatalog.download(context,id,File(stage,"audio.m4a"),progress,original) }
                        success=true
                    } catch(link:LinkageError){ throw e }
                    finally { catalog.engines.log("Download",Engine.PIPE,android.os.SystemClock.elapsedRealtime()-start,success) }
                }
                val info = File(stage, "audio.info.json")
                if (info.exists()) {
                    savedTrack = withOptionalMetadata(track) { catalog.mergeMetadata(track, org.json.JSONObject(info.readText())) }
                    info.delete()
                }
                check(audioFile(stage) != null) { "Download vazio." }
            }
            File(stage, "track.json").writeText(adapter.toJson(savedTrack))
            val size = checkNotNull(audioFile(stage)) { "Download vazio." }.length()
            File(stage, "audio.size").writeText(size.toString())
            libraryLock.withLock {
                publishAudioDirectory(stage, destination)
                index.value = index.value.updated(savedTrack)
            }
            request?.delete()
        } finally { stage.deleteRecursively() }
        Unit
    }

    private fun lyricFile(track: Track) = File(File(context.filesDir, "lyrics"), key(track) + ".txt")
    private fun choice(track:Track)=File(context.cacheDir,"lyrics/${key(track)}-picked.txt")
    internal suspend fun rememberVersion(track:Track,lyrics:Lyrics)=withContext(Dispatchers.IO) {
        val file=choice(track)
        file.parentFile?.mkdirs()
        val temp=File.createTempFile("picked",".tmp",file.parentFile)
        try { temp.writeText(lyrics.plain); check(temp.renameTo(file)) } finally { temp.delete() }
    }
    internal suspend fun resetVersion(track:Track)=withContext(Dispatchers.IO){choice(track).delete()}
    internal suspend fun findLyrics(query:String)=lrclib.find(query)
    internal suspend fun alternative(track:Track,source:VerseSource):Lyrics {
        val query=lyricQuery(track)
        val target=if(source!=VerseSource.BETTER && track.id.startsWith("spotify:track:"))
            query.copy(id="yt:"+catalog.videoId(track)) else query
        if(source==VerseSource.MUSIC){
            val raw=catalog.musicLyrics(target.id.removePrefix("yt:"))
            require(raw.isNotBlank())
            return Lyrics(raw,parseLyrics(raw))
        }
        return kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            val text=NativeCatalog.lyrics(source,target)
            check(text.isNotBlank()) { "Sem letra nesta fonte." }
            Lyrics(text,parseLyrics(text))
        }
    }
    private val lyricLocks = KeyedLocks()
    suspend fun lyrics(track: Track, localOnly: Boolean = false, refresh:Boolean=false): Lyrics? {
        if (localOnly) return readLyrics(track, true, refresh)
        return lyricLocks.withKey(track.id) { readLyrics(track, false, refresh) }
    }

    private suspend fun readLyrics(track: Track, localOnly: Boolean, refresh: Boolean) = withContext(Dispatchers.IO) {
        val manual = lyricFile(track)
        if(!refresh) choice(track).takeIf(File::isFile)?.readText()?.takeIf(String::isNotBlank)?.let { return@withContext Lyrics(it,parseLyrics(it)) }
        manual.takeIf(File::isFile)?.readText()?.takeIf(String::isNotBlank)?.let { return@withContext Lyrics(it, parseLyrics(it)) }
        if (track.id.startsWith("downtify:")) return@withContext if (localOnly) null else remote.lyrics(track)
        if (!track.id.startsWith("yt:") && !track.id.startsWith("spotify:track:")) return@withContext null
        val cached = File(context.cacheDir, "lyrics/${key(track)}.txt")
        val old=cached.takeIf(File::isFile)?.readText()?.takeIf(String::isNotBlank)?.let { Lyrics(it,parseLyrics(it)) }
        if(old!=null && (!refresh || localOnly)) return@withContext old
        if (localOnly) return@withContext null
        val missing = File(cached.parentFile, cached.name + ".missing-v3")
        if (!refresh && missing.isFile && recentLyricMiss(missing.lastModified(), System.currentTimeMillis())) return@withContext null
        val match = try { lrclib.lyrics(catalog.recordingCredits(track)) }
            catch(e:kotlinx.coroutines.CancellationException){ throw e }
            catch(e:Exception){ old ?: throw e }
        cached.parentFile?.mkdirs()
        if (match == null) {
            if(old!=null) return@withContext old
            missing.writeText("")
            return@withContext null
        }
        missing.delete()
        val temp = File.createTempFile("lyric", ".tmp", cached.parentFile)
        try { temp.writeText(match.plain); temp.renameTo(cached) } finally { temp.delete() }
        match
    }
    suspend fun importLyrics(track: Track, uri: Uri) = withContext(Dispatchers.IO) {
        val text = requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use {
            val buffer = CharArray(512_000)
            var count = 0
            while (count < buffer.size) {
                val n = it.read(buffer, count, buffer.size - count)
                if (n < 0) break
                count += n
            }
            require(count in 1 until buffer.size) { "Escolha uma letra de até 500 mil caracteres." }
            String(buffer, 0, count)
        }
        choice(track).delete()
        lyricFile(track).apply { parentFile?.mkdirs(); writeText(text) }
    }
}

@EntryPoint @InstallIn(SingletonComponent::class)
interface DownloadDeps { fun aiMix(): AiMix; fun diagnostics(): ListeningDiagnostics; fun queue(): DownloadQueue; fun catalog(): CommunityCatalog; fun audioLibrary(): AudioLibrary; fun library(): Library; fun downtify(): Downtify }

class AudioDownload(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(android.app.NotificationManager::class.java)
        val channel = "redento-downloads"
        manager.createNotificationChannel(android.app.NotificationChannel(
            channel, "Downloads de música", android.app.NotificationManager.IMPORTANCE_LOW))
        val title = tags.firstOrNull { it.startsWith("title-") }?.removePrefix("title-") ?: "Áudio"
        val notification = android.app.Notification.Builder(applicationContext, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Baixando música").setContentText(title).setOngoing(true).build()
        return if (android.os.Build.VERSION.SDK_INT >= 29) ForegroundInfo(id.hashCode(), notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(id.hashCode(), notification)
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, DownloadDeps::class.java)
        val library = deps.audioLibrary()
        if (SERIAL_AUDIO !in tags) {
            // Adopt work left by previous versions without launching their parallel extractors.
            return try { library.adopt(inputData); Result.success() }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                if (runAttemptCount < 2) Result.retry() else Result.failure(workDataOf("reason" to downloadError(error.message.orEmpty())))
            }
        }
        val queue = deps.queue()
        val youtube = inputData.getBoolean("youtube", true)
        suspend fun transfer(): Result {
            if (youtube && queue.pauseUntil.value > System.currentTimeMillis()) return Result.retry()
            return try {
                // Background-start and service time limits can prevent foreground promotion.
                try { setForeground(getForegroundInfo()) } catch (error: IllegalStateException) {
                    if (android.os.Build.VERSION.SDK_INT < 31 || error !is android.app.ForegroundServiceStartNotAllowedException) throw error
                    // WorkManager can still run this bounded transfer as a regular job.
                }
                var last = -1
                setProgress(workDataOf("percent" to -1))
                kotlinx.coroutines.withTimeout(6 * 60_000L) {
                    library.save(inputData) { percent ->
                        if (last < 0 || percent >= last + 5 || (percent == 99 && last != 99)) {
                            last = percent
                            setProgressAsync(workDataOf("percent" to percent))
                        }
                    }
                }
                queue.finished(id)
                Result.success()
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                deps.diagnostics().record(SoundEvent.ERRO_DOWNLOAD, SoundResult.TEMPO_ESGOTADO)
                queue.failure(id, "Download timed out", youtube)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                deps.diagnostics().record(SoundEvent.ERRO_DOWNLOAD, downloadResult(error.message.orEmpty()))
                queue.failure(id, error.message.orEmpty(), youtube)
            }
        }
        return queue.runSong(id) {
            if (youtube) {
                val wait = queue.pauseUntil.value - System.currentTimeMillis()
                // Short cooldowns fit within one worker; leave the extractor free for maintenance.
                if (wait in 1L..180_000L) kotlinx.coroutines.delay(wait)
                deps.catalog().batchTurns.run { transfer() }
            } else transfer()
        }
    }
}


internal fun downloadError(detail: String): String {
    fun has(fragment: String) = detail.contains(fragment, ignoreCase = true)
    return when {
        has("No space left") -> "Armazenamento cheio. Libere espaço e tente novamente."
        has("Sign in") || has("confirm you") -> "O YouTube exige confirmação de acesso para esta faixa ou conexão."
        hasForbiddenStatus(detail) || classifyDownloadFailure(detail) == DownloadFailure.RATE_LIMIT -> "O YouTube restringiu esta solicitação. Tente novamente mais tarde."
        has("format is not available") -> "Nenhum formato de áudio disponível para esta faixa."
        has("private video") || has("video unavailable") -> "Esta faixa está privada ou indisponível."
        has("timed out") || has("connection") || has("resolve") -> "Falha de conexão com a fonte."
        else -> detail.lineSequence().filter { it.isNotBlank() }.lastOrNull()
            ?.replace(Regex("https?://\\S+"), "…")?.take(200) ?: "Falha ao preparar o arquivo de áudio."
    }
}


class PlaylistDownload(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, DownloadDeps::class.java)
        return try {
            val id = requireNotNull(inputData.getString("playlist"))
            deps.audioLibrary().enqueueTracks(deps.library().members(id).first())
            Result.success()
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}
