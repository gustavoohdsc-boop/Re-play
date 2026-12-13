package com.redento.domain

internal enum class OfflineKind(val label: String) {
    ALL("Tudo"), SONGS("Músicas"), EPISODES("Podcasts")
}

internal fun offlineSelection(tracks: List<Track>, kind: OfflineKind, shortest: Boolean): List<Track> {
    val selected = when (kind) {
        OfflineKind.ALL -> tracks
        OfflineKind.SONGS -> tracks.filterNot { it.isEpisode }
        OfflineKind.EPISODES -> tracks.filter { it.isEpisode }
    }
    // Stable sort preserves the feed order for ties, including missing durations.
    return if (shortest) selected.sortedBy { if (it.seconds > 0) it.seconds else Int.MAX_VALUE } else selected
}

internal fun mediaCount(total: Int, episodes: Int): String {
    val songs = total - episodes
    return listOfNotNull(
        if (songs == 0) null else if (songs == 1) "1 música" else "$songs músicas",
        if (episodes == 0) null else if (episodes == 1) "1 episódio" else "$episodes episódios"
    ).joinToString(" · ").ifEmpty { "Nenhum item" }
}
