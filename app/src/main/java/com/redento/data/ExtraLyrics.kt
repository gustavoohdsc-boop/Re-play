package com.redento.data

import com.redento.domain.*
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import kotlin.math.roundToLong

internal enum class VerseSource(val label:String) {
    MUSIC("YouTube Music"), BETTER("BetterLyrics · catálogo aberto"), CAPTIONS("Legendas do YouTube"), PT("Legendas em português")
}

internal fun timestamp(value:String?):Long? {
    val raw = value?.trim() ?: return null
    if (raw.endsWith("ms")) return raw.dropLast(2).toDoubleOrNull()?.takeIf { it in 0.0..86400000.0 }?.roundToLong()
    val parts=raw.removeSuffix("s").split(':')
    if (parts.drop(1).any { (it.toDoubleOrNull() ?: return null) !in 0.0..<60.0 }) return null
    if(parts.size !in 1..3) return null
    val seconds=parts.fold(0.0) { acc,n -> acc*60+(n.toDoubleOrNull() ?: return null) }
    return if(seconds in 0.0..86400.0) (seconds*1000).roundToLong() else null
}
internal fun stamp(ms:Long)=String.format(Locale.ROOT,"%02d:%02d.%03d",ms/60000,ms/1000%60,ms%1000)
internal fun ttml(xml:String):String {
    require(xml.length<=1_000_000 && !xml.contains("<!DOCTYPE",true) && !xml.contains("<!ENTITY",true))
    val output=StringBuilder()
    val parser=SAXParserFactory.newInstance().apply { isNamespaceAware=true }.newSAXParser()
    parser.parse(xml.byteInputStream(),object:DefaultHandler(){
        var active=false
        var start: Long? = null
        var end: Long? = null
        val line = StringBuilder()
        override fun startElement(uri:String?,local:String?,q:String?,attrs:Attributes){
            val ms=timestamp(attrs.getValue("begin"))
            when {
                local=="p" -> {
                    active=true
                    start=ms
                    end=timestamp(attrs.getValue("end"))
                    line.clear()
                }
                active && local=="br" -> line.append(' ')
                active && local=="span" && ms!=null -> {
                    if (start==null) start=ms
                    line.append("<").append(stamp(ms)).append(">")
                }
            }
        }
        override fun characters(ch:CharArray,start:Int,length:Int) {
            if(active) line.append(String(ch,start,length).replace('\n',' '))
        }
        override fun endElement(uri:String?,local:String?,q:String?) {
            if(local=="p" && active){
                active=false
                val begin=start ?: return
                output.append("[").append(stamp(begin)).append("]").append(line.toString().trim())
                end?.takeIf { it>begin }?.let { output.append("<").append(stamp(it)).append(">") }
                output.appendLine()
            }
        }
    })
    return output.toString()
}
