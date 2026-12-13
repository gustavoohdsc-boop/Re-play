package com.redento.domain

data class PlaylistChanges(val before: List<String>, val added: List<Track>, val absent: List<Track>)

fun playlistChanges(local: List<Track>, remote: List<Track>): PlaylistChanges {
    val ids = local.map(Track::id)
    val known = ids.toHashSet()
    val remoteIds = mutableSetOf<String>()
    val added = remote.filter { remoteIds.add(it.id) && it.id !in known }
    return PlaylistChanges(ids, added, local.filter { it.id !in remoteIds })
}

data class TripInventory(val ready: List<Track>, val missing: List<Track>, val estimatedBytes: Long)
fun tripInventory(tracks: List<Track>, offline: Set<String>): TripInventory {
    val (ready, missing) = tracks.distinctBy(Track::id).partition { it.id in offline }
    // Estimate only. Assume 160 kbit/s and 3:30 if duration is unknown.
    return TripInventory(ready, missing, missing.sumOf { (if (it.seconds > 0) it.seconds else 210) * 20_000L })
}
