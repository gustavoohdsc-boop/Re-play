package com.redento.data

import com.redento.domain.*
import kotlinx.coroutines.*

private suspend fun <T> optionalRequest(block: suspend () -> T): T? = try {
    withTimeoutOrNull(6500) { block() }
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    null
}

internal suspend fun podcastMix(
    history: List<Listening>, likes: List<Track>, downloads: List<Track>, day: Long, connected: Boolean = true
): Details = withContext(Dispatchers.Default) {
    val groups = if (!connected) emptyList() else coroutineScope {
        val names = preferredShows(history, likes, downloads)
        val known = names.map { name ->
            async {
                Podcasts.picks.firstOrNull { it.name.equals(name, true) } ?: optionalRequest {
                    val hits = Podcasts.search(name)
                    hits.firstOrNull { it.name.trim().equals(name, true) } ?: hits.firstOrNull()
                }
            }
        }.awaitAll().filterNotNull()
        val related = async {
            val category = known.firstOrNull()?.category.orEmpty()
            if (category.isBlank()) null else optionalRequest {
                Podcasts.search(category).filterNot { row ->
                    known.any { it.feed == row.feed || it.name.equals(row.name, true) }
                }.take(8).randomOrNull(kotlin.random.Random(day))
            }
        }
        val base = (known + Podcasts.picks).distinctBy { it.feed }.take(2)
        val feeds = base.map { show -> async { optionalRequest { Podcasts.episodes(show) }.orEmpty() } }
        val discovery = related.await()?.takeUnless { row -> base.any { it.feed == row.feed } }
            ?.let { show -> optionalRequest { Podcasts.episodes(show) } }.orEmpty()
        feeds.awaitAll() + listOf(discovery)
    }
    val online = groups.any { it.isNotEmpty() }
    val local = downloads.filter { it.isEpisode }
    val tracks = podcastQueue(groups + listOf(local), history, day)
    check(tracks.isNotEmpty()) { "Sem episódios disponíveis. Confira sua conexão e tente novamente." }
    val subtitle = if (online) tracks.map { it.artist }.distinct().joinToString(" • ") else "Somente episódios baixados"
    Details(podcastMixCard().copy(art = tracks.firstOrNull { it.art.isNotBlank() }?.art.orEmpty(),
        subtitle = subtitle), tracks)
}
