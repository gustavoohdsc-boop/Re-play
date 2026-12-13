package com.redento.data

import android.content.Context
import androidx.work.*
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

internal fun <T> whenExtractorAvailable(lock: java.util.concurrent.locks.ReentrantReadWriteLock, update: () -> T): T {
    val write = lock.writeLock()
    check(write.tryLock()) { "O extrator está em uso. Tente atualizar mais tarde." }
    return try { update() } finally { write.unlock() }
}

internal fun withExtractorBackup(active: File, update: () -> Unit) {
    val directory = requireNotNull(active.absoluteFile.parentFile)
    val backup = File(requireNotNull(directory.parentFile), "redento-last-working")
    if (backup.isFile) {
        directory.mkdirs()
        Files.move(backup.toPath(), active.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
    val temp = File.createTempFile("redento-backup", ".tmp", backup.parentFile)
    try {
        active.copyTo(temp, overwrite = true)
        Files.move(temp.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
        try { update() } catch (e: Exception) {
            directory.mkdirs()
            Files.move(backup.toPath(), active.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            throw e
        }
        backup.delete()
    } finally { temp.delete() }
}

class ExtractorMaintenance(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        EntryPointAccessors.fromApplication(applicationContext, DownloadDeps::class.java).catalog().updateExtractor()
        Result.success()
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }

    companion object {
        fun schedule(context: Context) {
            val task = PeriodicWorkRequestBuilder<ExtractorMaintenance>(7, TimeUnit.DAYS)
                .setInitialDelay(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("weekly-extractor", ExistingPeriodicWorkPolicy.UPDATE, task)
        }
    }
}
