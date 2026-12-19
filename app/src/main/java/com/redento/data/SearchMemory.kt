package com.redento.data

import com.redento.domain.Kind
import com.redento.domain.Results

internal data class SearchKey(val query: String, val kind: Kind, val engine: Engine, val revision: Int)

// Owned by MusicModel on Main. Keep only short-lived successful responses in RAM.
internal class SearchMemory(private val clock: () -> Long) {
    private val entries = LinkedHashMap<SearchKey, Pair<Long, Results>>(16, .75f, true)
    fun clear() = entries.clear()
    operator fun get(key: SearchKey): Results? {
        val hit = entries[key] ?: return null
        if (clock() - hit.first in 0L until 180_000L) return hit.second
        entries.remove(key)
        return null
    }
    operator fun set(key: SearchKey, rows: Results) {
        if (rows.tracks.size + rows.collections.size !in 1..100) return
        entries[key] = clock() to rows
        if (entries.size > 20) entries.remove(entries.keys.first())
    }
}
