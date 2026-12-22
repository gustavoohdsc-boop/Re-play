package com.redento.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redento.data.*
import com.redento.domain.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val reason: String) : Load<Nothing>
}

internal suspend fun <T> attempt(call: suspend () -> T): Load<T> = try {
    Load.Ready(call())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Load.Failed(when (e) {
        is IllegalStateException, is IllegalArgumentException -> e.message.orEmpty()
        is com.yausername.youtubedl_android.YoutubeDLException -> "O extrator não conseguiu acessar esta mídia. Confira a conexão ou atualize o yt-dlp no Perfil."
        is IOException -> "Sem conexão ou serviço indisponível."
        else -> "Não foi possível concluir esta ação."
    })
}

data class SearchInput(val text: String = "", val kind: Kind = Kind.TRACK, val offline: Boolean = false)
data class PlayerState(
    val track: Track? = null, val nextTrack: Track? = null, val queue: List<Track> = emptyList(), val earlier: List<Track> = emptyList(), val lyrics: Load<Lyrics?> = Load.Busy,
    val duration: Float = 0f, val playing: Boolean = false, val buffering: Boolean = false, val canPause: Boolean = false,
    val repeatMode: Int = 0, val shuffle: Boolean = false, val speed: Float = 1f
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class MusicModel @Inject constructor(
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    val aiMix: AiMix,
    private val catalog: CommunityCatalog, private val spotify: SpotifyPlaylists, private val audio: AudioLibrary,
    val diagnostics: ListeningDiagnostics, private val library: Library, private val settings: Settings, val transport: Transport, private val account: AccountPlaylists, val downtify: Downtify
) : ViewModel() {
    private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.Eagerly, initial)
    val sound = settings.sound
    val compatibility = settings.compatibility
    fun adjustSound(value: SoundProfile, save: Boolean = true) = settings.adjustSound(value, save)
    val likes = library.likes.state(emptyList())
    val likedIds = likes.map { list -> list.mapTo(hashSetOf(), Track::id) }.state(emptySet<String>())
    val plays = library.plays.stateIn(viewModelScope,SharingStarted.WhileSubscribed(1500),emptyList())
    internal val unfinished = combine(plays, transport.episodePositions) { events, positions ->
        unfinishedEpisodes(events, positions)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(1500), emptyList())
    internal val recentPlays = library.recent.state(emptyList())
    private val tasteHistory = library.recommendationHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    internal val personalLists = combine(tasteHistory, likes) { rows, liked ->
        personalMusic(rows, liked, System.currentTimeMillis())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    internal val dailySeeds = combine(tasteHistory, likes) { rows, liked ->
        withContext(Dispatchers.Default) { dailyMixSeeds(rows, java.time.LocalDate.now().toEpochDay(), liked) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val historySize = library.uniqueTracks.stateIn(viewModelScope,SharingStarted.WhileSubscribed(1500),0)
    internal fun groupedHistory(dates:HistoryDates,limit:Int) = library.grouped(dates,limit)
    val favorites = library.favorites.state(emptyList())
    val follows = library.follows.state(emptyList())
    val playlists = library.playlists.state(emptyList())
    val history = library.history.state(emptyList())
    val unmetered = settings.unmetered.state(false)
    val reducedMotion = settings.reducedMotion.state(false)
    fun reduceMotion(value: Boolean) = action { settings.reduceMotion(value) }
    val skipSilence = settings.skipSilence.state(false)
    fun setSkipSilence(value: Boolean) = action { settings.setSkipSilence(value) }
    val originalAudio = settings.originalAudio.state(false)
    fun setOriginalAudio(value: Boolean) = action { settings.setOriginalAudio(value) }
    fun setUnmetered(value: Boolean) = action { settings.setUnmetered(value) }
    fun extension(track: Track) = audio.local(track)?.extension ?: "m4a"
    val theme = settings.theme.state(settings.lastTheme)
    val engines = catalog.engines
    val searchInput = MutableStateFlow(SearchInput())
    private val retry = MutableStateFlow(0)
    private val searches = SearchMemory(SystemClock::elapsedRealtime)
    val search = combine(searchInput, retry, engines.search, engines.revision) { input, tick, engine, revision ->
        val key = if (input.offline) null else SearchKey(input.text.trim(), input.kind, engine, revision)
        key to tick
    }.distinctUntilChanged().transformLatest { (key, _) ->
            if (key == null || key.query.isBlank()) { emit(Load.Ready(Results())); return@transformLatest }
            val local = if (key.kind == Kind.ARTIST) withContext(Dispatchers.Default) {
                artistSuggestions((recentPlays.value.map { it.track } + likes.value + downloads.value)
                    .mapNotNull { it.artistCard() }.filter { it.name.contains(key.query,true) },emptyList())
            } else emptyList()
            val cached = searches[key]
            val result = if (cached != null) Load.Ready(cached) else {
                if (local.isEmpty()) emit(Load.Busy) else emit(Load.Ready(Results(collections=local)))
                delay(if (key.query.length < 3) 350L else 190L)
                attempt { catalog.search(key.query, key.kind) }.also {
                    currentCoroutineContext().ensureActive()
                    if (it is Load.Ready) searches[key] = it.value
                }
            }
            if (local.isEmpty()) emit(result) else {
                val remote = (result as? Load.Ready)?.value?.collections.orEmpty()
                emit(Load.Ready(Results(collections=artistSuggestions(remote + local,emptyList()))))
            }
        }.state<Load<Results>>(Load.Ready(Results()))

    val releases = MutableStateFlow<Load<List<MusicCollection>>>(Load.Busy)
    internal val listeningPicks = combine(tasteHistory, likes) { history, liked ->
        listeningMixes(history, liked, System.currentTimeMillis())
    }
        .distinctUntilChanged().flowOn(Dispatchers.Default).stateIn(viewModelScope,SharingStarted.WhileSubscribed(1500),emptyList())
    val mixes = MutableStateFlow<Load<List<MusicCollection>>>(Load.Busy)
    val recommendations = MutableStateFlow<Load<List<MusicCollection>>>(Load.Ready(emptyList()))
    private var homeJob: Job? = null
    private var recommendationsJob: Job? = null
    val downloadJobs = audio.jobs.state(emptyList())
    val downloads = audio.offlineTracks.state(emptyList())
    val downloadedIds = audio.offlineIndex
    fun removeDownload(track: Track) = action { audio.remove(track) }
    fun jobTag(track: Track) = audio.jobTag(track)
    internal val transfers = downloadJobs.map(::downloadSections).flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DownloadSections())
    val downloadPauseUntil = audio.pauseUntil.transformLatest { deadline ->
        val remaining = deadline - System.currentTimeMillis()
        if (remaining > 0) {
            emit(deadline)
            delay(remaining)
        }
        emit(0L)
    }.state(0L)
    internal val activeTransfers = combine(downloadJobs, downloadPauseUntil) { jobs, deadline ->
        activeTransfersByTag(jobs, deadline > System.currentTimeMillis())
    }.distinctUntilChanged().flowOn(Dispatchers.Default).state(emptyMap())
    fun cancelDownload(id: UUID) = action { audio.cancel(id) }
    fun retryDownload(info: androidx.work.WorkInfo) = retryFailed(listOf(info))
    fun retryFailed(rows: List<androidx.work.WorkInfo>) = action {
        val count = audio.retry(rows)
        message.emit(if (count > 0) counted(count, "faixa voltou", "faixas voltaram") + " para a fila." else "Nenhuma faixa nova para reenviar. Confira as baixadas e a fila.")
    }
    fun download(track: Track) = action {
        val added = audio.enqueue(track)
        message.tryEmit(when {
            added > 0 -> "Download na Biblioteca → Baixadas."
            audio.indexed(track) -> "Faixa já disponível no aparelho."
            else -> "Download já está na fila."
        })
    }
    fun exportPlaylist(tracks: List<Track>, uri: android.net.Uri) = action {
        audio.exportPlaylist(tracks, uri)
        message.emit("Playlist e arquivos de áudio exportados.")
    }
    internal fun exportSelection(track: Track) = library.encode(track)
    internal fun exportAudio(selection: String, uri: android.net.Uri) = action {
        audio.export(library.decode(selection), uri)
        message.tryEmit("Áudio salvo na pasta escolhida.")
    }
    fun updateExtractor() = action {
        catalog.updateExtractor()
        message.tryEmit("Extrator atualizado.")
    }
    fun importLyrics(track: Track, uri: android.net.Uri) = action {
        audio.importLyrics(track, uri)
        retryLyrics()
    }
    val message = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val player = transport.state
    val nowPlayingId = player.map { it.track?.id }.distinctUntilChanged().state(null)
    init {
        viewModelScope.launch { library.writeErrors.collect { message.emit("Não foi possível salvar a escuta.") } }
        viewModelScope.launch { transport.errors.collect { message.emit(it) } }
        refreshHome()
        viewModelScope.launch {
            combine(recentPlays, follows, likes) { events, artists, liked -> Triple(events.firstOrNull { !it.track.isEpisode && artistName(it.track.artist).isNotBlank() }?.track, artists, liked.firstOrNull { !it.isEpisode }) }
                .distinctUntilChanged().collect { refreshRecommendations() }
        }
    }

    fun refreshHome() {
        homeJob?.cancel()
        releases.value = Load.Busy
        mixes.value = Load.Busy
        homeJob = viewModelScope.launch {
            launch { releases.value = attempt { catalog.releases() } }
            launch { mixes.value = attempt { catalog.mixes() } }
        }
    }

    fun refreshRecommendations() {
        recommendationsJob?.cancel()
        val recent = recentPlays.value.asSequence().map { it.track }.filter { !it.isEpisode && artistName(it.artist).isNotBlank() }.take(50).toList()
        val seed = recent.firstOrNull() ?: likes.value.firstOrNull { !it.isEpisode && artistName(it.artist).isNotBlank() }
        val followed = follows.value.map { it.name }
        val name = seed?.let { artistName(it.artist) } ?: followed.firstOrNull()
        if (name == null) { recommendations.value = Load.Ready(emptyList()); return }
        val excluded = followed + name
        recommendationsJob = viewModelScope.launch {
            recommendations.value = Load.Busy
            delay(450)
            val related = (attempt { catalog.artists(name,true) } as? Load.Ready)?.value.orEmpty()
            var choices = artistSuggestions(related,excluded)
            if (choices.isEmpty()) {
                val songs = (attempt {
                    if (seed != null && seed.id.startsWith("yt:")) catalog.radio(seed)
                    else catalog.search(name,Kind.TRACK).tracks
                } as? Load.Ready)?.value.orEmpty()
                choices = artistSuggestions(songs.mapNotNull { it.artistCard() },excluded)
            }
            recommendations.value = if (choices.isEmpty()) Load.Failed("Sem sugestões para $name no momento.")
                else Load.Ready(choices)
        }
    }

    private suspend fun online() = withContext(Dispatchers.IO) {
        appContext.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
    }

    suspend fun details(kind: Kind, id: String, source: String): Details {
        if (source == "personal") return withContext(Dispatchers.Default) {
            val selection = personalMusic(library.plays.first(), library.likes.first(), System.currentTimeMillis())
                .firstOrNull { it.collection.id == id } ?: error("Essa seleção mudou. Confira seus mixes no Início.")
            if (online()) selection else {
                val ids = downloads.value.mapTo(hashSetOf()) { it.id }
                val tracks = selection.tracks.filter { it.id in ids }
                check(tracks.isNotEmpty()) { "Conecte-se para ouvir esta seleção." }
                selection.copy(tracks = tracks)
            }
        }
        if (isPodcastMix(source, id)) {
            val connected = online()
            return podcastMix(library.plays.first(), likes.value, downloads.value,
                java.time.LocalDate.now().toEpochDay(), connected)
        }
        return musicDetails(kind, id, source)
    }

    private suspend fun musicDetails(kind: Kind, id: String, source: String): Details = when (source) {
        "daily" -> {
            if (!online()) {
                val songs = offlineMusic(downloads.value, java.time.LocalDate.now().toEpochDay())
                check(songs.isNotEmpty()) { "Sem músicas baixadas. Conecte-se para montar o mix." }
                Details(MusicCollection(id, Kind.PLAYLIST, MUSIC_MIX_TITLE, songs.first().art), songs)
            } else onlineMusic(id)
        }
        "mix" -> if (id.startsWith("artist-")) artistMix(id) else {
            val mix = catalog.mix(id)
            mix.copy(tracks = mix.tracks.filterNot { it.isEpisode }.distinctBy { it.id })
        }
        "local" -> {
            val list = requireNotNull(library.playlist(id)) { "Playlist removida." }
            Details(MusicCollection(id, Kind.PLAYLIST, list.title, ""), emptyList())
        }
        else -> artistOrCatalog(kind, id)
    }

    private suspend fun artistMix(id: String): Details = withContext(Dispatchers.Default) {
        // Saved mixes stay playable after the artist leaves the home ranking.
        val name = artistFromId(id)
        val local = if (!online()) {
            audio.offlineTracks.first().filter { !it.isEpisode && artistName(it.artist).equals(name, true) }
        } else null
        val seeds = local ?: artistSeeds(name, library.recommendationHistory.first(), library.likes.first())
        val card = MusicCollection(id, Kind.PLAYLIST, name, seeds.firstOrNull()?.art.orEmpty(), "Mix de artista")
        if (local != null) {
            check(local.isNotEmpty()) { "Conecte-se para ouvir este mix." }
            return@withContext Details(card, local)
        }
        val seed = seeds.firstOrNull { it.id.startsWith("yt:") }
        val related = seed?.let {
            (attempt { catalog.radio(it) } as? Load.Ready)?.value
        }.orEmpty().filterNot { it.isEpisode }
        val suggestions = related.ifEmpty {
            (attempt { catalog.mix(name) } as? Load.Ready)?.value?.tracks.orEmpty()
        }
        val tracks = mixTracks(seeds, suggestions)
        check(tracks.isNotEmpty()) { "Não foi possível montar o mix agora. Tente novamente." }
        Details(card, tracks)
    }

    private suspend fun onlineMusic(id: String): Details {
        val seeds = withContext(Dispatchers.Default) {
            dailyMixSeeds(library.plays.first(), java.time.LocalDate.now().toEpochDay(), library.likes.first())
        }
        val discovery = coroutineScope {
            seeds.map { seed ->
                async {
                    val related = (attempt { catalog.radio(seed) } as? Load.Ready)?.value.orEmpty()
                    listOf(seed) + related.filterNot { it.isEpisode }.take(10)
                }
            }.awaitAll()
        }
        val tracks = (0 until (discovery.maxOfOrNull { it.size } ?: 0))
            .flatMap { index -> discovery.mapNotNull { it.getOrNull(index) } }.distinctBy { it.id }
        val songs = tracks.ifEmpty {
            val local = (likes.value + downloads.value).filterNot { it.isEpisode }.distinctBy { it.id }
            val day = java.time.LocalDate.now().toEpochDay()
            if (local.isNotEmpty()) local.shuffled(kotlin.random.Random(day)).take(25)
            else catalog.mix(styles.random(kotlin.random.Random(day))).tracks.filterNot { it.isEpisode }
        }
        return Details(MusicCollection(id, Kind.PLAYLIST, MUSIC_MIX_TITLE, songs.firstOrNull()?.art.orEmpty()), songs)
    }

    private suspend fun artistOrCatalog(kind: Kind, id: String): Details {
        return if (kind == Kind.ARTIST && id.startsWith("artist-")) {
            val name = artistFromId(id)
            val local = withContext(Dispatchers.Default) {
                (library.plays.first().asSequence().map { it.track } + likes.value + downloads.value)
                    .filter { !it.isEpisode && artistName(it.artist).equals(name, true) }.distinctBy { it.id }.toList()
            }
            val online = attempt { catalog.search(name,Kind.TRACK).tracks }
            val songs = (local + (online as? Load.Ready)?.value.orEmpty().filter { artistName(it.artist).equals(name,true) }).distinctBy { it.id }
            if (songs.isEmpty() && online is Load.Failed) error(online.reason)
            Details(MusicCollection(id,kind,name,songs.firstOrNull()?.art.orEmpty()),songs)
        } else catalog.detail(kind, id)
    }

    suspend fun prepareVisibleSongs(songs: List<Track>) = withContext(Dispatchers.IO) {
        for (song in songs) {
            ensureActive()
            if (audio.local(song) == null) {
                try { prepareAfterCooldown(audio.pauseUntil) { catalog.stream(song) } }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Tapping the song can retry transient failures. */ }
            }
        }
    }

    fun members(id: String) = library.members(id)
    fun retrySearch() { retry.update { it + 1 } }
    fun rememberSearch() {
        if (searchInput.value.offline) return
        val text = searchInput.value.text.trim()
        if (text.isNotEmpty()) action { library.remember(text) }
    }

    fun clearSearches() { action { library.clearSearches() } }

    fun like(track: Track) = action { library.like(track) }
    fun favorite(collection: MusicCollection, source: String) = action { library.favorite(collection, source) }
    fun follow(collection: MusicCollection) = action {
        val existing = follows.value.find { it.id == collection.id || artistName(it.name).equals(artistName(collection.name),true) }
        library.follow(collection.copy(id=existing?.id ?: collection.id,name=artistName(collection.name)))
    }
    val importLink = MutableStateFlow<String?>(null)
    data class SyncPreview(val details: Details, val changes: PlaylistChanges, val download: Boolean, val open: Boolean)
    val syncPreview = MutableStateFlow<SyncPreview?>(null)
    fun usesGoogle(id: String) = settings.fromGoogle(id.removePrefix("import-"))
    fun syncGoogle(token: String, list: MusicCollection) {
        val remote = list.copy(id = list.id.removePrefix("import-"))
        importBatch(false,false) { Details(remote,account.tracks(token,remote)) }
    }
    fun syncList(id: String) {
        val origin = id.removePrefix("import-")
        when {
            origin.startsWith("spotify:") -> importPublic("spotify:playlist:" + origin.removePrefix("spotify:"), false, false)
            supportedPlaylist(origin) -> importPublic("https://music.youtube.com/playlist?list=$origin", false, false)
            else -> message.tryEmit("Reimporte a lista pela fonte original para comparar as faixas.")
        }
    }
    fun acceptSync(preview: SyncPreview, removeAbsent: Boolean) {
        if (!syncPreview.compareAndSet(preview, null)) return
        action {
            val id = library.applySync(preview.details, preview.changes, removeAbsent)
            if (preview.download) audio.downloadPlaylist(id)
            if (preview.open) importedPlaylist.emit(preview.details.collection.copy(id = id))
            message.emit("Playlist atualizada.")
        }
    }
    suspend fun freeBytes() = withContext(Dispatchers.IO) { audio.freeBytes() }
    val importing = MutableStateFlow(false)
    val googleLists = MutableStateFlow<Load<List<MusicCollection>>?>(null)
    private var googleToken: String? = null
    private var listJob: Job? = null
    fun loadGoogle(token: String) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
        googleToken = token
        googleLists.value = Load.Busy
        googleLists.value = attempt { account.lists(token) }
    }
    }
    fun closeGoogle() { listJob?.cancel(); googleToken = null; googleLists.value = null }
    fun importGoogle(list: MusicCollection, download: Boolean) {
        val token = googleToken ?: return
        closeGoogle()
        importBatch(download, open = true) {
            val tracks = account.tracks(token, list)
            if (tracks.isNotEmpty()) settings.rememberGoogle(list.id)
            Details(list, tracks)
        }
    }
    fun sendToServer(link: String) = action {
        val count = downtify.submit(link)
        message.emit(if (count == 0) "As faixas já estão no servidor." else counted(count, "faixa enviada", "faixas enviadas") + " ao servidor.")
    }
    val importedPlaylist = MutableSharedFlow<MusicCollection>()
    fun importSpotifyFromServer(id: String, download: Boolean) = importBatch(download, open = true) { downtify.spotifyPlaylist(id) }
    fun importPublic(link: String, download: Boolean, open: Boolean = true) {
        importBatch(download, open) {
            val youtubeId = playlistFromLink(link)
            if (youtubeId != null) catalog.fullPlaylist(youtubeId) else spotify.read(link)
        }
    }
    private fun importBatch(download: Boolean = true, open: Boolean = false, fetch: suspend () -> Details) {
        if (importing.value) return
        importing.value = true
        action {
            try {
                val details = fetch()
                check(details.tracks.isNotEmpty()) { "Playlist vazia, privada ou indisponível." }
                val existingId = "import-" + details.collection.id
                if (library.playlist(existingId) != null) {
                    val changes = playlistChanges(library.members(existingId).first(), details.tracks)
                    syncPreview.value = SyncPreview(details, changes, download, open)
                    return@action
                }
                val id = library.importPlaylist(details)
                if (open) importedPlaylist.emit(details.collection.copy(id = id))
                if (download) audio.downloadPlaylist(id)
                val count = details.tracks.size
                val suffix = if (download) " Downloads solicitados." else ""
                message.emit("Playlist salva com ${songCount(count)}.$suffix")
            } finally { importing.value = false }
        }
    }
    fun saveServerList(name: String, listId: String, tracks: List<Track>) = importBatch {
        Details(MusicCollection(listId, Kind.PLAYLIST, name, ""), tracks)
    }
    fun batchLocal(id: String) = action { audio.downloadPlaylist(id); message.emit("Downloads solicitados.") }
    class Undo(val text: String, val revert: () -> Unit)
    val undo = MutableSharedFlow<Undo>(extraBufferCapacity = 4)
    fun newList(name: String, first: Track? = null) = action {
        val title = name.trim()
        if (title.isEmpty()) return@action
        val id = library.newPlaylist(title)
        if (first != null) {
            library.addToPlaylist(id, first)
            message.tryEmit("Faixa adicionada a “$title”.")
        }
    }
    fun renameList(id: String, name: String, done: () -> Unit) = action {
        val title = name.trim()
        if (title.isNotEmpty()) { library.renamePlaylist(id, title); done() }
    }
    fun addToList(id: String, track: Track) = action {
        val added = library.addToPlaylist(id, track)
        message.tryEmit(if (added) "Faixa adicionada à playlist." else "Essa faixa já está na playlist.")
    }
    fun removeFromList(id: String, track: Track) = action {
        val member = library.removeFromPlaylist(id, track) ?: return@action
        undo.emit(Undo("Faixa removida da playlist.") { action { library.restoreMember(member) } })
    }
    fun deleteList(id: String) = action { library.deletePlaylist(id) }
    fun setTheme(value: String) = action { settings.theme(value) }
    fun clearCache(clearImages: suspend () -> Unit) = action {
        withContext(Dispatchers.IO) { catalog.clearCache(); clearImages() }
        searches.clear()
        message.tryEmit("Cache de capas, buscas e áudio limpo.")
    }

    suspend fun export() = library.export()
    suspend fun restore(input: okio.BufferedSource) = library.restore(input)

    fun start(track: Track, queue: List<Track>? = null) = transport.start(track, queue)
    fun enqueue(track: Track) = enqueue(listOf(track))
    fun enqueue(tracks: List<Track>) {
        transport.add(tracks)
        message.tryEmit("Adicionado à fila.")
    }
    fun next() = transport.next()
    fun retryLyrics() = transport.lyrics(refresh=true)
    override fun onCleared() { transport.close() }

    private fun action(block: suspend () -> Unit) = viewModelScope.launch {
        val result = attempt(block)
        if (result is Load.Failed) message.emit(result.reason)
    }
}
