package com.redento.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.redento.data.LyricResult
import com.redento.data.lyricQuery
import com.redento.domain.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun FindLyrics(track:Track, transport: Transport, close:()->Unit) {
    val clean=remember(track) { lyricQuery(track) }
    var query by remember { mutableStateOf("${clean.title} ${clean.artist}".trim()) }
    var results by remember { mutableStateOf<Load<List<LyricResult>>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope=rememberCoroutineScope()
    fun lookup(){
        val q=query.trim()
        job?.cancel()
        job=scope.launch {
            results=Load.Busy
            results=attempt { transport.findLyrics(q) }
        }
    }
    AlertDialog(onDismissRequest=close,title={Text("Buscar outra letra")},text={
        Column {
            OutlinedTextField(query,{query=it},label={Text("Título e artista")},singleLine=true,
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={ if(query.isNotBlank()) lookup() }))
            if(results==null) Text("A busca consulta o LRCLIB pela internet. Escolha uma versão para usar nesta música.",Modifier.padding(top=12.dp),style=MaterialTheme.typography.bodyMedium)
            results?.let { state ->
                LoadContent(state) { rows ->
                    if(rows.isEmpty()) Text("Nenhuma versão encontrada. Tente só o título.",Modifier.padding(top=12.dp))
                    else LazyColumn(Modifier.heightIn(max=340.dp)) {
                        items(rows) { row ->
                            val length=row.duration?.toInt()
                            val duration=if(length==null) "" else " · ${length/60}:${(length%60).toString().padStart(2,'0')}"
                            Column(Modifier.fillMaxWidth().clickable {
                                transport.chooseVerse(track,"LRCLIB"){ requireNotNull(row.words()) }
                                close()
                            }.padding(vertical=12.dp)){
                                Text(row.trackName,style=MaterialTheme.typography.titleMedium)
                                Text(listOfNotNull(row.artistName,row.albumName).filter(String::isNotBlank).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                Text((if(row.syncedLyrics.isNullOrBlank()) "Texto" else "Sincronizada")+duration,
                                    color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.labelMedium)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    },confirmButton={ PinkButton({lookup()},enabled=query.isNotBlank() && results!=Load.Busy){Text("Buscar")} },
        dismissButton={ TextButton(close){Text("Fechar")} })
}
