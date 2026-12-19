package com.redento.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.R
import com.redento.data.AiProvider
import kotlinx.coroutines.launch

@Composable
internal fun AiSettings(model: MusicModel) {
    val ai = model.aiMix
    val enabled by ai.enabled.collectAsStateWithLifecycle()
    val status by ai.status.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf(false) }
    ListItem(content = { Text("Seleção diária com IA", fontWeight = FontWeight.Bold) },
        supportingContent = { Text(if (enabled) ai.provider.label + " · " + status else "Configurar provedor e chave") },
        leadingContent = { Glyph(R.drawable.ic_sound, null) }, trailingContent = { Glyph(R.drawable.ic_next,null) },
        modifier = Modifier.clickable { dialog = true })
    if (dialog) {
        val scope = rememberCoroutineScope()
        var service by remember { mutableStateOf(ai.provider) }
        var name by remember { mutableStateOf(ai.model) }
        val secret = remember(service) { TextFieldState() }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }
        fun save(remove: Boolean) {
            busy = true
            scope.launch {
                val result = attempt { if (remove) ai.disable() else ai.configure(service, name, secret.text.toString()) }
                busy = false
                error = result is Load.Failed
                if (!error) dialog = false
            }
        }
        AlertDialog({ if (!busy) dialog = false }, title = { Text("Seleção diária") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Uma vez por dia, o Re-play usa suas curtidas e as últimas 4 semanas de escuta para montar uma playlist de até 15 músicas.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiProvider.entries.forEach { option ->
                        FilterChip(option == service, { if (option != service) {
                            service = option; name = option.model
                        } }, { Text(option.label) }, enabled = !busy)
                    }
                }
                if (service == AiProvider.NVIDIA) {
                    val browser = androidx.compose.ui.platform.LocalUriHandler.current
                    TextButton({ browser.openUri("https://build.nvidia.com/nvidia/nemotron-3.5-lightning-30b-a3b") }) {
                        Text("Abrir NVIDIA para obter chave")
                    }
                }
                OutlinedTextField(name,{name=it},label={ Text("Modelo") },singleLine=true,enabled=!busy)
                OutlinedSecureTextField(secret, label={ Text("Chave de API") },
                    textObfuscationMode=TextObfuscationMode.Hidden,enabled=!busy)
                Text("Ao ativar, você autoriza o envio dos títulos e artistas de até 16 músicas das suas curtidas e do histórico recente e de até 36 sugestões para ${service.label}. O provedor pode cobrar. A chave fica criptografada no aparelho.",
                    style = MaterialTheme.typography.bodySmall)
                if (enabled) TextButton({ save(true) }, enabled = !busy) { Text("Desativar e apagar chave") }
                if (error) Text("Não foi possível salvar. Confira a configuração.",color=MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            Button({ save(false) }, enabled = !busy && name.isNotBlank() && secret.text.isNotBlank()) {
                Text(if (enabled) "Atualizar" else "Ativar")
            }
        }, dismissButton = { TextButton({ dialog=false },enabled=!busy) { Text("Cancelar") } })
    }
}

@Composable
internal fun AiShelf(model: MusicModel, open: (com.redento.domain.MusicCollection,String) -> Unit) {
    val ai = model.aiMix
    val enabled by ai.enabled.collectAsStateWithLifecycle()
    if (!enabled) return
    val id by ai.latest.collectAsStateWithLifecycle()
    val lists by model.playlists.collectAsStateWithLifecycle()
    val status by ai.status.collectAsStateWithLifecycle()
    val list = lists.find { it.id == id }
    val songs by remember(id) { model.members(id) }.collectAsStateWithLifecycle(emptyList())
    val c = MaterialTheme.colorScheme
    Surface(Modifier.padding(start=16.dp,end=16.dp,top=12.dp), shape=RoundedCornerShape(18.dp),color=c.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().clickable(enabled=list!=null) {
            open(com.redento.domain.MusicCollection(id,com.redento.domain.Kind.PLAYLIST,list?.title.orEmpty(),""),"local")
        }.padding(14.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            if (songs.isNotEmpty()) Cover(songs.first().art, Modifier.size(64.dp),songs.first().title)
            Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                Eyebrow("Seleção diária",c.secondary)
                Text(list?.title ?: "Seu mix com IA",fontWeight=FontWeight.Bold)
                Text(status,style=MaterialTheme.typography.bodySmall)
            }
            if (songs.isNotEmpty()) FilledIconButton({model.start(songs.first(),songs.drop(1))}) {
                Glyph(R.drawable.ic_play,"Tocar seleção")
            }
        }
    }
}
