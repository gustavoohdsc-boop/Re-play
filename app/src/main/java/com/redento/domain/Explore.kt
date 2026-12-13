package com.redento.domain

internal val styles = listOf("Pop","Rock","Funk","Hip hop","MPB","Eletrônica","Trap","Sertanejo","R&B","Indie","Samba","Pagode","Jazz","Metal","K-pop","Reggae","Forró","Lo-fi","Blues","Gospel","Punk","Soul","Phonk","Clássica")
private val styleHint = Regex("(?i)(?<![\\p{L}0-9])(" + styles.joinToString("|"){ Regex.escape(it) } + ")(?![\\p{L}0-9])")
internal fun favoriteStyles(history: List<Listening>, now: Long): List<String> {
    val scores = mutableMapOf<String,Long>()
    val labels = mutableMapOf<String,String>()
    for (play in history) {
        val age = now - play.timestamp
        if (play.track.isEpisode || play.ms < 30000 || age !in 0L..(90L*86400000)) continue
        val tag = musicGenre(play.track.genre).takeIf { it.length in 2..32 && it.none { ch -> ch in "/?#" } }
        val genre = tag ?: styleHint.find(play.track.title)?.value ?: continue
        val key = genre.lowercase()
        labels.getOrPut(key) { styles.find { it.equals(genre,true) } ?: genre }
        scores[key] = (scores[key] ?: 0L) + play.ms.coerceAtMost(600000L) *
            (if (age < 14L*86400000) 2 else 1) * (if (tag == null) 1 else 2)
    }
    return scores.keys.sortedByDescending { scores[it] }.take(4).map { labels.getValue(it) }
}
