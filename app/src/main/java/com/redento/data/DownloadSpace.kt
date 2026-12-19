package com.redento.data

import android.content.Context
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException

// This is the current free space shown by the UI, without counting evictable cache.
internal fun File.freeForApp(): Long = try {
    StatFs(absolutePath).availableBytes
} catch (_: IllegalArgumentException) {
    0L
}

internal fun downloadBudget(bytes: Long, margin: Long): Long {
    require(bytes >= 0 && margin >= 0 && bytes <= Long.MAX_VALUE - margin) {
        "Tamanho de download inválido."
    }
    return bytes + margin
}

// Only ask Android to reclaim cache when normal space is insufficient. Run on IO.
internal fun Context.ensureDownloadSpace(directory: File, bytes: Long, margin: Long = 0) {
    val needed = downloadBudget(bytes, margin)
    if (directory.freeForApp() >= needed) return
    val manager = getSystemService(StorageManager::class.java)
    val message = "Espaço insuficiente para baixar o áudio."
    try {
        checkNotNull(manager) { message }
        val volume = manager.getUuidForPath(directory)
        check(manager.getAllocatableBytes(volume) >= needed) { message }
        manager.allocateBytes(volume, needed)
    } catch (error: IOException) {
        throw IOException(message, error)
    }
}
