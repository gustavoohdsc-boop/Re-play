package com.redento.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.R
import com.redento.domain.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val pt = Locale.forLanguageTag("pt-BR")
private val shortDay = DateTimeFormatter.ofPattern("d MMM yy", pt)
private val dayName = DateTimeFormatter.ofPattern("EEE, d MMM", pt)
private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", pt)

internal fun listeningTime(ms: Long): String {
    val minutes = ms / 60000
    return when {
        ms <= 0 -> "0 min"
        ms < 1000 -> "<1 s"
        minutes == 0L -> "${ms / 1000} s"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}
private fun playsLabel(n: Int) = if (n == 1) "1 vez" else "$n vezes"
internal fun daysLabel(n: Int) = if (n == 1) "1 dia" else "$n dias"

@Composable
internal fun ListeningCategories(podcasts: Boolean, select: (Boolean) -> Unit) {
    FilterRail(listOf("Músicas", "Podcasts"), if (podcasts) 1 else 0) { select(it == 1) }
}

@Composable
internal fun StatsScreen(model: MusicModel, recap: (Boolean) -> Unit, search: (Boolean) -> Unit) {
    var podcasts by rememberSaveable { mutableStateOf(false) }
    val events by model.plays.collectAsStateWithLifecycle()
    var period by rememberSaveable { mutableStateOf(Period.WEEKS) }
    var kind by rememberSaveable(podcasts) { mutableStateOf(ChartKind.TRACK) }
    var byTime by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable(period, kind, podcasts) { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val first = periodStart(period, today)
    val stats = key(period, today, zone, podcasts) {
        val selected = podcasts
        produceState<Statistics?>(null, events) {
            value = withContext(Dispatchers.Default) { statistics(events, first, today, zone, selected) }
        }.value
    }
    val list = rememberLazyListState()
    val c = MaterialTheme.colorScheme
    val header: @Composable () -> Unit = {
        PageHeader("Seu ritmo", trailing = {
            FilledTonalButton({ recap(podcasts) }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Text("Retrospectiva", fontWeight = FontWeight.Bold)
            }
        })
        ListeningCategories(podcasts) {
            podcasts = it
            list.requestScrollToItem(0)
        }
        FilterRail(Period.entries.map { it.label }, period.ordinal) {
            period = Period.entries[it]
            list.requestScrollToItem(0)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 390.dp || LocalDensity.current.fontScale > 1.3f
        if (stats == null) {
            Column { header(); LoadContent(Load.Busy) {} }
            return@BoxWithConstraints
        }
        Column(Modifier.fillMaxSize()) {
            if (!compact) header()
            val start = first ?: stats.calendar.keys.minOrNull() ?: today
            val ranks = remember(stats, kind, byTime) { stats.chart(kind, byTime) }
            val shown = if (expanded) ranks.take(100) else ranks.take(5)
            val top = remember(ranks) { ranks.take(100).map { it.songs.first() } }
            LazyColumn(state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                if (compact) item { header() }
                if (stats.totalMs == 0L) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            RecordArt(Modifier.size(126.dp))
                            Text(if (podcasts) "Seus podcasts" else "Sua trilha começa aqui", style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 22.dp))
                            Text("Ouça ${if (podcasts) "um episódio" else "uma faixa"} por 30 segundos para entrar no ranking. Se você já ouviu, experimente outro período.",
                                Modifier.padding(vertical = 12.dp), color = c.onSurfaceVariant)
                            Button({ search(podcasts) }) { Text(if (podcasts) "Encontrar podcasts" else "Encontrar músicas") }
                        }
                    }
                    return@LazyColumn
                }
                item { ListeningSummary(stats, start, today) }
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Seu top", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black, letterSpacing = (-.8).sp)
                        TextButton({ byTime = !byTime }, Modifier.semantics {
                            stateDescription = if (byTime) "Por tempo" else "Por reproduções"
                        }) {
                            Text(if (byTime) "Por tempo" else "Por reproduções")
                            Spacer(Modifier.width(6.dp))
                            Glyph(R.drawable.ic_sort, "Alternar ordem do ranking")
                        }
                    }
                    FilterRail(if (podcasts) listOf("Episódios", "Programas") else ChartKind.entries.map { it.label }, kind.ordinal) { kind = ChartKind.entries[it] }
                }
                if (shown.isEmpty()) item {
                    Empty(if (stats.tracks.isEmpty()) "O ranking conta escutas de pelo menos 30 segundos."
                        else if (podcasts) "Sem programas neste período."
                        else "Sem dados de ${kind.label.lowercase()} nas faixas deste período.")
                }
                itemsIndexed(shown, key = { _, rank -> "rank:${kind.name}:${rank.id}" }) { index, rank ->
                    RankRow(rank, index, kind, byTime, ranks.first(), Modifier.animateItem()) {
                        if (kind == ChartKind.TRACK) model.transport.startAt(top, index)
                        else model.transport.startAt(rank.songs, 0)
                    }
                }
                if (ranks.size > 5) item {
                    TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
                        Text(if (expanded) "Mostrar menos" else "Ver top ${minOf(100, ranks.size)}")
                    }
                }
                if (ranks.isNotEmpty()) item {
                    Text(if (podcasts) "Escutas de 30 s ou mais. Toque para ouvir os episódios." else "Escutas de 30 s ou mais. Toque para ouvir ${if (kind == ChartKind.TRACK) "a partir da faixa" else "as músicas de cada grupo"}.",
                        Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant)
                }
                item { Section("Seus hábitos") }
                item { key(period, podcasts) { HourPanel(stats) } }
                item { key(period, podcasts) { CalendarPanel(stats.calendar, start, today) } }
            }
        }
    }
}

@Composable
private fun ListeningSummary(stats: Statistics, first: LocalDate, last: LocalDate) {
    val c = MaterialTheme.colorScheme
    val trend = growthPercent(stats.totalMs, stats.previousMs)
    Column(Modifier.padding(horizontal = 16.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(petal, Color(0xFFFFC1D1), Color(0xFFFFCE9D))))) {
            val disc = (maxWidth * .44f).coerceAtMost(188.dp)
            val style = if (stats.podcasts) MotionStyle.VOICE else motionFor(stats.genres.firstOrNull()?.name.orEmpty())
            Box(Modifier.align(Alignment.CenterEnd).offset(x = disc * .18f).size(disc)
                .background(ink, CircleShape), contentAlignment = Alignment.Center) {
                MotionArt(style, Modifier.fillMaxSize(.65f), Color(style.tint), continuous = false)
            }
            Column(Modifier.padding(start = 18.dp, end = disc * .75f, top = 18.dp, bottom = 18.dp)) {
                Eyebrow("Tempo ouvido", ink)
                val animated = androidx.compose.animation.core.animateFloatAsState(stats.totalMs.toFloat(), androidx.compose.animation.core.tween(if (LocalReduceMotion.current) 0 else 480), label="Tempo ouvido")
                val time = listeningTime(if (animated.value == stats.totalMs.toFloat()) stats.totalMs else animated.value.toLong())
                Text(time, color = ink, fontWeight = FontWeight.Black, letterSpacing = (-1.6).sp,
                    fontSize = if (time.length > 9) 30.sp else 38.sp, lineHeight = 42.sp)
                Text("${first.format(shortDay)} – ${last.format(shortDay)}", color = ink,
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(12.dp))
                if (trend != null) {
                    Text(when {
                        trend > 0 -> "+$trend% sobre o período anterior"
                        trend < 0 -> "$trend% sobre o período anterior"
                        else -> "Igual ao período anterior"
                    }, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                } else Text("${daysLabel(stats.calendar.size)} com ${if (stats.podcasts) "podcasts" else "música"}", color = ink,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        val busiest = remember(stats.calendar) { stats.calendar.maxByOrNull { it.value } }
        if (busiest != null) {
            val progress = entrance(stats.calendar, 540)
            val recentDays = remember(stats.calendar, last) {
                (13 downTo 0).map { stats.calendar[last.minusDays(it.toLong())] ?: 0L }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)
                .background(c.surfaceContainer, RoundedCornerShape(18.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Dia recorde", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    Text("${busiest.key.format(shortDay)} · ${listeningTime(busiest.value)}", fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Canvas(Modifier.size(102.dp, 30.dp)) {
                        val step = size.width / 14
                        recentDays.forEachIndexed { i, value ->
                            val x = (i + .5f) * step
                            val height = value.toFloat() / busiest.value.coerceAtLeast(1) * (size.height - step)
                            drawLine(if (value == 0L) c.outlineVariant else c.primary,
                                Offset(x, size.height - step / 2),
                                Offset(x, size.height - step / 2 - height * progress.value),
                                step * .6f, StrokeCap.Round)
                        }
                    }
                    Text("Últimos 14 dias", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Média diária" to listeningTime(stats.dailyMs), "Sequência" to daysLabel(stats.streak))
                .forEachIndexed { i, (label, value) ->
                    Column(Modifier.weight(1f).background(c.surfaceContainer, RoundedCornerShape(18.dp)).padding(14.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                        Text(value, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge,
                            color = if (i == 0) c.primary else c.secondary)
                    }
                }
        }
    }
}

@Composable
private fun RankRow(rank: Rank, index: Int, kind: ChartKind, byTime: Boolean, best: Rank,
                    modifier: Modifier, play: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val value = if (byTime) listeningTime(rank.ms) else playsLabel(rank.plays)
    val ratio = if (byTime) rank.ms.toFloat()/best.ms else rank.plays.toFloat()/best.plays
    val progress by animateFloatAsState(ratio, tween(350), label = "Ranking")
    val subtitle = when (kind) {
        ChartKind.TRACK, ChartKind.ALBUM -> rank.songs.first().artist
        else -> if (rank.songs.first().isEpisode) {
            if (rank.songs.size == 1) "1 episódio" else "${rank.songs.size} episódios"
        } else if (rank.songs.size == 1) "1 faixa" else "${rank.songs.size} faixas"
    }
    val shape = if (kind == ChartKind.ARTIST) CircleShape else RoundedCornerShape(8.dp)
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(16.dp))
        .background(if (index == 0) c.secondary.copy(alpha = .11f) else Color.Transparent)
        .clickable(onClickLabel = "Ouvir ${rank.name}", onClick = play)
        .padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((index + 1).toString(), Modifier.widthIn(min = 32.dp), color = if (index == 0) c.secondary else c.onSurfaceVariant,
            fontSize = if (index < 9) 22.sp else 16.sp, fontWeight = FontWeight.Black)
        Cover(rank.cover, Modifier.size(52.dp), rank.name, shape = shape)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(rank.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(7.dp))
            Box(Modifier.fillMaxWidth().height(3.dp).background(c.surfaceContainerHigh, CircleShape)) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Brush.horizontalGradient(listOf(c.secondary,c.primary)), CircleShape))
            }
        }
        Text(value, Modifier.widthIn(max = 78.dp), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(22.dp)).padding(16.dp),
        content = content)
}

@Composable
private fun HourPanel(stats: Statistics) {
    val c = MaterialTheme.colorScheme
    val max = stats.hours.max().coerceAtLeast(1)
    val peak = stats.peakHour ?: 0
    var selected by rememberSaveable(peak) { mutableIntStateOf(peak) }
    Panel {
        Eyebrow("Hora de pico · ${peak}h")
        Text("Dia mais ativo · ${stats.peakDay?.getDisplayName(TextStyle.FULL, pt)}",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ selected = (selected + 23) % 24 }) { Glyph(R.drawable.ic_next, "Hora anterior", Modifier.rotate(180f)) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text("${selected}h · ${listeningTime(stats.hours[selected])}", color = c.primary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            IconButton({ selected = (selected + 1) % 24 }) { Glyph(R.drawable.ic_next, "Próxima hora") }
        }
        val grow = entrance(stats.hours, 620)
        Canvas(Modifier.fillMaxWidth().height(98.dp).pointerInput(Unit) {
            detectTapGestures { selected = hourAt(it.x / size.width) }
        }.semantics { contentDescription = "Tempo por hora. Use os botões para consultar cada horário." }) {
            val unit = size.width / 24
            stats.hours.forEachIndexed { i, ms ->
                val phase = (grow.value * 1.35f - i * .015f).coerceIn(0f, 1f)
                val h = (size.height * phase * (ms.toFloat() / max)).coerceAtLeast(4.dp.toPx())
                drawRoundRect(when {
                    i == selected -> c.secondary
                    ms == 0L -> c.onSurface.copy(alpha = .15f)
                    else -> c.primary
                }, Offset(unit * (i + .15f), size.height - h), Size(unit * .7f, h), CornerRadius(unit / 2))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("0h", "6h", "12h", "18h", "23h").forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun CalendarPanel(calendar: Map<LocalDate, Long>, first: LocalDate, last: LocalDate) {
    val c = MaterialTheme.colorScheme
    val max = calendar.values.max().coerceAtLeast(1)
    var epoch by rememberSaveable { mutableLongStateOf((calendar.keys.maxOrNull() ?: last).toEpochDay()) }
    val date = LocalDate.ofEpochDay(epoch).coerceIn(first, last)
    val month = YearMonth.from(date)
    val weeks = remember(month) { calendarCells(month).chunked(7) }
    Panel {
        Eyebrow("Calendário de escuta")
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ epoch = date.minusMonths(1).coerceAtLeast(first).toEpochDay() }, enabled = month > YearMonth.from(first)) {
                Glyph(R.drawable.ic_next, "Mês anterior", Modifier.rotate(180f))
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(month.format(monthName).replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Bold)
            }
            IconButton({ epoch = date.plusMonths(1).coerceAtMost(last).toEpochDay() }, enabled = month < YearMonth.from(last)) {
                Glyph(R.drawable.ic_next, "Próximo mês")
            }
        }
        Row {
            listOf("S","T","Q","Q","S","S","D").forEach {
                Box(Modifier.weight(1f).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                    Text(it, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        val shape = RoundedCornerShape(9.dp)
        weeks.forEach { week ->
            Row {
                week.forEach { cell ->
                    if (cell == null || cell !in first..last) Spacer(Modifier.weight(1f))
                    else {
                        val ms = calendar[cell] ?: 0
                        val bg = if (ms == 0L) c.surfaceContainerHigh else
                            lerp(c.surfaceContainerHigh, c.secondary, .28f + .72f * ms.toFloat()/max)
                        val chosen = date == cell
                        Box(Modifier.weight(1f).padding(2.dp).heightIn(min = 38.dp).clip(shape).background(bg)
                            .then(if (chosen) Modifier.border(2.dp, c.onSurface, shape) else Modifier)
                            .clickable { epoch = cell.toEpochDay() }.semantics {
                                selected = chosen
                                contentDescription = "${cell.format(dayName)}, ${listeningTime(ms)}"
                            }, contentAlignment = Alignment.Center) {
                            Text(cell.dayOfMonth.toString(), color = if (bg.luminance() > .18f) Color.Black else Color.White,
                                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Text("${date.format(dayName)} · ${listeningTime(calendar[date] ?: 0)}", Modifier.padding(top = 14.dp),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Menos", style = MaterialTheme.typography.labelSmall)
            repeat(5) { Box(Modifier.size(14.dp).background(lerp(c.surfaceContainerHigh, c.secondary, it / 4f), RoundedCornerShape(4.dp))) }
            Text("Mais", style = MaterialTheme.typography.labelSmall)
        }
    }
}
