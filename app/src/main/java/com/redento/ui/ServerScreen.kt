package com.redento.ui

import androidx.core.net.toUri
import androidx.compose.foundation.clickable
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.data.ServerJob
import com.redento.domain.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ServerScreen(model: MusicModel, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source = model.downtify
    val account by source.account.collectAsStateWithLifecycle()
    var address by rememberSaveable { mutableStateOf(account?.address.orEmpty()) }
    var code by remember { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    val songs by produceState<Load<List<Track>>>(Load.Busy, account, revision) {
        value = Load.Busy
        if (account != null) value = attempt { source.library() }
    }
    val playlists by produceState<Load<List<com.redento.data.ServerPlaylist>>>(Load.Busy, account, tab, revision) {
        if (account != null && tab == 2) value = attempt { source.playlists() }
    }
    var selected by remember(account) { mutableStateOf<String?>(null) }
    val jobs by produceState<Load<List<ServerJob>>>(Load.Busy, account, tab, revision) {
        if (account != null && tab == 1) {
            value = Load.Busy
            while (true) { value = attempt { source.jobs() }; delay(10_000) }
        }
    }
    fun run(task: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                notice = when (val result = attempt(task)) {
                    is Load.Ready -> result.value
                    is Load.Failed -> result.reason
                    else -> ""
                }
            } finally { busy = false }
        }
    }
    fun pair() = run { source.pair(address, code); code = ""; "Servidor conectado." }
    val localNetwork = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { pair() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item { PageHeader("Downtify", back) }
        if (account == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pareie seu servidor para ouvir a biblioteca e baixar músicas por link.")
                    OutlinedTextField(address, { address = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Endereço do servidor") },
                        supportingText = { Text(if (address.trim().startsWith("http://")) "HTTP envia o código pela rede local. Use em uma rede de confiança." else "Endereço HTTPS ou IP local com porta") })
                    OutlinedTextField(code, { code = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Código de pareamento") }, supportingText = { Text("No Downtify, abra Configurações → Apps → Parear celular.") })
                    PinkButton({
                        if (android.os.Build.VERSION.SDK_INT >= 37 &&
                            context.checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            localNetwork.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
                        else pair()
                    },
                        enabled = !busy && code.isNotBlank() && address.isNotBlank()) { Text("Parear celular") }
                }
            }
        } else {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(account!!.user, style = MaterialTheme.typography.titleLarge)
                    Text(account!!.address, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(input, { input = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Link de faixa, álbum ou playlist") }, supportingText = { Text("Spotify, Deezer, SoundCloud ou YouTube Music") })
                    PinkButton({ run {
                        val count = source.submit(input)
                        input = ""; tab = 1; revision++
                        if (count == 0) "As faixas já estão no servidor." else com.redento.domain.counted(count, "faixa enviada", "faixas enviadas") + " ao servidor."
                    } }, enabled = !busy && input.isNotBlank()) { Text("Baixar no servidor") }
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                TextButton({
                    val url = (account?.address ?: address).trim().toUri()
                    if (url.scheme in listOf("https", "http") && !url.host.isNullOrBlank()) {
                        try { CustomTabsIntent.Builder().build().launchUrl(context, url) }
                        catch (_: android.content.ActivityNotFoundException) { notice = "Instale um navegador para abrir o painel." }
                    } else notice = "Informe o endereço do servidor para abrir o painel."
                }, enabled = address.isNotBlank() || account != null) { Text("Abrir painel completo") }
                if (account != null) TextButton({ source.disconnect(); notice = "Celular desconectado." }) { Text("Desconectar") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (notice.isNotBlank()) Text(notice, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
        if (account != null) {
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterOption("Biblioteca", tab == 0) { tab = 0 }
                    FilterOption("Playlists", tab == 2) { tab = 2; selected = null }
                    FilterOption("Fila do servidor", tab == 1) { tab = 1 }
                    TextButton({ revision++ }) { Text("Atualizar") }
                }
            }
            if (tab == 0) when (val result = songs) {
                is Load.Ready -> {
                    if (result.value.isEmpty()) item { Empty("A biblioteca do servidor está vazia.") }
                    itemsIndexed(result.value, key = { _, t -> t.id }) { index, t ->
                        TrackRow(t, model) { model.transport.startAt(result.value, index) }
                    }
                }
                else -> item { LoadContent(result, { revision++ }) {} }
            } else if (tab == 2) {
                val tracksState = songs
                val listState = playlists
                if (listState is Load.Ready && tracksState is Load.Ready) {
                    val current = listState.value.firstOrNull { it.name == selected }
                    if (current == null) {
                        if (listState.value.isEmpty()) item { Empty("Nenhuma playlist no servidor.") }
                        items(listState.value) { playlist ->
                            ListItem(content = { Text(playlist.name) }, supportingContent = { Text(com.redento.domain.songCount(playlist.ids.size)) },
                                modifier = Modifier.clickable { selected = playlist.name })
                        }
                    } else {
                        val byId = tracksState.value.associateBy { it.id }
                        val members = current.ids.mapNotNull(byId::get)
                        item {
                            Section(current.name)
                            Row(Modifier.padding(horizontal = 12.dp)) {
                                TextButton({ selected = null }) { Text("Ver playlists") }
                                TextButton({ model.saveServerList(current.name, "downtify-${account!!.id}-${current.name}", members) },
                                    enabled = members.isNotEmpty()) { Text("Baixar no celular") }
                            }
                        }
                        itemsIndexed(members) { i, t -> TrackRow(t, model) { model.transport.startAt(members, i) } }
                    }
                } else item {
                    if (tracksState !is Load.Ready) LoadContent(tracksState, { revision++ }) {}
                    else LoadContent(listState, { revision++ }) {}
                }
            } else when (val result = jobs) {
                is Load.Ready -> {
                    if (result.value.isEmpty()) item { Empty("Nenhum download na fila do servidor.") }
                    items(result.value) { job ->
                        val label = when (job.status) { "error" -> "Falhou"; "done" -> "Concluído"
                            "queued" -> "Na fila"; "downloading" -> "Baixando"; else -> job.status }
                        ListItem(content = { Text(job.title) }, supportingContent = { Text(listOf(label,job.message).filter(String::isNotBlank).joinToString(" · ")) })
                    }
                }
                else -> item { LoadContent(result, { revision++ }) {} }
            }
        }
    }
}
