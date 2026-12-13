package com.redento.data

import java.io.File
import java.io.IOException

internal fun <T> withOptionalMetadata(original: T, parse: () -> T): T =
    try { parse() } catch (_: org.json.JSONException) { original } catch (_: IOException) { original }

internal fun completeAudioFile(file: File): Boolean {
    val size = file.length()
    if (size < 1024) return false
    val saved = File(file.parentFile,"audio.size")
    return !saved.exists() || runCatching { saved.readText().toLongOrNull() == size }.getOrDefault(false)
}

internal fun writeTrackMetadata(dir: File, json: String) {
    val tmp = File.createTempFile("track-", ".tmp", dir)
    try {
        tmp.writeText(json)
        check(tmp.renameTo(File(dir, "track.json"))) { "Falha ao recuperar os dados da faixa." }
    } finally { tmp.delete() }
}

private fun previousCopy(destination: File) = File(destination.parentFile, ".${destination.name}.previous")

internal fun recoverAudioDirectory(destination: File) {
    val previous = previousCopy(destination)
    if (previous.exists() && !destination.exists()) {
        check(previous.renameTo(destination)) { "Falha ao recuperar a cópia anterior." }
    }
}

internal fun publishedDirectories(root: File): List<File> =
    root.listFiles().orEmpty().mapNotNull { entry ->
        if (!entry.isDirectory) return@mapNotNull null
        if (!entry.name.startsWith(".")) return@mapNotNull entry
        if (!entry.name.endsWith(".previous")) return@mapNotNull null
        val name = entry.name.removePrefix(".").removeSuffix(".previous")
        if (name.isBlank() || name.startsWith(".")) return@mapNotNull null
        val destination = File(root, name)
        if (destination.exists()) return@mapNotNull null
        if (entry.renameTo(destination)) destination else null
    }

internal class StageCleanup {
    private var lastScan: Long? = null

    @Synchronized fun runIfDue(root: File, elapsed: Long, now: Long) {
        val day = 86_400_000L
        if (lastScan?.let { elapsed - it < day } == true) return
        val entries = root.listFiles() ?: return
        for (entry in entries) {
            if (entry.name.startsWith(".") && !entry.name.endsWith(".previous") &&
                entry.isDirectory && entry.lastModified() < now - day) entry.deleteRecursively()
        }
        lastScan = elapsed
    }
}

internal fun publishAudioDirectory(stage: File, destination: File) {
    recoverAudioDirectory(destination)
    val previous = previousCopy(destination)
    if (previous.exists()) check(previous.deleteRecursively()) { "Falha ao preparar a substituição." }
    val replacing = destination.exists()
    if (replacing) check(destination.renameTo(previous)) { "Falha ao preservar a cópia anterior." }
    if (!stage.renameTo(destination)) {
        recoverAudioDirectory(destination)
        error("Falha ao salvar a faixa.")
    }
    if (replacing) previous.deleteRecursively()
}
