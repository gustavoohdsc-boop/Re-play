package com.redento.domain

internal const val PROJECT_URL = "https://github.com/gustavoohdsc-boop/Re-play"

internal fun newerRelease(installed: String, tag: String): Boolean {
    fun parse(s: String): List<Int> {
        val raw = s.removePrefix("v")
        require(Regex("""\d{1,6}\.\d{1,6}\.\d{1,6}""").matches(raw))
        return raw.split('.').map(String::toInt)
    }
    val current = parse(installed)
    val latest = parse(tag)
    return latest.indices.firstOrNull { latest[it] != current[it] }?.let { latest[it] > current[it] } ?: false
}
