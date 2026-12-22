package com.redento.ui

import androidx.core.content.edit
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.domain.Track
import com.redento.domain.isEpisode
import com.redento.domain.SLEEP_AT_END
import com.redento.domain.QueueSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.redento.domain.queueSummary
import com.redento.domain.artistName
import com.redento.domain.counted
import com.redento.domain.dropIndex
import com.redento.domain.speedLabel
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.selected
import com.redento.domain.shareText
import com.redento.domain.artistCard
import com.redento.R
import com.redento.domain.activeLyricIndex
import com.redento.domain.playbackTime as clock
import com.redento.domain.displayedPosition
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.redento.data.VerseSource
import androidx.compose.animation.core.*

@Composable
private fun PlayButton(state: PlayerState, model: MusicModel, large: Boolean) {
    val pause = state.canPause
    val colors = MaterialTheme.colorScheme
    FilledIconButton(onClick = model.transport::toggle, modifier = Modifier.size(if (large) 68.dp else 48.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = if (large) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
            contentColor = if (large) colors.onPrimaryContainer else colors.onSurface),
        shape = CircleShape) {
        Box(contentAlignment = Alignment.Center) {
            if (state.buffering) CircularProgressIndicator(Modifier.size(if (large) 52.dp else 36.dp),color=LocalContentColor.current,strokeWidth=2.dp)
            Icon(painterResource(if (pause) R.drawable.ic_pause else R.drawable.ic_play),
                if (pause) "Pausar" else "Reproduzir", Modifier.size(if (large) 32.dp else 24.dp))
        }
    }
}

@Composable
internal fun MiniPlayer(state: PlayerState, model: MusicModel, open: () -> Unit) {
    val track = state.track ?: return
    val time = model.transport.seconds.collectAsStateWithLifecycle()
    val likes by model.likedIds.collectAsStateWithLifecycle()
    val liked = track.id in likes
    var tone by artworkTone(track.art)
    Surface(Modifier.fillMaxWidth().trackSwipe(track.id) { if (it < 0) model.transport.next() else model.transport.previous() }.clickable(onClick = open),
        color = artworkSurface(tone), contentColor = MaterialTheme.colorScheme.onSurface) {
        Column {
            LinearProgressIndicator(progress = { if (state.duration > 0) (time.value/state.duration).coerceIn(0f,1f) else 0f },
                color=MaterialTheme.colorScheme.primary,trackColor=MaterialTheme.colorScheme.onSurface.copy(alpha=.14f),
                strokeCap=androidx.compose.ui.graphics.StrokeCap.Butt,gapSize=0.dp,drawStopIndicator={},
                modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(track.art, Modifier.size(46.dp), track.title, onTone = { tone = it })
                Crossfade(track,Modifier.weight(1f),tween(220),label="Faixa atual") { song ->
                    Column(Modifier.padding(horizontal=10.dp)) {
                        Text(song.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                        Text(song.artist,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                    }
                }
                IconToggleButton(liked, { model.like(track) },
                    colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = MaterialTheme.colorScheme.primary)) {
                    Glyph(if (liked) R.drawable.ic_heart_full else R.drawable.ic_heart, if (liked) "Remover curtida" else "Curtir")
                }
                PlayButton(state, model, false)
                if (track.isEpisode) TextButton({ model.transport.jump(30) }, contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(48.dp).semantics { contentDescription = "Avançar 30 segundos" }) { Text("+30") }
                else IconButton(model.transport::next, enabled = state.nextTrack != null) { Glyph(R.drawable.ic_forward, "Próxima") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullPlayer(state: PlayerState, model: MusicModel, back: () -> Unit) {
    val track = state.track ?: run { Empty("Escolha uma faixa para tocar."); return }
    val colors = MaterialTheme.colorScheme
    var sheet by remember { mutableStateOf<Int?>(null) }
    val likes by model.likedIds.collectAsStateWithLifecycle()
    val liked = track.id in likes
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("player-look",0) }
    var vinyl by remember { mutableStateOf(prefs.getBoolean("vinyl",true)) }
    fun flip() { vinyl = !vinyl; prefs.edit { putBoolean("vinyl", vinyl) } }
    var more by remember(track.id) { mutableStateOf(false) }
    var shareFrom by remember(track.id) { mutableLongStateOf(0L) }
    fun share(start: Long = 0) {
        more = false
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, track.shareText(start))
        }
        context.startActivity(android.content.Intent.createChooser(send, if (track.isEpisode) "Compartilhar episódio" else "Compartilhar música"))
    }
    val sound by model.sound.collectAsStateWithLifecycle()
    var showSound by remember { mutableStateOf(false) }
    if (showSound) SoundSheet(model) { showSound = false }
    val repeatLabel = listOf("Desativado", "Uma faixa", "Toda a fila").getOrElse(state.repeatMode) { "Desativado" }
    var tone by artworkTone(track.art)
    BoxWithConstraints(Modifier.fillMaxSize().background(artworkGradient(tone))) {
        val compact = maxHeight < 640.dp
        val available = (maxHeight - 364.dp).coerceAtLeast(128.dp)
        val artSize = minOf((maxWidth - 36.dp).coerceAtLeast(1.dp), available,
            (maxHeight * .44f).coerceIn(128.dp, 480.dp))
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 600.dp).fillMaxSize()
            .verticalScroll(rememberScrollState()).padding(horizontal = if (compact) 12.dp else 18.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Glyph(R.drawable.ic_down, "Recolher player") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val sources by model.engines.sources.collectAsStateWithLifecycle()
                    val source = sources[track.id] ?: if (track.id.startsWith("downtify:")) "Downtify" else ""
                    Text(if (state.buffering) "Preparando áudio…" else source, style = MaterialTheme.typography.labelMedium)
                    if (sound.enabled || sound.normalize) Text(
                        listOfNotNull(sound.preset.takeIf { sound.enabled }, "Volume automático".takeIf { sound.normalize }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val downloaded by model.downloadedIds.collectAsStateWithLifecycle()
                if (track in downloaded) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_check, "Disponível offline") }
                } else IconButton({ model.download(track) }) { Glyph(R.drawable.ic_download, if (track.isEpisode) "Baixar episódio" else "Baixar faixa") }
            }
            val zoom by animateFloatAsState(if(state.playing) 1f else .95f,tween(350),label="Capa")
            Box(Modifier.size(artSize).graphicsLayer { scaleX=zoom;scaleY=zoom }
                .trackSwipe(track.id) { if(it<0) model.transport.next() else model.transport.previous() }
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                    onClickLabel = if (vinyl) "Ver capa" else "Ver vinil", onClick = ::flip),
                contentAlignment = Alignment.Center) {
                Crossfade(vinyl,animationSpec=tween(280),label="Visual do player") { disc ->
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                        if (disc) RecordArt(Modifier.fillMaxSize().shadow(16.dp,CircleShape),petal,state.playing, continuous = true)
                        val shape = if (disc) CircleShape else tileShape
                        Crossfade(track,Modifier.fillMaxSize(if(disc) .68f else 1f)
                            .shadow(if (disc) 0.dp else 12.dp,shape),
                            tween(280),label="Troca de capa") { song ->
                            Cover(song.art,Modifier.fillMaxSize(),song.title,shape=shape,largeSong=song,
                                onTone={ if(song.id==track.id) tone=it })
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.headlineSmall)
                    Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
                val haptic=androidx.compose.ui.platform.LocalHapticFeedback.current
                val heart by animateFloatAsState(if(liked) 1.18f else 1f,spring(.39f,540f),label="Curtir")
                IconToggleButton(liked, {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    model.like(track)
                },modifier=Modifier.graphicsLayer { scaleX=heart;scaleY=heart }, colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = colors.primary)) {
                    Glyph(if (liked) R.drawable.ic_heart_full else R.drawable.ic_heart, if (liked) "Remover curtida" else "Curtir")
                }
                Box {
                    IconButton({
                        shareFrom = model.transport.lyricPositionMs() / 1000
                        more = true
                    }) { Glyph(R.drawable.ic_more,"Mais opções") }
                    val follows by model.follows.collectAsStateWithLifecycle()
                    DropdownMenu(more,{more=false}) {
                        track.artistCard()?.let { artist ->
                            val followed = follows.any { it.id == artist.id || artistName(it.name).equals(artistName(artist.name), true) }
                            DropdownMenuItem({ Text((if (followed) "Deixar de seguir " else "Seguir ") + artist.name) },
                                { more = false; model.follow(artist) })
                        }
                        DropdownMenuItem({ Text(if (vinyl) "Ver capa" else "Ver vinil") }, { more = false; flip() })
                        DropdownMenuItem({ Text(if (track.isEpisode) "Compartilhar episódio" else "Compartilhar música") }, { share() })
                        if (track.id.startsWith("yt:") && shareFrom > 0) {
                            DropdownMenuItem({ Text("Compartilhar a partir de ${clock(shareFrom.toFloat())}") },
                                { share(shareFrom) })
                        }
                        if(track.id.startsWith("yt:")) DropdownMenuItem({Text("Substituir fila por rádio")},{
                            more=false
                            model.transport.startRadio(track)
                        })
                        DropdownMenuItem({ Text("Adicionar ao fim da fila") },{more=false; model.enqueue(track)})
                    }
                }
            }
            key(track.id) { SeekBar(state.duration, model, track.isEpisode) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconToggleButton(state.shuffle, { model.transport.shuffle() }) { Glyph(R.drawable.ic_shuffle, "Embaralhar") }
                if (track.isEpisode) TextButton({ model.transport.jump(-15) }, contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(48.dp).semantics { contentDescription = "Voltar 15 segundos" }) { Text("−15") }
                else IconButton(model.transport::previous) { Glyph(R.drawable.ic_previous, "Anterior") }
                PlayButton(state, model, true)
                if (track.isEpisode) TextButton({ model.transport.jump(30) }, contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(48.dp).semantics { contentDescription = "Avançar 30 segundos" }) { Text("+30") }
                else IconButton(model.transport::next, enabled = state.nextTrack != null) { Glyph(R.drawable.ic_forward, "Próxima") }
                IconButton(model.transport::repeat) {
                    BadgedBox(badge = { if (state.repeatMode == 1) Badge { Text("1") } }) {
                        Icon(painterResource(R.drawable.ic_repeat), "Repetição · $repeatLabel",
                            tint = if (state.repeatMode != 0) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                val columns = if (maxWidth < 296.dp * LocalDensity.current.fontScale) 2 else 4
                Column {
                    repeat(4 / columns) { row ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            repeat(columns) { column ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    when (row * columns + column) {
                                        0 -> PlayerShortcut(if (state.queue.isEmpty()) "Fila" else "Fila (${state.queue.size})", R.drawable.ic_queue) { sheet = 0 }
                                        1 -> PlayerShortcut("Som", R.drawable.ic_sound, sound.enabled || sound.normalize) { showSound = true }
                                        2 -> SleepShortcut(model.transport, track.isEpisode)
                                        else -> if (track.isEpisode) {
                                            var speeds by remember { mutableStateOf(false) }
                                            PlayerShortcut(speedLabel(state.speed), R.drawable.ic_play, state.speed != 1f) { speeds = true }
                                            DropdownMenu(speeds, { speeds = false }) {
                                                listOf(.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                                                    DropdownMenuItem({ Text(speedLabel(speed)) }, { model.transport.speed(speed); speeds = false })
                                                }
                                            }
                                        } else PlayerShortcut("Letra", R.drawable.ic_lyrics) { sheet = 1 }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            state.nextTrack?.takeUnless { state.repeatMode == 1 }?.let { next ->
                Surface(onClick = model.transport::next, color = androidx.compose.ui.graphics.Color.Transparent, contentColor = colors.onSurface) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(next.art, Modifier.size(44.dp), next.title)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(if (state.shuffle) "A seguir, no aleatório" else "A seguir", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            Text(next.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Glyph(R.drawable.ic_forward, "Tocar próxima música")
                    }
                }
            }
        }
    }
    sheet?.let { tab ->
        if (tab == 1) androidx.compose.ui.window.Dialog(onDismissRequest = { sheet = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = artworkSurface(tone), contentColor = MaterialTheme.colorScheme.onSurface) {
                key(track.id) { LyricStage(state, model) { sheet = null } }
            }
        } else ModalBottomSheet(onDismissRequest = { sheet = null },
            sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
            QueueSheet(state, model)
        }
    }
}

@Composable
private fun SleepShortcut(transport: Transport, episode: Boolean) {
    var open by remember { mutableStateOf(false) }
    val until by transport.sleepUntil.collectAsStateWithLifecycle()
    val remaining by produceState(0L, until) {
        do {
            value = (until - System.currentTimeMillis()).coerceAtLeast(0L)
            if (value > 0) kotlinx.coroutines.delay(minOf(value, 1000L))
        } while (value > 0)
    }
    val atEnd = until == SLEEP_AT_END
    val active = atEnd || remaining > 0
    val label = when {
        atEnd -> "Ao fim"
        active -> clock(((remaining + 999) / 1000).toFloat())
        else -> "Timer"
    }
    Box {
        PlayerShortcut(label, R.drawable.ic_timer, active) { open = true }
        DropdownMenu(open, { open = false }) {
            if (active) {
                if (!atEnd) DropdownMenuItem({ Text("Adicionar 5 minutos") }, { transport.extendSleep(); open = false })
                DropdownMenuItem({ Text("Desativar temporizador") }, { transport.sleep(0); open = false })
                HorizontalDivider()
            }
            if (!atEnd) DropdownMenuItem({
                Text(if (episode) "Pausar ao fim do episódio" else "Pausar ao fim da música")
            }, { transport.sleepAtEnd(); open = false })
            listOf(5, 10, 15, 30, 45, 60).forEach { minutes ->
                DropdownMenuItem({ Text("Pausar em $minutes min") }, { transport.sleep(minutes); open = false })
            }
        }
    }
}

@Composable
private fun PlayerShortcut(label: String, icon: Int, active: Boolean = false, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.clip(tileShape).background(if (active) colors.onSurface.copy(alpha = .12f) else androidx.compose.ui.graphics.Color.Transparent)
        .clickable(onClick = click).semantics { selected = active }
        .sizeIn(minWidth = 56.dp, minHeight = 52.dp).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Glyph(icon, null)
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(duration: Float, model: MusicModel, episode: Boolean) {
    val remaining by model.transport.showRemaining.collectAsStateWithLifecycle()
    val time by model.transport.seconds.collectAsStateWithLifecycle()
    var seeking by remember { mutableStateOf<Float?>(null) }
    val total = if (duration > 0f) duration else 1f
    val position = displayedPosition(seeking ?: time, duration)
    val progress = if (duration > 0f) position else 0f
    val colors = MaterialTheme.colorScheme
    Column {
        val slider = remember(total) { SliderState(progress, trackRange = 0f..total) }
        slider.value = progress
        Slider(slider, { seeking = it }, enabled = duration > 0,
            thumb = { Box(Modifier.size(14.dp).background(colors.primary,CircleShape)) },
            track = {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha=.18f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress / total)
                        .background(colors.primary))
                }
            },
            onValueChangeFinished = {
                if (duration > 0f) seeking?.let { model.transport.seek(displayedPosition(it, duration)) }
                seeking = null
            },
            modifier = Modifier.semantics { contentDescription = if (episode) "Posição do episódio" else "Posição da música" })
        // Closes the empty half of the slider's 48 dp touch target.
        Row(Modifier.fillMaxWidth().offset(y = (-10).dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(clock(position), style = MaterialTheme.typography.labelSmall)
            val right = when {
                duration <= 0 -> "—"
                remaining -> "−" + clock((duration - position).coerceAtLeast(0f))
                else -> clock(duration)
            }
            Box(Modifier.clickable(enabled = duration > 0,
                onClickLabel = if (remaining) "Mostrar duração total" else "Mostrar tempo restante",
                onClick = model.transport::toggleRemaining)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                contentAlignment = Alignment.CenterEnd) {
                Text(right, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun trackMatches(tracks: List<Track>, query: String): List<IndexedValue<Track>>? {
    val search = remember(tracks) { QueueSearch(tracks) }
    return key(search, query) {
        val rows by produceState<List<IndexedValue<Track>>?>(
            if (query.isBlank()) search.all else null
        ) {
            if (query.isNotBlank()) value = withContext(Dispatchers.Default) { search.matches(query) }
        }
        rows
    }
}

@Composable
private fun QueueSheet(state: PlayerState, model: MusicModel) {
    var query by remember { mutableStateOf("") }
    var showEarlier by remember(state.track, state.earlier) { mutableStateOf(false) }
    var confirm by remember(state.track, state.queue) { mutableStateOf(false) }
    val result = trackMatches(state.queue, query)
    val matches = result.orEmpty()
    val summary = remember(state.queue) { queueSummary(state.queue) }
    val canMove = !state.shuffle && query.isBlank()
    val colors = MaterialTheme.colorScheme
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Limpar próximos itens?") },
        text = { Text("Remover $summary da fila? O áudio atual será mantido.") },
        confirmButton = {
            TextButton({ confirm = false; model.transport.clearUpcoming(state.queue) }) {
                Text("Limpar", color = colors.error)
            }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } }
    )
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    // A queue change invalidates the indices, so it also ends any drag in progress.
    var dragged by remember(state.queue) { mutableStateOf<Int?>(null) }
    var dragY by remember(state.queue) { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(0) }
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.78f), state = list) {
        item {
            state.track?.let { current ->
                ListItem(
                    overlineContent = { Text(if (state.playing) "Tocando agora" else if (current.isEpisode) "Episódio atual" else "Faixa atual", color = colors.secondary) },
                    content = { Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(current.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Cover(current.art, Modifier.size(48.dp), current.title) },
                    trailingContent = { PlayButton(state, model, false) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).clip(tileShape),
                    colors = ListItemDefaults.colors(containerColor = colors.surfaceContainerHigh)
                )
            }
            if (state.earlier.isNotEmpty()) {
                TextButton({ showEarlier = !showEarlier }, Modifier.padding(horizontal = 8.dp)) {
                    Glyph(R.drawable.ic_previous, null)
                    Text(if (showEarlier) "Ocultar anteriores" else "Anteriores (${state.earlier.size})",
                        Modifier.padding(start = 8.dp))
                }
            }
        }
        if (showEarlier) items(state.earlier.size) { index ->
            val song = state.earlier[index]
            ListItem(
                content = { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { Cover(song.art, Modifier.size(40.dp), song.title) },
                modifier = Modifier.clickable { model.transport.skipTo(state.earlier, index, backward = true) }
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text("A seguir", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (state.queue.isNotEmpty() && query.isBlank()) {
                    TextButton({ confirm = true }) { Text("Limpar próximas") }
                }
            }
            if (state.shuffle) Text("Desative o aleatório para mover faixas.",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            if (state.queue.size > 5 || query.isNotEmpty()) {
                OutlinedTextField(query, { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    label = { Text("Buscar na fila") },
                    trailingIcon = { if (query.isNotEmpty()) TextButton({ query = "" }) { Text("Limpar") } })
            }
            if (state.queue.isEmpty()) Empty(if (state.earlier.isEmpty()) "A fila está vazia." else "Fim da fila.")
            else if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (matches.isEmpty()) Empty("Nenhum resultado na fila.")
            else if (query.isNotBlank()) Text(
                counted(matches.size, "resultado", "resultados"),
                Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium, color = colors.secondary
            )
        }
        items(matches) { (index, item) ->
            var menu by remember(index, item.id, state.queue) { mutableStateOf(false) }
            ListItem(
                content = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(item.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { Cover(item.art, Modifier.size(40.dp), item.title) },
                trailingContent = {
                    Box {
                        IconButton({ menu = true }, modifier = Modifier
                            .semantics { contentDescription = "Opções de ${item.title}" }
                            .pointerInput(index, state.queue, canMove) {
                                if (!canMove) return@pointerInput
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragged = index; dragY = 0f },
                                    onDrag = { change, amount -> change.consume(); dragY += amount.y },
                                    onDragCancel = { dragged = null },
                                    onDragEnd = {
                                        val target = dropIndex(index, dragY, rowHeight, state.queue.lastIndex)
                                        if (target == index) dragged = null
                                        else model.transport.move(state.queue, index, target)
                                    }
                                )
                            }) { Glyph(if (canMove) R.drawable.ic_queue else R.drawable.ic_more, null) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Remover da fila") }, { menu = false; model.transport.remove(state.queue, index) })
                            if (canMove && index > 0) DropdownMenuItem({ Text("Mover para o início") },
                                { menu = false; model.transport.move(state.queue, index, 0) })
                            if (canMove && index < state.queue.lastIndex) DropdownMenuItem({ Text("Mover para o fim") },
                                { menu = false; model.transport.move(state.queue, index, state.queue.lastIndex) })
                            if (canMove) DropdownMenuItem({ Text("Mover para cima") }, { model.transport.move(state.queue, index, index - 1); menu = false }, enabled = index > 0)
                            if (canMove) DropdownMenuItem({ Text("Mover para baixo") }, { model.transport.move(state.queue, index, index + 1); menu = false }, enabled = index < state.queue.lastIndex)
                        }
                    }
                },
                modifier = Modifier.zIndex(if (dragged == index) 1f else 0f)
                    .onSizeChanged { rowHeight = it.height }
                    .graphicsLayer {
                        val from = dragged ?: return@graphicsLayer
                        val target = dropIndex(from, dragY, rowHeight, state.queue.lastIndex)
                        translationY = when (index) {
                            from -> dragY
                            in (from + 1)..target -> -rowHeight.toFloat()
                            in target until from -> rowHeight.toFloat()
                            else -> 0f
                        }
                        shadowElevation = if (index == from) 6.dp.toPx() else 0f
                    }
                    .clickable { model.transport.skipTo(state.queue, index) }
            )
        }
    }
}

@Composable
private fun LyricStage(state: PlayerState, model: MusicModel, close: () -> Unit) {
    val track = state.track ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("lyrics-ui",0) }
    var find by remember { mutableStateOf(false) }
    if(find) FindLyrics(track,model.transport){find=false}
    var adjust by remember { mutableStateOf(false) }
    val delayKey="offset:"+track.id
    var shift by remember(track.id) { mutableIntStateOf(prefs.getInt(delayKey,0)) }
    val status by model.transport.verseStatus.collectAsStateWithLifecycle()
    var smooth by remember { mutableStateOf(prefs.getBoolean("smooth-scroll",false)) }
    var animated by remember { mutableStateOf(prefs.getBoolean("motion",true)) }
    var menu by remember { mutableStateOf(false) }
    val import = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) model.importLyrics(track,uri) }
    val c = MaterialTheme.colorScheme
    val lines = (state.lyrics as? Load.Ready)?.value?.lines.orEmpty()
    val position = produceState(model.transport.lyricPositionMs()+shift,state.playing,animated,lines,shift,state.speed,track.id) {
        val clock = VerseClock()
        if (lines.isNotEmpty()) while (true) {
            if (animated && state.playing) withFrameMillis { frame ->
                value = clock.sample(frame, model.transport.lyricPositionMs(), state.speed) + shift
            }
            else { value = model.transport.lyricPositionMs()+shift; kotlinx.coroutines.delay(150) }
        }
    }
    val current by remember(lines) { derivedStateOf { activeLyricIndex(lines,position.value) } }
    val list = rememberLazyListState()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var follow by remember(lines) { mutableStateOf(true) }
    LaunchedEffect(dragging) { if (dragging) follow = false }
    val palette=if(c.surface.luminance()<.5f) nightVerse else dayVerse
    LaunchedEffect(current,follow,animated,smooth,lines) {
        if (follow && lines.isNotEmpty()) {
            val index=current.coerceAtLeast(0)
            if (verseScroll(animated,smooth,follow)) list.animateScrollToItem(index)
            else list.requestScrollToItem(index)
        }
    }
    var tone by artworkTone(track.art)
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to artworkSurface(tone),.22f to palette.base,1f to c.surface))
        .systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(close) { Glyph(R.drawable.ic_down,"Voltar ao player") }
            Cover(track.art,Modifier.size(46.dp),track.title,onTone={tone=it})
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(track.title,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                Text(track.artist,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
            }
            Box {
                IconButton({menu=true}) { Glyph(R.drawable.ic_more,"Opções da letra") }
                DropdownMenu(menu,{menu=false}) {
                    DropdownMenuItem({Text("Karaokê animado")},{
                        animated = !animated
                        prefs.edit { putBoolean("motion",animated) }
                        menu=false
                    },trailingIcon={Switch(animated,null)})
                    DropdownMenuItem({Text("Rolagem suave")},{
                        smooth=!smooth
                        prefs.edit { putBoolean("smooth-scroll",smooth) }
                        menu=false
                    },enabled=animated,trailingIcon={Switch(animated && smooth,null,enabled=animated)})
                    DropdownMenuItem({Text("Ajustar sincronia")},{adjust=!adjust;menu=false},enabled=lines.isNotEmpty())
                    HorizontalDivider()
                    DropdownMenuItem({Text("Buscar outra letra…")},{find=true;menu=false})
                    DropdownMenuItem({Text("Original · LRCLIB ou arquivo")},{model.retryLyrics();menu=false})
                    Text("Fontes online",Modifier.padding(horizontal=12.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium,color=c.secondary)
                    VerseSource.entries.filter { track.id.startsWith("yt:") || track.id.startsWith("spotify:track:") || it==VerseSource.BETTER }.forEach { source ->
                        DropdownMenuItem({Text(source.label)},{menu=false;model.transport.alternative(source)})
                    }
                    HorizontalDivider()
                    DropdownMenuItem({Text("Importar letra")},{menu=false;import.launch(arrayOf("*/*"))})
                }
            }
        }
        if(status.isNotEmpty()) Text(status,Modifier.padding(horizontal=22.dp).semantics { liveRegion=LiveRegionMode.Polite },
            color=c.primary,style=MaterialTheme.typography.labelMedium)
        AnimatedVisibility(adjust && lines.isNotEmpty()) {
            Surface(Modifier.padding(horizontal=16.dp),shape=tileShape,color=c.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("Sincronia desta música: ${shift} ms",style=MaterialTheme.typography.labelLarge)
                    fun change(ms:Int){
                        shift=ms.coerceIn(-10000,10000)
                        prefs.edit { putInt(delayKey,shift) }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                        TextButton({change(shift-250)}){Text("Atrasar")}
                        TextButton({change(0)}){Text("Zerar")}
                        TextButton({change(shift+250)}){Text("Adiantar")}
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(palette.base)) {
            val anchor=maxHeight*.24f
            val tail=maxHeight*.76f
            if(state.lyrics is Load.Failed) Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                Empty("Não foi possível consultar a letra desta música.")
                PinkButton({find=true}) {Text("Buscar outra letra")}
                TextButton(model::retryLyrics) {Text("Tentar novamente")}
            } else LoadContent(state.lyrics,model::retryLyrics) { lyric ->
                when {
                    lyric == null -> Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                        Empty("Letra indisponível para esta gravação.")
                        PinkButton({find=true}) {Text("Buscar outra letra")}
                        TextButton({import.launch(arrayOf("*/*"))}) {Text("Importar letra")}
                    }
                    lines.isEmpty() -> LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(24.dp)) {
                        items(lyric.plain.lines()) { Text(it,Modifier.padding(vertical=6.dp),fontSize=23.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold) }
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(start=22.dp,end=22.dp,top=anchor,bottom=tail)) {
                        itemsIndexed(lines) { i,line ->
                            val active = i == current
                            val color = when {
                                active -> palette.sung.first()
                                i < current -> palette.previous
                                else -> palette.upcoming
                            }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                                model.transport.seek(((line.ms-shift)/1000f).coerceAtLeast(0f))
                                follow = true
                            }.padding(vertical=10.dp,horizontal=4.dp)) {
                                if (animated && active && line.text.isNotBlank()) {
                                    val end = lines.getOrNull(i+1)?.ms ?: (state.duration*1000).toLong()
                                    SungLine(line,end,position,palette)
                                } else Text(line.text.ifBlank {"♪"},Modifier.fillMaxWidth(),
                                    style=verseStyle(),color=color)
                            }
                        }
                    }
                }
            }
            if (!follow && lines.isNotEmpty()) PinkButton({ follow=true },Modifier.align(Alignment.BottomCenter).padding(bottom=8.dp)) {
                Text("Voltar ao verso atual")
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            PlayButton(state,model,false)
            Spacer(Modifier.width(16.dp))
            Box(Modifier.weight(1f)) { key(track.id) { SeekBar(state.duration, model, track.isEpisode) } }
            IconButton(model.transport::next, enabled = state.nextTrack != null) { Glyph(R.drawable.ic_forward,"Próxima música") }
        }
    }
}
