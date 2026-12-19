package com.redento.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.R
import com.redento.data.Podcasts
import com.redento.data.Show
import com.redento.domain.*

@Composable
internal fun PodcastScreen(model: MusicModel, mix: () -> Unit, back: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var selection by rememberSaveable { mutableStateOf<Array<String>?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    val results = key(submitted, retry) {
        produceState<Load<List<Show>>>(Load.Busy) { value = attempt { Podcasts.search(submitted) } }.value
    }
    val unfinished by model.unfinished.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    val offline = remember(downloads) { downloads.filter { it.isEpisode } }
    val list = rememberLazyListState()
    LaunchedEffect(submitted) { list.scrollToItem(0) }
    fun search() {
        focus.clearFocus()
        if (submitted == input.trim()) retry++ else submitted = input.trim()
    }
    fun close() { if (selection != null) selection = null else back() }
    BackHandler(selection != null) { close() }
    Column(Modifier.fillMaxSize()) {
        PageHeader("Podcasts", ::close)
        AnimatedContent(selection, label = "Programa") { chosen ->
            if (chosen != null) {
                EpisodeList(Show(chosen[0], chosen[1], chosen[2], chosen[3]), model)
            } else LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    PodcastBanner("No seu tempo", when (offline.size) {
                        0 -> "Procure um programa ou ouça offline."
                        1 -> "1 episódio disponível offline"
                        else -> "${offline.size} episódios disponíveis offline"
                    })
                    OutlinedTextField(input, { input = it.take(100) },
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        placeholder = { Text("Buscar programas") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        shape = CircleShape, trailingIcon = {
                            IconButton(::search) { Glyph(R.drawable.ic_search, "Buscar podcasts") }
                        })
                    if (submitted.isNotEmpty()) TextButton({
                        input = ""; submitted = ""
                    }, Modifier.padding(start = 12.dp)) { Text("Limpar busca") }
                }
                if (submitted.isBlank() && unfinished.isNotEmpty()) {
                    item { Section("Continuar ouvindo") }
                    items(unfinished, key = { "resume-" + it.track.id }) { (track, position) ->
                        val player by model.transport.state.collectAsStateWithLifecycle()
                        val active = player.track?.id == track.id
                        val pause = active && player.canPause
                        ListItem(
                            content = { Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                val total = if (track.seconds > 0) " de " + playbackTime(track.seconds.toFloat()) else ""
                                Text(playbackTime(position / 1000f) + total + " · " + track.artist,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = { Cover(track.art, Modifier.size(48.dp), track.artist) },
                            trailingContent = {
                                if (pause) Glyph(R.drawable.ic_pause, "Pausar")
                                else Glyph(R.drawable.ic_play, "Retomar")
                            },
                            modifier = Modifier.clickable {
                                if (active) model.transport.toggle() else model.start(track)
                            })
                    }
                }
                if (submitted.isBlank()) item { DailyMix(podcastMixCard(), emptyList(), mix) }
                if (submitted.isBlank() && offline.isNotEmpty()) {
                    item { Section("Episódios baixados") }
                    items(offline, key = { it.id }) { track ->
                        TrackRow(track, model) { model.transport.startOffline(listOf(track)) }
                    }
                }
                item {
                    Section(if (submitted.isBlank()) "Para conhecer" else "Programas")
                    LoadContent(results, { retry++ }) {
                        if (it.isEmpty()) Empty("Nenhum programa encontrado.")
                    }
                }
                items((results as? Load.Ready)?.value.orEmpty(), key = { it.feed }) { show ->
                    ListItem(
                        content = { Text(show.name, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(show.author, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Cover(show.art, Modifier.size(62.dp), show.name) },
                        trailingContent = { Glyph(R.drawable.ic_next, null) },
                        modifier = Modifier.clickable {
                            focus.clearFocus()
                            selection = arrayOf(show.name, show.author, show.feed, show.art)
                        })
                }
                item {
                    Text("Busca via Apple Podcasts · Áudio dos feeds RSS dos programas",
                        Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PodcastBanner(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        .background(ink, RoundedCornerShape(26.dp))
        .padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = petal, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        }
        MotionArt(MotionStyle.VOICE, Modifier.size(80.dp), petal, continuous = false)
    }
}

@Composable
private fun EpisodeList(show: Show, model: MusicModel) {
    var retry by remember { mutableIntStateOf(0) }
    val episodes = key(show.feed, retry) {
        produceState<Load<List<Track>>>(Load.Busy) { value = attempt { Podcasts.episodes(show) } }.value
    }
    val saved by model.downloadedIds.collectAsStateWithLifecycle()
    val jobs by model.activeTransfers.collectAsStateWithLifecycle()
    val feed = (episodes as? Load.Ready)?.value.orEmpty()
    var query by rememberSaveable(show.feed) { mutableStateOf("") }
    var onlySaved by rememberSaveable(show.feed) { mutableStateOf(false) }
    var shortest by rememberSaveable(show.feed) { mutableStateOf(false) }
    val index = remember(feed) { QueueSearch(feed) }
    val visible = remember(index, query, onlySaved, saved, shortest) {
        val rows = index.matches(query).map { it.value }.filter { !onlySaved || it in saved }
        offlineSelection(rows, OfflineKind.ALL, shortest)
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            PodcastBanner(show.name, "Episódios recentes")
            LoadContent(episodes, { retry++ }) {
                if (it.isEmpty()) Empty("Este feed não oferece episódios com áudio HTTPS.")
            }
        }
        if (feed.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("Buscar neste programa") })
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(onlySaved, { onlySaved = !onlySaved }, { Text("Baixados") })
                    FilterChip(shortest, { shortest = !shortest }, { Text("Mais curtos") })
                    if (onlySaved || shortest || query.isNotEmpty()) TextButton({
                        query = ""; onlySaved = false; shortest = false
                    }) {
                        Text("Limpar filtros")
                    }
                }
                if (visible.isEmpty()) Text("Nenhum episódio corresponde aos filtros.")
            }
        }
        items(visible, key = { it.id }) { track ->
            val local = track in saved
            val job = jobs[remember(track.id) { model.jobTag(track) }]
            ListItem(
                content = { Text(track.title, maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                supportingContent = {
                    val length = if (track.seconds > 0) playbackTime(track.seconds.toFloat()) else "Áudio"
                    Text(length + when {
                        local -> " · Baixado"
                        job?.running == true -> " · Baixando"
                        job != null -> " · Na fila de downloads"
                        else -> ""
                    })
                },
                leadingContent = { FilledTonalIconButton({ model.start(track, emptyList()) }) {
                    Glyph(R.drawable.ic_play, "Reproduzir ${track.title}")
                } },
                trailingContent = {
                    when {
                        local -> Glyph(R.drawable.ic_check, "Disponível offline")
                        job != null -> TextButton({ model.cancelDownload(job.id) }) { Text("Cancelar") }
                        else -> IconButton({ model.download(track) }) { Glyph(R.drawable.ic_download,"Baixar episódio") }
                    }
                },
                modifier = Modifier.clickable { model.start(track, emptyList()) })
        }
    }
}
