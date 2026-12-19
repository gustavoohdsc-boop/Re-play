package com.redento

import androidx.core.content.edit
import androidx.core.net.toUri
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.*
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.redento.domain.shuffledCycle
import com.redento.domain.nextShuffleOpener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSessionService
import com.redento.data.*
import com.redento.domain.Recovery
import com.redento.domain.recovery
import com.redento.domain.sleepTimerExpired
import com.redento.domain.SLEEP_AT_END
import com.redento.domain.resumePosition
import com.redento.ui.mediaItem
import com.redento.domain.Track
import com.redento.domain.isEpisode
import com.redento.domain.bookmarkKey
import com.redento.domain.episodeBookmark
import com.redento.domain.preloadTarget
import com.redento.ui.decodeTrack
import com.squareup.moshi.Moshi
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import org.json.JSONArray
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    @Inject lateinit var diagnostics: ListeningDiagnostics
    @Inject lateinit var settings: Settings
    @Inject lateinit var library: Library
    @Inject lateinit var audio: AudioLibrary
    @Inject lateinit var catalog: CommunityCatalog
    @Inject lateinit var remote: Downtify
    @Inject lateinit var moshi: Moshi
    private lateinit var session: MediaSession
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var track: Track? = null
    private var started = 0L
    private var sessionId = ""
    private var elapsed = 0L
    private var ticking: Long? = null
    private var lastSaved = 0L
    private val prefs by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private var positionSavedAt = 0L
    private var engineJob: Job? = null

    private var sleepJob: Job? = null
    private val timerListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "sleepUntil") applyTimer()
    }

    private fun applyTimer() {
        sleepJob?.cancel()
        val deadline = prefs.getLong("sleepUntil", 0L)
        val player = session.player as ExoPlayer
        player.pauseAtEndOfMediaItems = deadline == SLEEP_AT_END
        if (deadline <= 0L) return
        sleepJob = scope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                if (sleepTimerExpired(deadline, now)) break
                delay(minOf(deadline - now, 60_000L))
            }
            if (prefs.getLong("sleepUntil", 0L) == deadline) {
                player.pause()
                prefs.edit { remove("sleepUntil") }
            }
        }
    }

    private fun savePosition(player: Player) {
        if (player.currentMediaItem == null) return
        prefs.edit {
            putInt("index", player.currentMediaItemIndex)
            putLong("position", player.currentPosition.coerceAtLeast(0))
            val current = track
            if (current != null && current.isEpisode) {
                val bookmark = episodeBookmark(player.currentPosition, player.duration)
                if (bookmark == 0L) remove(current.bookmarkKey)
                else putLong(current.bookmarkKey, bookmark)
            }
        }
        positionSavedAt = SystemClock.elapsedRealtime()
    }

    private fun checkpoint(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        ticking?.let { elapsed += now - it; ticking = now }
        if (elapsed > lastSaved && (force || elapsed - lastSaved >= 5000 || lastSaved < 30000 && elapsed >= 30000)) {
            track?.let { library.record(sessionId, catalog.recordingCredits(it), started, elapsed) }
            lastSaved = elapsed
        }
    }

    override fun onCreate() {
        super.onCreate()
        val savedDeadline = prefs.getLong("sleepUntil", 0)
        if (sleepTimerExpired(savedDeadline, System.currentTimeMillis())) {
            prefs.edit { remove("sleepUntil") }
        }
        installPlayer(false)
        prefs.registerOnSharedPreferenceChangeListener(timerListener)
    }

    private fun installPlayer(compatible: Boolean): ExoPlayer {
        val owner = SupervisorJob(scope.coroutineContext.job)
        val engineScope = CoroutineScope(Dispatchers.Main.immediate + owner)
        val adapter = moshi.adapter(Track::class.java)
        val sources = ResolvingDataSource.Factory(StreamCache.factory(this)) { spec ->
            if (spec.uri.scheme != "redento") return@Factory spec
            val song = adapter.decodeTrack(spec.uri.getQueryParameter("song")) ?: throw IOException("Faixa inválida")
            val file = audio.local(song)
            if (file != null) { catalog.engines.source(song.id,"Arquivo local"); spec.withUri(Uri.fromFile(file)) }
            else if (spec.uri.getQueryParameter("local") == "1") throw IOException("Cópia offline indisponível.")
            else try {
                if (song.id.startsWith("downtify:")) return@Factory spec.withUri(remote.stream(song).toUri())
                val preparing = SystemClock.elapsedRealtime()
                val stream = try {
                    runBlocking { catalog.stream(song,opening=true) }.also { diagnostics.record(SoundEvent.PREPARAR_STREAM, SoundResult.OK, preparing, engine = catalog.activeEngine(song)) }
                } catch (error: Exception) {
                    diagnostics.record(SoundEvent.PREPARAR_STREAM, downloadResult(error.message.orEmpty()), preparing)
                    throw error
                }
                val uri=stream.first.toUri()
                val request=spec.withUri(uri).withAdditionalHeaders(stream.second)
                val identity=listOf("id","itag","clen","lmt").mapNotNull(uri::getQueryParameter)
                if(identity.size==4 && uri.host?.endsWith(".googlevideo.com")==true)
                    request.buildUpon().setKey(identity.joinToString(":")).build() else request
            } catch (e: Exception) { throw StreamResolutionFailure(e) }
        }
        val renderers = if (compatible) androidx.media3.exoplayer.DefaultRenderersFactory(this)
            else SoundRenderers(this, settings)
        renderers.setEnableDecoderFallback(true)
        val exo = ExoPlayer.Builder(this, renderers).setMediaSourceFactory(DefaultMediaSourceFactory(sources)
            .setLoadErrorHandlingPolicy(StreamLoadPolicy())).build()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
        exo.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        if (!compatible) {
            exo.setPlaybackSpeed(prefs.getFloat("speed", 1f))
            engineScope.launch { settings.skipSilence.collect { exo.skipSilenceEnabled = it } }
        }
        exo.setHandleAudioBecomingNoisy(true)
        exo.setWakeMode(C.WAKE_MODE_LOCAL)
        val launch = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (compatible) {
            session.setPlayer(exo)
            session.setMediaButtonPreferences(playbackButtons(exo))
        } else session = MediaSession.Builder(this, exo).setSessionActivity(launch)
            .setMediaButtonPreferences(playbackButtons(exo)).build()
        settings.compatibility.value = compatible
        engineJob?.cancel()
        engineJob = owner
        applyTimer()
        var checkpointJob: Job? = null
        var preloadJob: Job? = null
        var pendingId: String? = null
        var radioJob: Job? = null
        var radioSeed: String? = null
        var triedAgain=false
        var waitingSince: Long? = null
        fun beginShuffleCycle() {
            val current = exo.currentMediaItemIndex
            val count = exo.mediaItemCount
            if (!exo.shuffleModeEnabled || count < 2 || current !in 0 until count) return
            val order = shuffledCycle(count, current)
            exo.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, kotlin.random.Random.nextLong()))
        }
        fun varyNextOpener() {
            val timeline = exo.currentTimeline
            if (timeline.windowCount < 3 || exo.repeatMode != Player.REPEAT_MODE_ALL ||
                exo.currentMediaItemIndex != timeline.getLastWindowIndex(true)) return
            var index = timeline.getFirstWindowIndex(true)
            val order = IntArray(timeline.windowCount) {
                val item = index
                index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
                item
            }
            val next = nextShuffleOpener(order) { exo.getMediaItemAt(it).mediaId }
            if (next !== order) exo.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(next, kotlin.random.Random.nextLong()))
        }
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                checkpoint(true)
                ticking = if (isPlaying) SystemClock.elapsedRealtime() else null
                checkpointJob?.cancel()
                if (isPlaying) checkpointJob = engineScope.launch {
                    while (isActive) {
                        delay(1000)
                        checkpoint(false)
                        if (SystemClock.elapsedRealtime() - positionSavedAt >= 10_000) savePosition(exo)
                    }
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    prefs.getLong("sleepUntil", 0L) == SLEEP_AT_END) {
                    prefs.edit { remove("sleepUntil") }
                }
            }
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
            ) {
                // onEvents already points to the new item. Save the outgoing episode here.
                val old = oldPosition.mediaItem ?: return
                if (old.mediaId == newPosition.mediaItem?.mediaId) return
                val previous = adapter.decodeTrack(old.mediaId)?.takeIf { it.isEpisode } ?: return
                val position = if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0L
                    else episodeBookmark(oldPosition.positionMs, previous.seconds * 1000L)
                prefs.edit {
                    if (position > 0) putLong(previous.bookmarkKey, position)
                    else remove(previous.bookmarkKey)
                }
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) beginShuffleCycle()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (exo.shuffleModeEnabled && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
                        (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            exo.currentMediaItemIndex == exo.currentTimeline.getFirstWindowIndex(true)))) {
                    beginShuffleCycle()
                } else if (exo.shuffleModeEnabled) {
                    varyNextOpener()
                }
                checkpoint(true)
                triedAgain=false
                val wasPodcast = track?.isEpisode == true
                track = mediaItem?.let { adapter.decodeTrack(it.mediaId) }
                val episode = track?.takeIf { it.isEpisode }
                val podcast = episode != null
                // Explicit starts and process recovery already supply a position. Queue navigation
                // (including headset controls) enters at zero and needs the episode bookmark.
                if (episode != null && exo.currentPosition == 0L &&
                    (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)) {
                    val resume = episode.resumePosition(prefs.getLong(episode.bookmarkKey, 0L))
                    if (resume > 0L) exo.seekTo(resume)
                }
                if (!compatible && podcast != wasPodcast) {
                    exo.setPlaybackSpeed(prefs.getFloat(if (podcast) "podcastSpeed" else "speed", 1f))
                }
                val online = track?.let { !audio.indexed(it) } == true
                exo.setWakeMode(if (online) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
                sessionId = UUID.randomUUID().toString()
                started = System.currentTimeMillis()
                elapsed = 0
                lastSaved = 0
                ticking = if (exo.isPlaying) SystemClock.elapsedRealtime() else null
            }
            override fun onPlayerError(error: PlaybackException) {
                val index = exo.currentMediaItemIndex
                val song = track
                val status = error.httpStatus()
                val resolution = error.resolutionFailure()
                val decision = streamDecision(status, resolution)
                val local = song?.let { audio.indexed(it) }
                diagnostics.record(SoundEvent.ERRO_PLAYER, SoundResult.ERRO, waitingSince, error.errorCode,
                    error, local, status, if (song != null && local == false && resolution == null) catalog.activeEngine(song) else null)
                val canRetry = !triedAgain && exo.playWhenReady && decision != StreamDecision.STOP
                if (song != null && local == false && resolution == null && error.errorCode in 2001..2004 &&
                    exo.currentMediaItem?.mediaMetadata?.extras?.getBoolean("localOnly") != true &&
                    (canRetry || decision == StreamDecision.REFRESH) && catalog.rejectStream(song, canRetry)) {
                    triedAgain = true
                    // Keep the original start time so INICIAR_AUDIO includes the failed attempt.
                    engineScope.launch {
                        yield()
                        if (exo.playerError === error && exo.currentMediaItemIndex == index && exo.playWhenReady) exo.prepare()
                    }
                    return
                }
                waitingSince = null
                val action = recovery(error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
                    compatible, exo.playWhenReady, index, exo.mediaItemCount)
                if (action == Recovery.PAUSE) {
                    exo.pause()
                    return
                }
                val failedItem = exo.currentMediaItem
                engineScope.launch {
                    // Leave the listener callback before swapping the session player.
                    yield()
                    if (!exo.playWhenReady || exo.playerError !== error || exo.currentMediaItemIndex != index ||
                        exo.currentMediaItem != failedItem) return@launch
                    val items = (0 until exo.mediaItemCount).map(exo::getMediaItemAt)
                    val position = exo.currentPosition.coerceAtLeast(0)
                    val repeat = exo.repeatMode
                    val shuffled = exo.shuffleModeEnabled
                    checkpoint(true)
                    ticking = null
                    exo.pause()
                    val replacement = installPlayer(true)
                    exo.release()
                    replacement.repeatMode = repeat
                    replacement.shuffleModeEnabled = shuffled
                    replacement.setMediaItems(items, index, position)
                    diagnostics.record(SoundEvent.MODO_COMPATIVEL, SoundResult.OK)
                    replacement.prepare()
                    replacement.play()
                }
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    val items = (0 until exo.mediaItemCount).map(exo::getMediaItemAt)
                    val radio = items.indices.filter { items[it].mediaMetadata.extras?.getBoolean("radio") == true }
                    prefs.edit {
                        putString("queue", JSONArray(items.map { it.mediaId }).toString())
                        putInt("index", exo.currentMediaItemIndex.coerceAtLeast(0))
                        putLong("position", exo.currentPosition.coerceAtLeast(0))
                        putString("queueRadio", JSONArray(radio).toString())
                        putString("queueLocal", JSONArray(items.indices.filter {
                            items[it].mediaMetadata.extras?.getBoolean("localOnly") == true
                        }).toString())
                    }
                }
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.playWhenReady && (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED))) waitingSince = SystemClock.elapsedRealtime()
                if (!player.playWhenReady) waitingSince = null
                if (player.isPlaying) waitingSince?.let {
                    diagnostics.record(SoundEvent.INICIAR_AUDIO, SoundResult.OK, it)
                    waitingSince = null
                }
                val next = player.nextMediaItemIndex
                val candidate = if (next >= 0 && next != player.currentMediaItemIndex &&
                    player.getMediaItemAt(next).mediaMetadata.extras?.getBoolean("localOnly") != true)
                    adapter.decodeTrack(player.getMediaItemAt(next).mediaId)?.takeIf { it.id.startsWith("yt:") || it.id.startsWith("spotify:track:") } else null
                val target = preloadTarget(candidate?.id, pendingId, player.playbackState == Player.STATE_READY,
                    player.playbackState == Player.STATE_BUFFERING)
                if (pendingId != target) {
                    preloadJob?.cancel()
                    pendingId = target
                    if (target != null && candidate != null) preloadJob = engineScope.launch(Dispatchers.IO) {
                        try {
                            prepareAfterCooldown(audio.pauseUntil) {
                                if (audio.local(candidate) == null) catalog.stream(candidate)
                            }
                        }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { /* The player retries on demand. */ }
                    }
                }

                val current = player.currentMediaItem
                val needsMore = current?.mediaMetadata?.extras?.getBoolean("radio") == true &&
                    player.mediaItemCount - player.currentMediaItemIndex <= 2
                if (!needsMore) { radioJob?.cancel(); radioSeed = null }
                else if (player.playWhenReady && radioSeed != current.mediaId) {
                    radioJob?.cancel()
                    radioSeed = current.mediaId
                    radioJob = engineScope.launch {
                        val seed = adapter.decodeTrack(current.mediaId) ?: return@launch
                        try {
                            val related = try { withContext(Dispatchers.IO) { catalog.radio(seed) } }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) {
                                delay(4000)
                                if (exo.currentMediaItem != current || !exo.playWhenReady) return@launch
                                withContext(Dispatchers.IO) { catalog.radio(seed) }
                            }
                            if (exo.currentMediaItem != current) return@launch
                            val used = (0 until exo.mediaItemCount).mapTo(hashSetOf()) { adapter.decodeTrack(exo.getMediaItemAt(it).mediaId)?.id }
                            exo.addMediaItems(related.filter { used.add(it.id) }.take(15).map { it.mediaItem(adapter.toJson(it), radio = true) })
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { radioSeed = null }
                    }
                }
                if (player === session.player && events.containsAny(
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                    session.setMediaButtonPreferences(playbackButtons(player))
                }
                if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                    prefs.edit { putBoolean("shuffle", player.shuffleModeEnabled) }
                }
                if (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                    prefs.edit { putFloat(if (track?.isEpisode == true) "podcastSpeed" else "speed", player.playbackParameters.speed) }
                }
                if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED)) {
                    prefs.edit { putInt("repeat", player.repeatMode) }
                }
                if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(Player.EVENT_IS_PLAYING_CHANGED)) savePosition(player)
            }
        })
        return exo
    }
    private fun playbackButtons(player: Player): List<CommandButton> {
        val shuffled = player.shuffleModeEnabled
        val repeat = player.repeatMode
        val icon = when (repeat) {
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
            else -> CommandButton.ICON_REPEAT_OFF
        }
        val label = when (repeat) {
            Player.REPEAT_MODE_ONE -> "Repetir fila"
            Player.REPEAT_MODE_ALL -> "Desativar repetição"
            else -> "Repetir faixa"
        }
        return listOf(
            CommandButton.Builder(if (shuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE)
                .setDisplayName(if (shuffled) "Desativar aleatório" else "Ativar aleatório")
                .setSlots(CommandButton.SLOT_OVERFLOW).build(),
            CommandButton.Builder(icon)
                .setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE, nextRepeatMode(repeat))
                .setDisplayName(label).setSlots(CommandButton.SLOT_OVERFLOW).build()
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(timerListener)
        checkpoint(true)
        savePosition(session.player)
        settings.compatibility.value = false
        scope.cancel()
        session.player.release()
        session.release()
        super.onDestroy()
    }
}

internal fun nextRepeatMode(mode: Int): Int = when (mode) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
    Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
    else -> Player.REPEAT_MODE_OFF
}
