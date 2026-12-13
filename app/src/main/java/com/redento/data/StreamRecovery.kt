package com.redento.data

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException

internal class SourcesExhausted(action: String, cause: Throwable?) :
    IOException("$action indisponível nas fontes consultadas.", cause)

internal class StreamResolutionFailure(cause: Exception) :
    IOException("Falha ao abrir o áudio da faixa.", cause)

internal enum class StreamDecision { DEFAULT, REFRESH, STOP }

internal fun streamDecision(status: Int?, resolution: StreamResolutionFailure?): StreamDecision {
    if (status == 429) return StreamDecision.STOP
    if (resolution != null) {
        val error = resolution.cause
        if (error is SourcesExhausted ||
            classifyDownloadFailure(error?.message.orEmpty()) == DownloadFailure.RATE_LIMIT)
            return StreamDecision.STOP
        return StreamDecision.DEFAULT
    }
    return when (status) {
        400, 401, 403, 404, 410 -> StreamDecision.REFRESH
        else -> StreamDecision.DEFAULT
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun Throwable.httpStatus(): Int? =
    generateSequence(this) { it.cause }.take(10)
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode

internal fun Throwable.resolutionFailure(): StreamResolutionFailure? =
    generateSequence(this) { it.cause }.take(10).filterIsInstance<StreamResolutionFailure>().firstOrNull()

// A rejected URL cannot be refreshed by reopening it from the same in-memory cache.
// Let PlaybackService request a fresh source once. Keep standard backoff for transient errors.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class StreamLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        val decision = streamDecision(error.httpStatus(), error.resolutionFailure())
        if (decision == StreamDecision.STOP) return C.TIME_UNSET
        if (decision == StreamDecision.REFRESH) {
            val uri = loadErrorInfo.loadEventInfo.dataSpec.uri
            if (uri.scheme == "redento" && uri.host == "audio" &&
                uri.getQueryParameter("song")?.contains("downtify:") == false) return C.TIME_UNSET
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}
