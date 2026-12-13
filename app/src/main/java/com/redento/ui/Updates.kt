package com.redento.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.redento.domain.PROJECT_URL
import com.redento.domain.newerRelease
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private suspend fun latestTag() = withContext(Dispatchers.IO) {
    val connection = URL("https://api.github.com/repos/gustavoohdsc-boop/Re-play/releases/latest")
        .openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        check(connection.responseCode == 200)
        connection.inputStream.bufferedReader().use { JSONObject(it.readText()).getString("tag_name") }
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun AppUpdates() {
    val context = LocalContext.current
    val installed = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    ListItem(
        headlineContent = { Text("Verificar atualizações") },
        supportingContent = { Text(if (checking) "Consultando o GitHub…" else "Re-play $installed · Toque para consultar o GitHub") },
        modifier = Modifier.clickable(enabled = !checking) {
            checking = true
            scope.launch {
                try {
                    val tag = latestTag()
                    message = if (newerRelease(installed, tag))
                        "Nova versão disponível ($tag). Baixe o APK para seu aparelho e toque em Atualizar, sem desinstalar o Re-play."
                    else "Você já usa a versão mais recente disponível para este canal."
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    message = "Não foi possível conferir a versão agora. Tente de novo ou consulte os lançamentos no GitHub."
                } finally {
                    checking = false
                }
            }
        })
    message?.let { detail ->
        AlertDialog(onDismissRequest = { message = null },
            title = { Text("Re-play $installed") }, text = { Text(detail) },
            confirmButton = {
                TextButton({
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$PROJECT_URL/releases/latest")))
                        message = null
                    } catch (_: ActivityNotFoundException) {
                        message = "Abra $PROJECT_URL/releases/latest em um navegador."
                    }
                }) { Text("Ver lançamentos") }
            },
            dismissButton = { TextButton({ message = null }) { Text("Fechar") } })
    }
}
