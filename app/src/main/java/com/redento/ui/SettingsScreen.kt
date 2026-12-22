package com.redento.ui

import androidx.core.net.toUri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.selection.toggleable

import okio.source
import okio.buffer

import com.redento.data.Engine
import com.redento.data.Quality
import com.redento.data.serverOrigin
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsScreen(model: MusicModel, server: () -> Unit, about: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme by model.theme.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }

    fun document(success: String, task: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                val result = attempt(task)
                model.message.tryEmit(if (result is Load.Failed) result.reason else success)
            } finally {
                busy = false
            }
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) document("Backup exportado.") {
            val json = model.export()
            withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openOutputStream(uri)) { "Não foi possível abrir o arquivo." }
                    .bufferedWriter().use { it.write(json) }
            }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) document("Backup importado.") {
            withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)) { "Não foi possível abrir o arquivo." }
                    .source().buffer().use { model.restore(it) }
            }
        }
    }

    LazyColumn {
        item { PageHeader("Perfil")
            CollectionSummary(model) }

        item { Section("Aparência") }
        if (theme == "Rosa") item {
            Text("O tema Rosa acompanha o modo claro ou escuro do aparelho.",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf("Claro", "Escuro", "Rosa", "Dinâmico", "OLED") + if (android.os.Build.VERSION.SDK_INT >= 31) listOf("Material You") else emptyList()).forEach { value ->
                    FilterOption(if (value == "Dinâmico") "Sistema" else value, theme == value) { model.setTheme(value) }
                }
            }
        }
        item {
            val reduced = LocalReduceMotion.current
            ListItem(content = { Text("Reduzir movimento") },
                supportingContent = { Text("Pausa discos e ondas e simplifica a troca de abas.") },
                trailingContent = { Switch(reduced, onCheckedChange = null) },
                modifier = Modifier.toggleable(reduced, role = androidx.compose.ui.semantics.Role.Switch) {
                    model.reduceMotion(it)
                })
        }
        item { Section("Descoberta e áudio") }
        item { AiSettings(model) }
        item { EngineSettings(model) }
        item {
            ListItem(content = { Text("Atualizar yt-dlp") }, supportingContent = { Text("Tente isto se as músicas pararem de abrir.") },
                modifier = Modifier.clickable { model.updateExtractor() })
        }
        item { Section("Reprodução") }
        item { SoundSettings(model) }
        item {
            val skip by model.skipSilence.collectAsStateWithLifecycle()
            ListItem(content = { Text("Pular silêncios") }, trailingContent = {
                Switch(skip, model::setSkipSilence)
            })
        }
        item {
            val playback by model.player.collectAsStateWithLifecycle()
            var show by remember { mutableStateOf(false) }
            Box {
                ListItem(content = { Text("Velocidade") }, trailingContent = { Text(com.redento.domain.speedLabel(playback.speed)) },
                    modifier = Modifier.clickable { show = true })
                DropdownMenu(show, { show = false }) {
                    listOf(.75f, 1f, 1.25f, 1.5f, 2f).forEach { value ->
                        DropdownMenuItem({ Text(com.redento.domain.speedLabel(value)) }, { model.transport.speed(value); show = false })
                    }
                }
            }
        }
        item { Section("Downloads") }
        item {
            val unmetered by model.unmetered.collectAsStateWithLifecycle()
            ListItem(content = { Text("Somente em rede sem franquia") },
                supportingContent = { Text("Novos downloads aguardam Wi-Fi ou outra rede sem medição.") },
                trailingContent = { Switch(unmetered, { model.setUnmetered(it) }) })
        }
        item {
            val original by model.originalAudio.collectAsStateWithLifecycle()
            ListItem(content = { Text("Áudio original em faixas avulsas") },
                supportingContent = { Text(if (original) "Mantém o formato de áudio oferecido pela fonte." else "Faixas avulsas em M4A. Playlists usam o melhor áudio disponível.") },
                trailingContent = { Switch(original, { model.setOriginalAudio(it) }) })
        }
        item { ListItem(content = { Text("Servidor Downtify") }, supportingContent = { Text("Biblioteca, importação de links e fila do servidor") },
            modifier = Modifier.clickable(onClick = server)) }
        item { Section("Dados locais") }
        item { DiagnosticTools(model) }
        item {
            ListItem(content = { Text("Limpar cache de capas, buscas e áudio") },
                modifier = Modifier.clickable {
                    model.clearCache {
                        val images = SingletonImageLoader.get(context)
                        images.memoryCache?.clear()
                        images.diskCache?.clear()
                    }
                })
        }
        item {
            ListItem(content = { Text("Exportar dados em JSON") },
                supportingContent = { Text("Inclui histórico e posições dos podcasts. Os áudios baixados ficam no aparelho.") },
                modifier = Modifier.clickable(enabled = !busy) { export.launch("re-play-backup.json") })
        }
        item {
            ListItem(content = { Text("Importar dados de JSON") },
                supportingContent = { Text("Mescla o backup com seus dados locais.") },
                modifier = Modifier.clickable(enabled = !busy) { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
        }
        if (busy) item { LoadContent(Load.Busy) {} }
        item { AppUpdates() }
        item { ListItem(content = { Text("Sobre") }, modifier = Modifier.clickable(onClick = about)) }
    }
}

@Composable
internal fun AboutScreen(back: () -> Unit) {
    val context = LocalContext.current
    val sources = listOf(
        Triple("Re-play", "Código-fonte e licença", com.redento.domain.PROJECT_URL),
        Triple("yt-dlp", "Busca e download de áudio", "https://github.com/yt-dlp/yt-dlp"),
        Triple("NewPipe Extractor", "Busca e áudio online · GPLv3+", "https://github.com/TeamNewPipe/NewPipeExtractor"),
        Triple("ytmusicapi", "Busca de faixas no YouTube Music", "https://github.com/sigma67/ytmusicapi"),
        Triple("youtubedl-android", "Motor de extração para Android", "https://github.com/JunkFood02/youtubedl-android"),
        Triple("YouTube Music", "Letra da gravação e legendas quando disponíveis", "https://music.youtube.com"),
        Triple("BetterLyrics", "Apenas letras em cache público. Outras exigem chave.", "https://github.com/better-lyrics/better-lyrics"),
        Triple("Piped", "Servidor opcional de música", "https://github.com/TeamPiped/Piped"),
        Triple("Invidious", "Servidor opcional de música", "https://github.com/iv-org/invidious"),
        Triple("LRCLIB", "Letras e sincronização por faixa", "https://lrclib.net"),
        Triple("AndroidX Media3", "Reprodução e controles de mídia", "https://github.com/androidx/media"),
        Triple("Downtify", "Referência para importação de playlists e gerenciamento de downloads", "https://github.com/henriquesebastiao/downtify")
    )
    LazyColumn {
        item { PageHeader("Sobre o Re-play", back) }
        item { ListItem(content = { Text("Desenvolvimento") }, supportingContent = { Text("Projeto de gustavoohdsc-boop, com assistência de IA na programação, no design e nos testes. Distribuído sob a GPLv3.") }) }
        item { AppUpdates() }
        item { Section("Fontes e créditos") }
        sources.forEach { (name, summary, url) ->
            item {
                ListItem(content = { Text(name) }, supportingContent = { Text(summary) },
                    modifier = Modifier.clickable {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                        catch (_: ActivityNotFoundException) {
                            android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
                        }
                    })
            }
        }
    }
}

@Composable
private fun EngineSettings(model: MusicModel) {
    val engines = model.engines
    val search by engines.search.collectAsStateWithLifecycle()
    val audio by engines.audio.collectAsStateWithLifecycle()
    val notice by engines.notice.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    ListItem(content ={Text("Fontes de música")},
        supportingContent={Text("Busca: ${search.label}. Áudio: ${audio.label}.")},
        trailingContent={Glyph(com.redento.R.drawable.ic_next,null)},
        modifier=Modifier.clickable { expanded=true })
    if(!expanded) return
    val history by engines.activity.collectAsStateWithLifecycle()
    val quality by engines.quality.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var configure by remember { mutableStateOf<Engine?>(null) }
    val searching=tab==0
    val selected=if(searching) search else audio
    AlertDialog(onDismissRequest={expanded=false},title={Text("Fontes de música")},text={
        Column {
            FilterRail(listOf("Busca","Áudio","Histórico"),tab){ tab=it }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if(tab==2){
                    Text("Últimas 12 tentativas neste aparelho",style=MaterialTheme.typography.labelMedium)
                    Text(history.ifBlank { "O histórico aparece após a primeira consulta." },style=MaterialTheme.typography.bodySmall)
                } else {
                    if(!searching) {
                        GroupLabel("Qualidade online")
                        FilterRail(Quality.entries.map { it.label },quality.ordinal){ engines.quality(Quality.entries[it]) }
                        Text("Preferência de bitrate conforme disponibilidade. O cache de áudio usa até 128 MB.",style=MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(12.dp))
                    GroupLabel("Fonte preferida")
                    Engine.entries.filter { searching || it.audioSupported }.forEach { mode ->
                        Row(Modifier.fillMaxWidth().selectable(selected==mode,
                            role=androidx.compose.ui.semantics.Role.RadioButton,
                            onClick={ if(mode.server) configure=mode else engines.choose(searching,mode) }).heightIn(min=48.dp),
                            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected==mode,null)
                            Text(mode.label+if(mode.bridge) " · ponte" else if(mode.server) " · servidor" else "",Modifier.padding(start=10.dp))
                        }
                    }
                    Text("O automático tenta outras fontes se uma falhar. Servidores próprios só entram quando escolhidos.",style=MaterialTheme.typography.bodySmall)
                    if(notice.isNotEmpty()) Text(notice,color=MaterialTheme.colorScheme.primary)
                }
            }
        }
    },confirmButton={ TextButton({expanded=false}) { Text("Concluir") } })
    configure?.let { mode ->
        var url by remember(mode){ mutableStateOf(engines.server(mode)) }
        val tokenField = remember(mode) { TextFieldState() }
        val token = tokenField.text.toString().trim()
        var saving by remember(mode) { mutableStateOf(false) }
        var failed by remember(mode) { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        AlertDialog(onDismissRequest={configure=null},title={Text(mode.label)},text={
            Column {
                Text("Use uma instância de confiança. Ela receberá os termos pesquisados ou os identificadores das músicas. O endereço vale para busca e áudio desta fonte.")
                OutlinedTextField(url,{url=it},enabled=!saving,singleLine=true,label={Text("https://servidor")})
                if (mode.bridge) {
                    Text("Informe a chave da ponte configurada no servidor. Use 32 a 128 letras, números, hífens ou sublinhados.")
                    OutlinedSecureTextField(tokenField, enabled=!saving, label={Text("Chave da ponte")},
                        textObfuscationMode=TextObfuscationMode.Hidden)
                }
                if (failed) Text("Não foi possível salvar a configuração.",color=MaterialTheme.colorScheme.error)
            }
        },confirmButton={TextButton({
            saving=true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { engines.configure(mode,url,token) }
                    engines.choose(searching,mode)
                    configure=null
                } catch (cancel:kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_:Exception) { failed=true }
                finally { saving=false }
            }
        }, enabled=!saving && serverOrigin(url)!=null && (!mode.bridge || com.redento.data.bridgeKeyFormat.matches(token))){Text("Usar servidor")}},dismissButton={TextButton({configure=null}){Text("Cancelar")}})
    }
}
