package com.redento.ui

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.redento.PlaybackService
import com.redento.data.AudioLibrary
import com.redento.domain.Track
import com.redento.domain.isEpisode
import com.redento.domain.bookmarkKey
import com.redento.domain.resumePosition
import com.redento.domain.verifiedQueue
import com.redento.domain.removalRanges
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.awaitClose
import org.json.JSONArray

class Transport @Inject constructor(@ApplicationContext context: Context, moshi: Moshi, private val audio: AudioLibrary) {
    private val adapter = moshi.adapter(Track::class.java)
    private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    internal val episodePositions = callbackFlow {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("episode-")) trySend(Unit)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().map { com.redento.domain.validBookmarks(prefs.all) }.flowOn(Dispatchers.IO)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connection = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null
    val state = MutableStateFlow(PlayerState())
    val sleepUntil = MutableStateFlow(prefs.getLong("sleepUntil", 0))
    private val timerListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "sleepUntil") sleepUntil.value = prefs.getLong("sleepUntil", 0L)
    }
    fun sleepAtEnd() = setSleepDeadline(com.redento.domain.SLEEP_AT_END)
    fun sleep(minutes: Int) {
        val until = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        setSleepDeadline(until)
    }
    fun extendSleep() {
        val now = System.currentTimeMillis()
        setSleepDeadline(maxOf(now, sleepUntil.value) + 5 * 60_000L)
    }
    private fun setSleepDeadline(until: Long) {
        prefs.edit().putLong("sleepUntil", until).apply()
        sleepUntil.value = until
    }
    private val look = context.getSharedPreferences("player-look", Context.MODE_PRIVATE)
    private val remaining = MutableStateFlow(look.getBoolean("remaining", false))
    val showRemaining = remaining.asStateFlow()
    fun toggleRemaining() {
        remaining.value = !remaining.value
        look.edit().putBoolean("remaining", remaining.value).apply()
    }
    val seconds = MutableStateFlow(0f)
    fun lyricPositionMs() = controller?.currentPosition?.coerceAtLeast(0L) ?: (seconds.value * 1000).toLong()
    val errors = MutableSharedFlow<String>(extraBufferCapacity = 2)
    private var lyricJob: Job? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var failed = false
    private var tracks = emptyList<Track?>()
    init {
        prefs.registerOnSharedPreferenceChangeListener(timerListener)
        connection.addListener({
            try {
                val player = connection.get()
                controller = player
                if (player.mediaItemCount == 0) {
                    val json = runCatching { JSONArray(prefs.getString("queue", "[]")) }.getOrElse { JSONArray() }
                    val flags = runCatching { JSONArray(prefs.getString("queueRadio", "[]")) }.getOrElse { JSONArray() }
                    val radio = (0 until flags.length()).mapTo(mutableSetOf()) { flags.optInt(it, -1) }
                    val localFlags = runCatching { JSONArray(prefs.getString("queueLocal", "[]")) }.getOrElse { JSONArray() }
                    val local = (0 until localFlags.length()).mapTo(hashSetOf()) { localFlags.optInt(it, -1) }
                    val index = prefs.getInt("index", 0)
                    val saved = (0 until json.length()).mapNotNull { i ->
                        adapter.decodeTrack(json.optString(i))?.let { i to it.mediaItem(adapter.toJson(it), i in radio, i in local) }
                    }
                    if (saved.isNotEmpty()) {
                        val resume = saved.indexOfFirst { it.first >= index }.let { if (it < 0) saved.lastIndex else it }
                        val position = if (saved[resume].first == index) prefs.getLong("position", 0) else 0L
                        player.setMediaItems(saved.map { it.second }, resume, position)
                    }
                }
                if (player.playbackState == Player.STATE_IDLE) {
                    player.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
                    player.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
                }
                player.addListener(object : Player.Listener {
                    override fun onEvents(p: Player, events: Player.Events) {
                        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) loadTracks(player)
                        if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) queueIndex = null
                        sync(player)
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        errors.tryEmit(if (error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK)
                            "Erro interno de áudio (1004). A fila foi preservada."
                            else "Falha de áudio (${error.errorCode}). Toque em reproduzir para tentar de novo.")
                    }
                })
                loadTracks(player)
                sync(player)
                pending.forEach { it(player) }
                pending.clear()
                scope.launch {
                    // Pauses and seeks are already delivered by onEvents. Only animate visible progress.
                    combine(seconds.subscriptionCount, state) { count, playback ->
                        count > 0 && playback.playing
                    }.distinctUntilChanged().collectLatest { running ->
                        if (running) while (isActive) {
                            seconds.value = player.currentPosition.coerceAtLeast(0) / 1000f
                            delay(350)
                        }
                    }
                }
            } catch (e: Exception) { failed = true; errors.tryEmit("Não foi possível conectar ao serviço de áudio.") }
        }, ContextCompat.getMainExecutor(context))
    }
    private fun item(t: Track) = t.mediaItem(adapter.toJson(t))
    private var wasOffline = false
    private var queueIndex: Int? = null
    private var upcoming = emptyList<Track>()
    private var decoded = emptyMap<String, Track?>()
    private fun loadTracks(p: Player) {
        val next = HashMap<String, Track?>(p.mediaItemCount)
        val updated = (0 until p.mediaItemCount).map { i ->
            val json = p.getMediaItemAt(i).mediaId
            val track = if (decoded.containsKey(json)) decoded[json] else adapter.decodeTrack(json)
            next[json] = track
            track
        }
        decoded = next
        if (updated != tracks) {
            queueIndex = null
            tracks = updated
        }
    }
    private fun sync(p: Player) {
        val index = p.currentMediaItemIndex
        seconds.value = p.currentPosition.coerceAtLeast(0) / 1000f
        if (index != queueIndex) {
            upcoming = upcomingIndices(p).mapNotNull { tracks.getOrNull(it) }
            queueIndex = index
        }
        val current = tracks.getOrNull(index)
        val offline = p.currentMediaItem?.mediaMetadata?.extras?.getBoolean("localOnly") == true
        val changed = current != state.value.track || offline != wasOffline
        wasOffline = offline
        state.update { it.copy(track = current, nextTrack = tracks.getOrNull(p.nextMediaItemIndex), queue = upcoming,
            playing = p.isPlaying, canPause = p.canPauseNow(), duration = p.duration.coerceAtLeast(0) / 1000f,
            speed = p.playbackParameters.speed, repeatMode = p.repeatMode, shuffle = p.shuffleModeEnabled, buffering = p.playbackState == Player.STATE_BUFFERING,
            lyrics = if (changed) Load.Busy else it.lyrics) }
        if (changed) lyrics()
    }
    internal val verseStatus=MutableStateFlow("")
    internal suspend fun findLyrics(query:String)=audio.findLyrics(query)
    internal fun chooseVerse(t:Track,label:String,fetch:suspend ()->com.redento.domain.Lyrics){
        if(t.id!=state.value.track?.id) return
        lyricJob?.cancel()
        lyricJob=scope.launch {
            verseStatus.value="Consultando $label…"
            val result=attempt { fetch().also { audio.rememberVersion(t,it) } }
            if(state.value.track?.id==t.id){
                if(result is Load.Ready) {
                    state.update { it.copy(lyrics=result) }
                    verseStatus.value=label
                } else {
                    if((state.value.lyrics as? Load.Ready)?.value!=null){
                        verseStatus.value="$label indisponível. Mantivemos a letra atual."
                    } else {
                        verseStatus.value="$label indisponível. Procurando no LRCLIB…"
                        val fallback=attempt { audio.lyrics(t,localOnly=false,refresh=true) }
                        if(state.value.track?.id!=t.id) return@launch
                        state.update { it.copy(lyrics=fallback) }
                        verseStatus.value=if(fallback is Load.Ready && fallback.value!=null)
                            "Letra original disponível" else "Tente buscar pelo título."
                    }
                }
            }
        }
    }
    internal fun alternative(source:com.redento.data.VerseSource){
        val t=state.value.track ?: return
        chooseVerse(t,source.label){ audio.alternative(t,source) }
    }
    fun lyrics(refresh:Boolean=false) {
        verseStatus.value=""
        lyricJob?.cancel()
        val t = state.value.track ?: return
        val localOnly = controller?.currentMediaItem?.mediaMetadata?.extras?.getBoolean("localOnly") == true
        lyricJob = scope.launch {
            val value = attempt { audio.lyrics(t, localOnly && !refresh,refresh) }
            if(state.value.track?.id!=t.id) return@launch
            if(refresh) {
                if(value is Load.Ready && value.value!=null) audio.resetVersion(t)
                else if((state.value.lyrics as? Load.Ready)?.value!=null){
                    verseStatus.value="A versão original está indisponível. Mantivemos a letra atual."
                    return@launch
                }
            }
            state.update { it.copy(lyrics = value) }
        }
    }
    private fun command(fn: (MediaController) -> Unit) {
        val p = controller
        if (p != null) fn(p) else if (!failed) pending.add(fn) else errors.tryEmit("Serviço de áudio indisponível.")
    }
    private fun resumeAt(track: Track) =
        if (track.isEpisode) track.resumePosition(prefs.getLong(track.bookmarkKey, 0L)) else 0L

    fun start(t: Track, after: List<Track>?) = command { p ->
        val remaining = after?.map(::item) ?: upcomingIndices(p).map(p::getMediaItemAt)
        p.setMediaItems(listOf(item(t)) + remaining, 0, resumeAt(t))
        p.prepare(); p.play()
    }
    fun startOffline(tracks: List<Track>) = command { player ->
        if (tracks.isNotEmpty()) {
            player.setMediaItems(tracks.map { it.mediaItem(adapter.toJson(it), localOnly = true) }, 0, resumeAt(tracks.first()))
            player.prepare()
            player.play()
        }
    }
    fun startRadio(seed: Track) = command { p ->
        p.setMediaItem(seed.mediaItem(adapter.toJson(seed), radio = true))
        p.prepare(); p.play()
    }
    fun add(items: List<Track>) = command { it.addMediaItems(items.map(::item)) }
    private fun Player.canPauseNow() =
        playWhenReady && playbackState != Player.STATE_ENDED && playerError == null

    fun toggle() = command { player ->
        if (player.canPauseNow()) {
            player.pause()
        } else {
            // Media3 retains the failed position. Only replay a completed track from zero.
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.prepare()
            player.play()
        }
    }
    fun seek(s: Float) = command { it.seekTo((s * 1000).toLong()) }
    fun jump(seconds: Int) = command { player ->
        val end = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + seconds * 1000L).coerceIn(0L, end))
    }
    fun next() = command { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    fun previous() = command { it.seekToPrevious() }
    fun speed(value: Float) = command { it.setPlaybackSpeed(value) }
    fun repeat() = command { it.repeatMode = (it.repeatMode + 1) % 3 }
    fun shuffle() = command { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun playNext(t: Track, changeOrder: Boolean = false) = command { p ->
        if (p.shuffleModeEnabled || p.repeatMode == Player.REPEAT_MODE_ONE) {
            if (!changeOrder) {
                errors.tryEmit("O modo de reprodução mudou. Tente novamente.")
                return@command
            }
            if (p.shuffleModeEnabled) p.shuffleModeEnabled = false
            if (p.repeatMode == Player.REPEAT_MODE_ONE) p.repeatMode = Player.REPEAT_MODE_OFF
        }
        val size = p.mediaItemCount
        p.addMediaItem((p.currentMediaItemIndex + 1).coerceIn(0, size), item(t))
        errors.tryEmit(if (size == 0) "Adicionada à fila." else "Vai tocar a seguir.")
    }
    private fun upcomingIndices(player: Player): List<Int> {
        val timeline = player.currentTimeline
        var index = player.currentMediaItemIndex
        if (index !in 0 until timeline.windowCount) return emptyList()
        return buildList {
            repeat(timeline.windowCount) {
                index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
                if (index == C.INDEX_UNSET) return@buildList
                if (tracks.getOrNull(index) != null) add(index)
            }
        }
    }
    private fun queueCommand(displayed: List<Track>, action: (MediaController, List<Int>) -> Unit) =
        command { p ->
            val indices = verifiedQueue(displayed, upcomingIndices(p)) { index ->
                decoded[p.getMediaItemAt(index).mediaId]
            }
            if (indices == null) {
                errors.tryEmit("A fila mudou. Confira as faixas e tente novamente.")
            } else action(p, indices)
        }

    fun remove(displayed: List<Track>, index: Int) = queueCommand(displayed) { p, indices ->
        indices.getOrNull(index)?.let(p::removeMediaItem)
    }
    fun clearUpcoming(displayed: List<Track>) = queueCommand(displayed) { p, indices ->
        for (range in removalRanges(indices)) {
            p.removeMediaItems(range.first, range.last + 1)
        }
    }
    fun move(displayed: List<Track>, from: Int, to: Int) = queueCommand(displayed) { p, indices ->
        if (p.shuffleModeEnabled) {
            errors.tryEmit("Desative o modo aleatório para reordenar a fila.")
        } else if (from in indices.indices && to in indices.indices) {
            p.moveMediaItem(indices[from], indices[to])
        }
    }
    fun skipTo(displayed: List<Track>, index: Int) = queueCommand(displayed) { p, indices ->
        indices.getOrNull(index)?.let { p.seekToDefaultPosition(it); p.prepare(); p.play() }
    }
    fun close() {
        prefs.unregisterOnSharedPreferenceChangeListener(timerListener)
        scope.cancel()
        MediaController.releaseFuture(connection)
    }
}

internal fun Track.mediaItem(json: String, radio: Boolean = false, localOnly: Boolean = false): MediaItem {

        return MediaItem.Builder().setMediaId(json)
            .setUri(Uri.Builder().scheme("redento").authority("audio").appendQueryParameter("song", json).apply { if (localOnly) appendQueryParameter("local", "1") }.build())
            .setMediaMetadata(MediaMetadata.Builder().setExtras(android.os.Bundle().apply { putBoolean("radio", radio); putBoolean("localOnly", localOnly) }).setTitle(title).setArtist(artist).setAlbumTitle(album)
                .setArtworkUri(art.takeIf { it.startsWith("https://") }?.let(Uri::parse)).build()).build()
    }

internal fun com.squareup.moshi.JsonAdapter<Track>.decodeTrack(value: String?): Track? {
    if (value.isNullOrBlank()) return null
    return try { fromJson(value)?.takeIf { it.id.isNotBlank() } } catch (_: java.io.IOException) { null }
    catch (_: com.squareup.moshi.JsonDataException) { null }
}
