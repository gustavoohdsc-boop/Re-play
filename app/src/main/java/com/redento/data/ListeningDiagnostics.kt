package com.redento.data

import androidx.core.content.edit
import android.content.Context
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

internal enum class SoundEvent { PREPARAR_STREAM, INICIAR_AUDIO, ERRO_PLAYER, ERRO_DOWNLOAD, MODO_COMPATIVEL }
internal enum class SoundResult { OK, REDE, LIMITE_DA_FONTE, ARMAZENAMENTO, INDISPONIVEL, TEMPO_ESGOTADO, ERRO }

internal fun downloadResult(detail: String): SoundResult = when {
    detail.contains("armazenamento", true) || detail.contains("no space", true) -> SoundResult.ARMAZENAMENTO
    detail.contains("timed out", true) -> SoundResult.TEMPO_ESGOTADO
    classifyDownloadFailure(detail) == DownloadFailure.RATE_LIMIT -> SoundResult.LIMITE_DA_FONTE
    classifyDownloadFailure(detail) == DownloadFailure.TEMPORARY -> SoundResult.REDE
    else -> SoundResult.INDISPONIVEL
}

internal fun diagnosticReport(version: String?, sdk: Int, events: List<String>): String = buildString {
    appendLine("Re-play $version · Android $sdk")
    appendLine("Eventos locais · do mais antigo ao mais recente")
    events.takeLast(40).forEach { appendLine(it) }
}

@Singleton class ListeningDiagnostics @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("audio-diagnostics", Context.MODE_PRIVATE)
    private val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    @Synchronized internal fun record(event: SoundEvent, result: SoundResult, start: Long? = null, code: Int? = null, failure: Throwable? = null, local: Boolean? = null,
        status: Int? = null, engine: Engine? = null) {
        val duration = start?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0) }
        val cause = failure?.let { generateSequence(it) { e -> e.cause }.take(8).last() }
        val frame = cause?.stackTrace?.firstOrNull { it.className.startsWith("androidx.media3.") || it.className.startsWith("com.redento.") }
        val recordedAt = java.time.Instant.now().toString()
        val line = listOfNotNull(recordedAt, "v$version", event.name, result.name, local?.let { if (it) "LOCAL" else "ONLINE" },
            cause?.javaClass?.simpleName, frame?.let { "${it.className.substringAfterLast('.') }.${it.methodName}:${it.lineNumber}" }, duration?.let { "${it}ms" }, code?.let { "Media3=$it" },
            status?.let { "HTTP=$it" }, engine?.let { "Motor=${it.name}" }).joinToString(" · ")
        val recent = (lines() + line).takeLast(40)
        prefs.edit { putString("recent", recent.joinToString("\n")) }
    }
    @Synchronized fun lines(): List<String> = prefs.getString("recent", "").orEmpty().lineSequence().filter(String::isNotBlank).toList()
}
