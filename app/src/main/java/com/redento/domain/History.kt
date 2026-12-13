package com.redento.domain

import java.time.LocalDate
import java.time.ZoneId

internal data class HistoryDates(val today:Long,val yesterday:Long,val monday:Long)
internal fun historyDates(day:LocalDate, zone:ZoneId):HistoryDates {
    fun start(days:Long) = day.minusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
    return HistoryDates(start(0),start(1),start(day.dayOfWeek.value-1L))
}

internal val historySections = listOf("Hoje","Ontem","Esta semana","Anteriores")
internal data class HistoryItem(val track:Track,val section:Int,val time:Long,val count:Int,val latest:Boolean)
internal data class HistoryPage(val rows:List<HistoryItem>,val more:Boolean)

internal fun historyCaption(count:Int,time:Long,zone:ZoneId):String {
    val date = java.time.Instant.ofEpochMilli(time).atZone(zone)
    val label = when(count) {
        0 -> "Menos de 30 s"
        1 -> "1 reprodução"
        else -> "$count reproduções"
    }
    return label + "  ·  " + date.format(historyClock)
}
private val historyClock = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yy  HH:mm")
