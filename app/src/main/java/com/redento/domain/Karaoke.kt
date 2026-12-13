package com.redento.domain

data class WordCue(val at: Long, val index: Int)
private val inlineTime = Regex("""<(\d{1,6}):(\d{2})(?:[.:](\d{1,3}))?>""")

internal fun timedLine(start: Long, words: String, offset: Long): LyricLine {
    if ('<' !in words) return LyricLine(start,words)
    val clean = StringBuilder()
    val marks = mutableListOf<WordCue>()
    var cursor = 0
    for (m in inlineTime.findAll(words)) {
        clean.append(words,cursor,m.range.first)
        cursor = m.range.last+1
        val (min,sec,frac) = m.destructured
        if (sec.toInt() >= 60) continue
        val raw = min.toLong()*60000 + sec.toLong()*1000 + frac.padEnd(3,'0').toLong()
        if (offset > 0 && raw > Long.MAX_VALUE-offset) continue
        val time = (raw+offset).coerceAtLeast(start)
        if (marks.isEmpty() || time > marks.last().at) marks.add(WordCue(time,clean.length))
    }
    clean.append(words.substring(cursor))
    val trim = clean.length - clean.trimStart().length
    val text = clean.toString().trim()
    return LyricLine(start,text,marks.map { it.copy(index=(it.index-trim).coerceIn(0,text.length)) })
}

// Position in the original UTF-16 text, shared with Compose's text layout.
internal fun LyricLine.sungUntil(now: Long, end: Long): Float {
    if (now < ms || text.isEmpty()) return 0f
    var left = ms
    var index = 0
    for (mark in cues) {
        if (mark.at > end && end > ms) break
        if (now < mark.at) return index + (mark.index-index) * ((now-left).toFloat()/(mark.at-left))
        left = mark.at
        index = mark.index
    }
    val estimate = (text.length * 160L).coerceIn(2500L, 9000L)
    val span = if (end > left) (end-left).coerceAtMost(estimate) else 4000L
    return index + (text.length-index)*((now-left).toFloat()/span).coerceIn(0f,1f)
}
