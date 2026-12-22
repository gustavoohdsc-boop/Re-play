package com.redento.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import androidx.compose.runtime.saveable.rememberSaveable
import com.redento.data.spotifyPlaylistId
import com.redento.data.shortSpotifyLink
import com.redento.data.playlistFromLink

@Composable
internal fun ImportPlaylistDialog(model: MusicModel) {
    val link by model.importLink.collectAsStateWithLifecycle()
    val importing by model.importing.collectAsStateWithLifecycle()
    if (link != null) {
        var input by rememberSaveable(link) { mutableStateOf(link.orEmpty()) }
        var download by rememberSaveable(link) { mutableStateOf(false) }
        val account by model.downtify.account.collectAsStateWithLifecycle()
        val remote = com.redento.data.providerLink(input)?.takeIf { account != null }
        val spotifyId = spotifyPlaylistId(input)
        val spotify = spotifyId != null || shortSpotifyLink(input) != null
        val playlist = spotify || playlistFromLink(input) != null
        val valid = playlist || remote != null
        AlertDialog(onDismissRequest = { model.importLink.value = null }, title = { Text("Importar playlist") },
            text = {
                Column {
                    OutlinedTextField(input, { input = it }, singleLine = true, label = { Text("Link da playlist") },
                        placeholder = { Text("Spotify, YouTube ou YouTube Music") },
                        isError = input.isNotBlank() && !valid,
                        supportingText = { Text(when {
                            input.isNotBlank() && !valid -> "Copie o link de compartilhamento de uma playlist."
                            spotify -> "Playlists longas podem aparecer parcialmente na página pública. Ao tocar, o Re-play busca a gravação no YouTube Music."
                            else -> "A playlist será salva na sua Biblioteca."
                        }) })
                    if (playlist) DownloadChoice(download) { download = it }
                    if (spotifyId != null && account != null) TextButton({
                        model.importLink.value = null
                        model.importSpotifyFromServer(spotifyId, download)
                    }) { Text("Importar via Downtify") }
                }
            }, confirmButton = { TextButton({
                model.importLink.value = null
                if (playlist) model.importPublic(input, download) else remote?.let(model::sendToServer)
            }, enabled = valid && !importing) { Text(if (playlist || remote == null) "Importar" else "Baixar no servidor") } },
            dismissButton = { TextButton({ model.importLink.value = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun DownloadChoice(checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked, change)
        Text("Baixar também na melhor qualidade disponível")
    }
}

@Composable
internal fun googleSync(model: MusicModel, list: com.redento.domain.MusicCollection): () -> Unit {
    val activity = LocalActivity.current ?: return {}
    val auth by remember(activity) { lazy { Identity.getAuthorizationClient(activity) } }
    fun report() { model.message.tryEmit("Autorize o acesso à conta que contém esta playlist.") }
    fun accept(token: String?) {
        if (token.isNullOrBlank()) report() else model.syncGoogle(token, list)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            try { accept(auth.getAuthorizationResultFromIntent(result.data).accessToken) }
            catch (_: Exception) { report() }
        }
    }
    return {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube.readonly"))).build()
        auth.authorize(request).addOnSuccessListener(activity) { result ->
            val resolution = result.pendingIntent
            if (result.hasResolution() && resolution != null) launcher.launch(IntentSenderRequest.Builder(resolution.intentSender).build())
            else accept(result.accessToken)
        }.addOnFailureListener(activity) { report() }
    }
}

@Composable
internal fun PlaylistActions(model: MusicModel) {
    val activity = LocalActivity.current ?: return
    val auth by remember(activity) { lazy { Identity.getAuthorizationClient(activity) } }
    val importing by model.importing.collectAsStateWithLifecycle()
    val lists by model.googleLists.collectAsStateWithLifecycle()
    fun accept(token: String?) {
        if (token.isNullOrBlank()) model.message.tryEmit("A conta não concedeu leitura das playlists.")
        else model.loadGoogle(token)
    }
    fun report() { model.message.tryEmit("Falha na autorização. Confira o Google Play Services e o cliente OAuth Android do Re-play.") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            try { accept(auth.getAuthorizationResultFromIntent(result.data).accessToken) }
            catch (_: Exception) { report() }
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ model.importLink.value = "" }, enabled = !importing) { Text("Importar playlist") }
        OutlinedButton({
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube.readonly"))).build()
            auth.authorize(request).addOnSuccessListener(activity) { result ->
                val resolution = result.pendingIntent
                if (result.hasResolution() && resolution != null) launcher.launch(IntentSenderRequest.Builder(resolution.intentSender).build())
                else accept(result.accessToken)
            }.addOnFailureListener(activity) { report() }
        }, enabled = !importing) { Text("Playlists do Google") }
    }
    if (importing) Text("Lendo a playlist…", Modifier.padding(horizontal = 16.dp))
    lists?.let { current ->
        var download by rememberSaveable { mutableStateOf(false) }
        AlertDialog(onDismissRequest = model::closeGoogle, title = { Text("Escolha uma playlist") },
            text = { Column { DownloadChoice(download) { download = it }; LoadContent(current) { rows ->
                if (rows.isEmpty()) Empty("Esta conta não tem playlists próprias disponíveis.")
                else LazyColumn { items(rows, key = { it.id }) { row -> CollectionRow(row) { model.importGoogle(row, download) } } }
            } } }, confirmButton = { TextButton(model::closeGoogle) { Text("Fechar") } })
    }
}
