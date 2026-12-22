package com.redento.domain

import java.text.Collator
import java.util.Locale

internal enum class SongOrder(val label: String) {
    ORIGINAL("Ordem da lista"), TITLE("Título"), ARTIST("Artista"), SHORTEST("Mais curtas")
}

/** Every option is a stable sort, so ties keep the order of the list. */
internal fun orderedSongs(tracks: List<Track>, order: SongOrder): List<Track> {
    val words = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply { strength = Collator.PRIMARY }
    return when (order) {
        SongOrder.ORIGINAL -> tracks
        SongOrder.TITLE -> tracks.sortedWith { a, b -> words.compare(a.title.trim(), b.title.trim()) }
        SongOrder.ARTIST -> tracks.sortedWith { a, b ->
            words.compare(a.artist.trim(), b.artist.trim()).takeIf { it != 0 }
                ?: words.compare(a.title.trim(), b.title.trim())
        }
        SongOrder.SHORTEST -> offlineSelection(tracks, OfflineKind.ALL, shortest = true)
    }
}
