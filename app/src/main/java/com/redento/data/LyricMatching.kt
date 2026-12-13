package com.redento.data

import com.redento.domain.Track
import java.text.Normalizer
import kotlin.math.abs

internal val labels = Regex("""(?i)\s*[(\[]\s*(?:(?:official|oficial|full|hd|4k|music|vídeo|video|audio|áudio|lyrics?|letra|visualizer|clipe|videoclipe|m/v|mv|explicit|versão oficial|remastered(?: \d{4})?)\s*)+[)\]]""")
private val features = Regex("""(?i)\s+(?:[(\[]\s*)?(?:ft\.?|feat\.?|featuring|part\.?|com participação de)\s+.*$""")
private val symbols = Regex("""[^\p{L}\p{N}]+""")
internal fun lyricKey(text:String) = Normalizer.normalize(text.lowercase(),Normalizer.Form.NFD)
    .replace(Regex("""\p{M}+"""),"").replace(symbols," ").trim()
internal fun lyricCredit(artist:String) = artist.trim().removeSuffix(" - Topic").removeSuffix("VEVO").trim()
private val versionSuffix = Regex("""(?i)\s+(?:[-–—]\s*)?[(\[]?(?:live|ao vivo|acoustic|acústico|remix|instrumental|karaoke|sped up|slowed)\b.*$""")
internal fun lyricTitle(value:String) = value.replace(labels," ").replace(features) {
    versionSuffix.find(it.value)?.value.orEmpty()
}
    .replace(Regex("""\s+""")," ").trim()
internal fun lyricQuery(track:Track): Track {
    val clean = lyricTitle(track.title)
    val parts = clean.split(Regex("""\s+[-–—]\s+"""),limit=2)
    val credit=lyricCredit(track.artist)
    if(parts.size==2 && (credit.isBlank() || lyricKey(parts.first())==lyricKey(credit) ||
        lyricKey(parts.first()).startsWith(lyricKey(credit)+" "))) {
        return track.copy(title=parts.last().trim(),artist=credit.ifBlank { parts.first() })
    }
    return track.copy(title=clean,artist=credit)
}
internal fun lyricMatch(row:LyricResult,track:Track,artist:String):Boolean {
    val target=lyricKey(artist)
    val actual=lyricKey(lyricCredit(row.artistName))
    val credits=row.artistName.split(Regex("""(?i)\s+(?:&|ft\.?|feat\.?|featuring|x)\s+|,\s+"""))
    if(target.isEmpty() || (actual!=target && lyricKey(credits.first())!=target)) return false
    if(lyricKey(lyricTitle(row.trackName))!=lyricKey(track.title)) return false
    return track.seconds<=0 || row.duration==null || abs(row.duration-track.seconds)<=6
}
