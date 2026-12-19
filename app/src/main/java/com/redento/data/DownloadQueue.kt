package com.redento.data

import androidx.core.content.edit
import android.content.Context
import androidx.work.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val SERIAL_AUDIO = "audio-serial-v1"
private const val AUDIO_TAG = "audio-download"

internal val WorkInfo.transferState: WorkInfo.State
    get() = when {
        outputData.getBoolean("skipped", false) -> WorkInfo.State.CANCELLED
        outputData.getString("reason") != null -> WorkInfo.State.FAILED
        else -> state
    }

internal fun WorkInfo.trackTag() = tags.firstOrNull { it.startsWith("track-") }

internal data class AudioRequest(val key: String, val title: String, val youtube: Boolean, val best: Boolean = false)

internal enum class DownloadFailure { RATE_LIMIT, TEMPORARY, PERMANENT }

private val linkInFailure = Regex("""(?i)https?://\S+""")
private val rateStatus = Regex("""(?<![\w=/?&.-])429(?![\w/])""")
private val forbiddenStatus = Regex("""(?<![\w=/?&.-])403(?![\w/])""")
private val gatewayStatus = Regex("""\bhttp(?: error)?[: ]+50[234]\b""")
internal fun hasForbiddenStatus(detail: String) = forbiddenStatus.containsMatchIn(linkInFailure.replace(detail," "))

internal fun classifyDownloadFailure(detail: String): DownloadFailure {
    val text = linkInFailure.replace(detail, " ").lowercase()
    return when {
        rateStatus.containsMatchIn(text) -> DownloadFailure.RATE_LIMIT
        gatewayStatus.containsMatchIn(text) -> DownloadFailure.TEMPORARY
        listOf("too many requests", "rate limit", "rate-limit", "confirm you're not a bot",
            "confirm you’re not a bot").any(text::contains) -> DownloadFailure.RATE_LIMIT
        listOf("timed out", "timeout", "temporary failure", "connection reset", "connection refused",
            "network is unreachable", "unable to resolve host", "remote end closed", "http error 502",
            "http error 503", "http error 504").any(text::contains) -> DownloadFailure.TEMPORARY
        else -> DownloadFailure.PERMANENT
    }
}

internal fun cooldownMillis(failures: Int) = TimeUnit.MINUTES.toMillis(
    listOf(2L, 5L, 15L, 30L)[(failures - 1).coerceIn(0, 3)])

internal fun queuedChunks(requests: List<AudioRequest>, activeTrackTags: Set<String>): List<List<AudioRequest>> {
    val seen = activeTrackTags.toMutableSet()
    return requests.filter { seen.add("track-" + it.key) }.chunked(32)
}

internal fun shouldRetrySong(kind: DownloadFailure, failedAttempts: Int) =
    kind != DownloadFailure.PERMANENT && failedAttempts <= 3

internal const val YOUTUBE_AUDIO = "source-youtube"

internal fun WorkInfo.waitingForYoutube(): Boolean =
    YOUTUBE_AUDIO in tags && (state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.RUNNING)

internal data class ActiveTransfer(val id: UUID, val running: Boolean)

internal fun activeTransfersByTag(rows: List<WorkInfo>, youtubePaused: Boolean): Map<String, ActiveTransfer> = buildMap {
    for (row in rows) {
        if (row.state.isFinished) continue
        val tag = row.trackTag() ?: continue
        val running = row.state == WorkInfo.State.RUNNING && !(youtubePaused && row.waitingForYoutube())
        put(tag, ActiveTransfer(row.id, running))
    }
}

private fun WorkInfo.sequenceNumber() =
    tags.firstOrNull { it.startsWith("seq-") }?.substringAfter('-')?.toLongOrNull() ?: 0L

private val enqueueOrder = compareBy<WorkInfo> { SERIAL_AUDIO in it.tags }
    .thenBy { it.sequenceNumber() }
    .thenBy { !it.state.isFinished }

internal fun latestTransfers(rows: List<WorkInfo>, skipped: Set<String>): List<WorkInfo> {
    // Select the newest attempt before hiding completed work. A successful retry
    // or a cancelled replacement must suppress the earlier failure.
    val newest = LinkedHashMap<String, WorkInfo>()
    for (row in rows) {
        val key = row.trackTag() ?: row.id.toString()
        val previous = newest[key]
        if (previous == null || enqueueOrder.compare(row, previous) > 0) newest[key] = row
    }
    return newest.values.filter {
        (!it.state.isFinished || it.transferState == WorkInfo.State.FAILED) &&
            (skipped.isEmpty() || it.id.toString() !in skipped)
    }.sortedWith(enqueueOrder)
}

internal data class DownloadSections(
    val running: List<WorkInfo> = emptyList(),
    val queued: List<WorkInfo> = emptyList(),
    val failed: List<WorkInfo> = emptyList()
) {
    val waitingForYoutube = running.any { it.waitingForYoutube() } || queued.any { it.waitingForYoutube() }
    val empty = running.isEmpty() && queued.isEmpty() && failed.isEmpty()
}

internal fun downloadSections(jobs: List<WorkInfo>): DownloadSections {
    val running = mutableListOf<WorkInfo>()
    val queued = mutableListOf<WorkInfo>()
    val failed = mutableListOf<WorkInfo>()
    for (job in jobs) when (job.transferState) {
        WorkInfo.State.RUNNING -> running.add(job)
        WorkInfo.State.FAILED -> failed.add(job)
        WorkInfo.State.BLOCKED, WorkInfo.State.ENQUEUED -> queued.add(job)
        else -> Unit
    }
    return DownloadSections(running, queued, failed)
}

/** One WorkManager chain owns the downloader. Normal per-song outcomes always unblock its successor. */
@Singleton class DownloadQueue @Inject constructor(@ApplicationContext context: Context, private val settings: Settings) {
    private val work = WorkManager.getInstance(context)
    private val prefs = context.getSharedPreferences("download-queue", Context.MODE_PRIVATE)
    private val scheduling = Mutex()
    private val cancelled = MutableStateFlow(prefs.getStringSet("cancelled", emptySet()).orEmpty().toSet())
    val pauseUntil = MutableStateFlow(prefs.getLong("pause-until", 0))
    private val all = work.getWorkInfosByTagFlow(AUDIO_TAG)

    val jobs = combine(all, cancelled, ::latestTransfers).flowOn(Dispatchers.Default)

    internal suspend fun append(requests: List<AudioRequest>) = withContext(Dispatchers.IO) {
        if (requests.isEmpty()) return@withContext 0
        scheduling.withLock {
            val rows = all.first()
            val live = rows.filter { !it.state.isFinished }.mapTo(hashSetOf()) { it.id.toString() }
            storeCancelled(cancelled.value.intersect(live))
            val active = rows.filter { SERIAL_AUDIO in it.tags && it.id.toString() in live && it.id.toString() !in cancelled.value }
                .mapNotNullTo(hashSetOf()) { it.trackTag() }
            val network = if (settings.unmetered.first()) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints = Constraints.Builder().setRequiredNetworkType(network).build()
            var sequence = maxOf(System.currentTimeMillis(), prefs.getLong("seq", 0) + 1)
            var appended = 0
            for (chunk in queuedChunks(requests, active)) {
                val tasks = chunk.map { song ->
                    OneTimeWorkRequestBuilder<AudioDownload>()
                        .setInputData(workDataOf("request" to song.key, "youtube" to song.youtube, "best" to song.best))
                        .addTag(if (song.best) "playlist-best" else "single")
                        .apply { if (song.youtube) addTag(YOUTUBE_AUDIO) }
                        .addTag(AUDIO_TAG).addTag(SERIAL_AUDIO).addTag("seq-" + sequence++)
                        .addTag("track-" + song.key).addTag("title-" + song.title.take(150))
                        .setConstraints(constraints)
                        .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS).build()
                }
                prefs.edit { putLong("seq", sequence) }
                var chain = work.beginUniqueWork(SERIAL_AUDIO, ExistingWorkPolicy.APPEND_OR_REPLACE, tasks.first())
                for (task in tasks.drop(1)) chain = chain.then(task)
                chain.enqueue().await()
                appended += tasks.size
            }
            appended
        }
    }

    private fun storeCancelled(ids: Set<String>) {
        if (ids == cancelled.value) return
        prefs.commitChecked("Não foi possível salvar o cancelamento.") { putStringSet("cancelled", ids) }
        cancelled.value = ids
    }

    suspend fun cancel(id: UUID) = withContext(Dispatchers.IO) {
        scheduling.withLock {
            // Cancelling a WorkManager node would also cancel every dependent song.
            val info = work.getWorkInfoByIdFlow(id).first() ?: return@withLock
            if (SERIAL_AUDIO in info.tags) storeCancelled(cancelled.value + id.toString())
            else work.cancelWorkById(id).await()
            Unit
        }
    }

    internal suspend fun runSong(id: UUID, download: suspend () -> ListenableWorker.Result): ListenableWorker.Result = coroutineScope {
        val key = id.toString()
        fun skipped() = ListenableWorker.Result.success(workDataOf("skipped" to true))
        if (key in cancelled.value) return@coroutineScope skipped()
        val task = async { download() }
        val watcher = launch { cancelled.first { key in it }; task.cancel() }
        try { task.await() } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (key in cancelled.value) skipped() else throw e
        } finally { watcher.cancel() }
    }

    internal fun failure(id: UUID, detail: String, youtube: Boolean): ListenableWorker.Result {
        val kind = classifyDownloadFailure(detail)
        val key = "tries-$id"
        val failures = prefs.getInt(key, 0) + 1
        if (youtube && kind == DownloadFailure.RATE_LIMIT) {
            val until = System.currentTimeMillis() + cooldownMillis(failures)
            prefs.edit { putLong("pause-until", until) }
            pauseUntil.value = until
        }
        if (shouldRetrySong(kind, failures)) {
            prefs.edit { putInt(key, failures) }
            return ListenableWorker.Result.retry()
        }
        finished(id)
        return ListenableWorker.Result.success(workDataOf("reason" to downloadError(detail)))
    }

    internal fun finished(id: UUID) { prefs.edit { remove("tries-$id") } }
}
