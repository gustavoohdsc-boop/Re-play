package com.redento.data

import com.redento.domain.Track
import kotlin.math.abs

// Each update copies only the affected bucket. Older snapshots stay safe for Compose.
private class Buckets<K : Any,V> private constructor(private val parts: List<Map<K,V>>) {
    constructor(values: Map<K,V>) : this(List(64) { mutableMapOf<K,V>() }.also { bins ->
        values.forEach { (key,value) -> bins[key.hashCode() and 63][key] = value }
    })
    operator fun get(key: K): V? = parts[key.hashCode() and 63][key]
    fun change(key: K, value: V?): Buckets<K,V> {
        val at = key.hashCode() and 63
        val copy = parts.toMutableList()
        copy[at] = if (value == null) parts[at] - key else parts[at] + (key to value)
        return Buckets(copy)
    }
}

private fun code(track: Track) = track.isrc.trim().uppercase()
private fun <K:Any> Buckets<K,List<Track>>.replace(
    previous: Track?, next: Track?, keyOf: (Track) -> K?
): Buckets<K,List<Track>> {
    var changed = this
    if (previous != null) keyOf(previous)?.let { key ->
        val left = this[key].orEmpty().filterNot { it.id == previous.id }
        changed = change(key,left.takeIf { it.isNotEmpty() })
    }
    if (next != null) keyOf(next)?.let { key ->
        changed = changed.change(key,changed[key].orEmpty() + next)
    }
    return changed
}

class OfflineIndex private constructor(
    private val exact: Buckets<String,Track>,
    private val recordings: Buckets<Pair<String,String>,List<Track>>,
    private val codes: Buckets<String,List<Track>>,
    val sorted: List<Track>
) {
    constructor(tracks: Collection<Track>) : this(
        Buckets(tracks.associateBy(Track::id)),
        Buckets(tracks.mapNotNull { song -> key(song)?.let { it to song } }.groupBy({it.first},{it.second})),
        Buckets(tracks.filter { it.isrc.isNotBlank() }.groupBy(::code)),
        tracks.sortedWith(order)
    )

    fun updated(track: Track): OfflineIndex = change(track.id,track)
    fun removed(id: String): OfflineIndex = change(id,null)
    private fun change(id: String, next: Track?): OfflineIndex {
        val old = exact[id]
        if (old == next) return this
        val list = sorted.toMutableList()
        if (old != null) list.removeAt(list.binarySearch(old,order))
        if (next != null) list.add(list.binarySearch(next,order).inv(),next)
        return OfflineIndex(exact.change(id,next),recordings.replace(old,next,::key),
            codes.replace(old,next) { code(it).ifBlank { null } },list)
    }

    fun match(track: Track): Track? {
        exact[track.id]?.let { return it }
        if (track.isrc.isNotBlank()) codes[track.isrc.trim().uppercase()]?.singleOrNull()?.let { return it }
        val key = key(track) ?: return null
        return recordings[key]?.singleOrNull {
            (it.isrc.isBlank() || track.isrc.isBlank() || it.isrc.equals(track.isrc,true)) &&
                abs(it.seconds - track.seconds) <= 2
        }
    }
    operator fun contains(track: Track) = match(track) != null
    fun owns(track: Track) = exact[track.id] != null

    private companion object {
        val order = compareBy(Track::title,Track::id)
        val separator = Regex("""\s+[-–—]\s+""")
        val keys = object : LinkedHashMap<Track, Pair<String,String>?>(256, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Track, Pair<String,String>?>) = size > 4096
        }
        private fun key(track: Track): Pair<String,String>? = synchronized(keys) {
            if (keys.containsKey(track)) keys[track] else computeKey(track).also { keys[track] = it }
        }
        private fun computeKey(track: Track): Pair<String,String>? {
            if (!track.id.startsWith("yt:") || track.seconds <= 0) return null
            val artist = lyricKey(lyricCredit(track.artist))
            val parts = track.title.replace(labels," ").split(separator,limit=2)
            val title = lyricKey(if (parts.size==2 && lyricKey(parts.first())==artist) parts.last() else parts.joinToString(" "))
            if (artist.isBlank() || title.isBlank()) return null
            return artist to title
        }
    }
}
