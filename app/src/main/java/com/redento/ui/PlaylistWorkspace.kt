package com.redento.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.NetworkType
import androidx.work.WorkInfo
import com.redento.R
import com.redento.data.waitingForYoutube
import com.redento.data.trackTag
import com.redento.data.transferState
import com.redento.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SyncComparison(model: MusicModel) {
    val current by model.syncPreview.collectAsStateWithLifecycle()
    val preview = current ?: return
    val diff = preview.changes
    var remove by remember(preview) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { model.syncPreview.value = null },
        title = { Text("Sincronizar playlist") },
        text = {
            LazyColumn(Modifier.heightIn(max = 430.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Text(preview.details.collection.name, fontWeight = FontWeight.Bold) }
                item { Text("A ordem e os dados das faixas serão atualizados. Faixas só da sua cópia ficam no fim, salvo se você optar por removê-las.") }
                item { Text("Adicionar · ${diff.added.size}", color = MaterialTheme.colorScheme.primary) }
                items(diff.added) { Text(it.title + " · " + it.artist, style = MaterialTheme.typography.bodySmall) }
                item { Text("Só na sua cópia · ${diff.absent.size}", color = MaterialTheme.colorScheme.secondary) }
                items(diff.absent) { Text(it.title + " · " + it.artist, style = MaterialTheme.typography.bodySmall) }
                if (diff.absent.isNotEmpty()) item {
                    Text("A origem pode omitir faixas privadas ou listas parciais. Os arquivos baixados ficam na biblioteca.")
                    Row(Modifier.fillMaxWidth().clickable { remove = !remove }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(remove, null)
                        Text("Remover da playlist as faixas só da minha cópia", Modifier.padding(8.dp))
                    }
                }
                if (diff.added.isEmpty() && diff.absent.isEmpty()) item { Text("As duas listas têm as mesmas faixas.") }
            }
        },
        confirmButton = { TextButton({ model.acceptSync(preview, remove) }) { Text("Confirmar") } },
        dismissButton = { TextButton({ model.syncPreview.value = null }) { Text("Cancelar") } })
}

@Composable
internal fun OfflineSummary(ready: Int, total: Int, click: () -> Unit) {
    Surface(onClick = click, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = "$ready de $total faixas disponíveis offline" }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_download, null)
                Text("Downloads e viagem", Modifier.weight(1f).padding(horizontal = 8.dp), fontWeight = FontWeight.Bold)
                Text("$ready/$total", style = MaterialTheme.typography.labelLarge)
            }
            LinearProgressIndicator(progress = { if (total == 0) 0f else ready.toFloat() / total },
                modifier = Modifier.fillMaxWidth().height(4.dp))
        }
    }
}

private data class DeviceStatus(val free: Long, val connected: Boolean, val metered: Boolean, val now: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripSheet(model: MusicModel, listId: String, tracks: List<Track>, dismiss: () -> Unit) {
    val ids by model.downloadedIds.collectAsStateWithLifecycle()
    val inventory = remember(tracks, ids) { tripInventory(tracks, tracks.filter { it in ids }.mapTo(hashSetOf(), Track::id)) }
    val tags = remember(inventory.missing) { inventory.missing.mapTo(hashSetOf()) { model.jobTag(it) } }
    val allJobs by model.downloadJobs.collectAsStateWithLifecycle()
    val jobs = remember(tags, allJobs) { allJobs.filter { it.trackTag() in tags } }
    val cooldown by model.downloadPauseUntil.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val device by produceState<DeviceStatus?>(null, context) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        while (true) {
            val net = manager.getNetworkCapabilities(manager.activeNetwork)
            value = DeviceStatus(model.freeBytes(), net != null, net?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
                System.currentTimeMillis())
            delay(5000)
        }
    }
    val active = jobs.filterNot { it.state.isFinished }
    val failed = jobs.filter { it.transferState == WorkInfo.State.FAILED }
    val running = active.count { it.state == WorkInfo.State.RUNNING }
    val status = device?.let { d ->
        when {
            inventory.missing.isEmpty() && tracks.isNotEmpty() -> "Playlist pronta para viajar"
            active.isEmpty() -> if (failed.isEmpty()) "Nenhuma transferência em andamento" else "Atenção · ${failed.size} com falha"
            !d.connected -> "Aguardando conexão"
            d.metered && active.any { it.constraints.requiredNetworkType == NetworkType.UNMETERED } -> "Aguardando rede sem franquia"
            cooldown > d.now && active.any { it.waitingForYoutube() } ->
                "Pausa do YouTube até " + android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(cooldown))
            running > 0 -> "Baixando · $running em andamento"
            else -> "Na fila · aguardando o Android"
        }
    }
    var missingTab by rememberSaveable { mutableStateOf(true) }
    val rows = if (missingTab) inventory.missing else inventory.ready
    ModalBottomSheet(onDismissRequest = dismiss) {
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.84f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Modo viagem", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("${inventory.ready.size} de ${tracks.size} faixas no aparelho")
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(progress = { inventory.ready.size.toFloat() / tracks.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
            }
            item {
                Text(status ?: "Verificando o aparelho…", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                if (active.isNotEmpty()) Text("${active.size - running} na fila · ${failed.size} com falha")
                device?.let { d ->
                    val bytes = inventory.estimatedBytes
                    Text("${Formatter.formatShortFileSize(context, d.free)} livres · ~${Formatter.formatShortFileSize(context, bytes)} para concluir",
                        style = MaterialTheme.typography.bodyMedium)
                    if (bytes > 0) Text("Estimativa a 160 kbit/s. Faixas sem duração usam 3 min 30 s.", style = MaterialTheme.typography.labelSmall)
                    if (bytes > d.free) Text("O espaço livre pode ser insuficiente.", color = MaterialTheme.colorScheme.error)
                }
            }
            item {
                Button({ model.transport.startOffline(inventory.ready); dismiss() }, Modifier.fillMaxWidth(), enabled = inventory.ready.isNotEmpty()) {
                    Glyph(R.drawable.ic_play, null); Text("Tocar só as baixadas")
                }
                Text("Melhor áudio disponível na fonte para as novas faixas. As cópias salvas serão mantidas.",style=MaterialTheme.typography.bodySmall)
                OutlinedButton({ model.batchLocal(listId) }, Modifier.fillMaxWidth(), enabled = inventory.missing.size > active.size) {
                    Text("Baixar o que falta")
                }
                if (failed.isNotEmpty()) TextButton({ model.retryFailed(failed) }) { Text("Repetir ${failed.size} com falha") }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(missingTab, { missingTab = true }, { Text("Faltam · ${inventory.missing.size}") })
                    FilterChip(!missingTab, { missingTab = false }, { Text("Baixadas · ${inventory.ready.size}") })
                }
            }
            items(rows, key = Track::id) { song ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Cover(song.art, Modifier.size(40.dp), song.title)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Glyph(if (missingTab) R.drawable.ic_download else R.drawable.ic_check, if (missingTab) "Falta baixar" else "No aparelho")
                }
            }
        }
    }
}

@Composable
internal fun DiagnosticTools(model: MusicModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val result = attempt {
                withContext(Dispatchers.IO) {
                    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { writer ->
                        writer.write(com.redento.data.diagnosticReport(version, android.os.Build.VERSION.SDK_INT, model.diagnostics.lines()))
                    }
                }
            }
            model.message.emit(if (result is Load.Failed) result.reason else "Diagnóstico exportado.")
        }
    }
    ListItem(content = { Text("Diagnóstico do áudio") }, supportingContent = { Text("Tempos de início e falhas recentes") },
        leadingContent = { Glyph(R.drawable.ic_stats, null) }, modifier = Modifier.clickable { show = true })
    if (show) {
        val rows = remember { model.diagnostics.lines().asReversed() }
        AlertDialog(onDismissRequest = { show = false }, title = { Text("Diagnóstico do áudio") },
            text = { LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("Até 40 eventos neste aparelho. O relatório contém etapas, códigos e tempos em milissegundos.") }
                if (rows.isEmpty()) item { Text("Toque uma faixa para registrar o primeiro evento.") }
                items(rows) { Text(it, style = MaterialTheme.typography.bodySmall) }
            } }, confirmButton = { TextButton({ export.launch("re-play-diagnostico.txt") }) { Text("Exportar TXT") } },
            dismissButton = { TextButton({ show = false }) { Text("Fechar") } })
    }
}
