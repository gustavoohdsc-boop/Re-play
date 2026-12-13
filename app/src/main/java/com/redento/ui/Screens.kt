package com.redento.ui

import androidx.compose.animation.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import android.net.Uri
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import coil3.request.allowHardware
import com.redento.data.transferState
import androidx.work.WorkInfo
import com.redento.R
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import coil3.compose.AsyncImage
import com.redento.domain.*

private val destinations = listOf("home" to "Início", "search" to "Busca",
    "library" to "Biblioteca", "stats" to "Resumo", "settings" to "Perfil")
private val tabRoutes = destinations.map { it.first }
private fun tabDirection(from: String?, to: String?): Int {
    val source = tabRoutes.indexOf(from)
    val target = tabRoutes.indexOf(to)
    if (source < 0 || target < 0) return 0
    return target.compareTo(source)
}

private fun enterPage(from: String?, to: String?): EnterTransition {
    val direction = tabDirection(from, to)
    return when {
        direction != 0 -> slideInHorizontally(tween(255)) { direction * it }
        to == "player" -> slideInVertically(tween(300)) { it }
        from == "player" -> fadeIn(tween(160))
        else -> slideInHorizontally(tween(225)) { it / 12 } + fadeIn(tween(180))
    }
}

private fun exitPage(from: String?, to: String?): ExitTransition {
    val direction = tabDirection(from, to)
    return when {
        direction != 0 -> slideOutHorizontally(tween(255)) { -direction * it }
        from == "player" -> slideOutVertically(tween(270)) { it }
        else -> fadeOut(tween(145))
    }
}

private val symbols = listOf(R.drawable.ic_home, R.drawable.ic_search, R.drawable.ic_library, R.drawable.ic_stats, R.drawable.ic_profile)

@Composable
fun Redento(model: MusicModel) {
    val reduced by model.reducedMotion.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalReduceMotion provides reduced) { RedentoContent(model) }
}

@Composable
private fun RedentoContent(model: MusicModel) {
    val reduced = LocalReduceMotion.current
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val active = entry?.destination?.route
    val snack = remember { SnackbarHostState() }
    ImportPlaylistDialog(model)
    SyncComparison(model)
    LaunchedEffect(model) { model.message.collect { snack.showSnackbar(it) } }
    fun open(collection: MusicCollection, source: String = "catalog") {
        nav.navigate("detail/${collection.kind.name}/${Uri.encode(collection.id)}/$source")
    }
    LaunchedEffect(model, nav) { model.importedPlaylist.collect { open(it, "local") } }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (active in tabRoutes) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                destinations.forEachIndexed { index, (route, title) ->
                    val lift = androidx.compose.animation.core.animateFloatAsState(if (!reduced && active == route) 1.12f else 1f, tween(185), label = "Aba")
                    NavigationBarItem(active == route, {
                        if (active != route) nav.navigate(route) {
                            popUpTo("home") { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }, { Glyph(symbols[index], null, Modifier.graphicsLayer { scaleX=lift.value; scaleY=lift.value }) }, label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = ink,
                            selectedTextColor = MaterialTheme.colorScheme.secondary, indicatorColor = petal))
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            NavHost(nav, "home", Modifier.weight(1f).fillMaxWidth(),
                enterTransition = { if (reduced) EnterTransition.None else enterPage(initialState.destination.route, targetState.destination.route) },
                exitTransition = { if (reduced) ExitTransition.None else exitPage(initialState.destination.route, targetState.destination.route) },
                popEnterTransition = {
                    val from = initialState.destination.route
                    val to = targetState.destination.route
                    if (reduced) EnterTransition.None
                    else if (tabDirection(from, to) != 0 || from == "player") enterPage(from, to)
                    else slideInHorizontally(tween(220)) { -it / 12 } + fadeIn(tween(165))
                },
                popExitTransition = { if (reduced) ExitTransition.None else exitPage(initialState.destination.route, targetState.destination.route) }) {
                composable("podcasts") { PodcastScreen(model, { open(podcastMixCard(), "daily") }) { nav.popBackStack() } }
                composable("home") { Home(model, ::open, { nav.navigate("podcasts") }, { nav.navigate("search") }) }
                composable("search") { Search(model, { nav.navigate("podcasts") }, { open(it, "mix") }) { open(it) } }
                composable("library") { LibraryScreen(model, ::open) { nav.navigate("server") } }
                composable("stats") {
                    StatsScreen(model, { nav.navigate("recap/$it") }) { nav.navigate(if (it) "podcasts" else "search") }
                }
                composable("recap/{podcasts}") { page ->
                    RecapScreen(model, page.arguments?.getString("podcasts") == "true") { nav.popBackStack() }
                }
                composable("settings") { SettingsScreen(model, { nav.navigate("server") }) { nav.navigate("about") } }
                composable("server") { ServerScreen(model) { nav.popBackStack() } }
                composable("about") { AboutScreen { nav.popBackStack() } }
                composable("player") { FullPlayer(model.player.collectAsStateWithLifecycle().value, model) { nav.popBackStack() } }
                composable("detail/{kind}/{id}/{source}") { page ->
                    val args = requireNotNull(page.arguments)
                    DetailsScreen(model, Kind.valueOf(args.getString("kind").orEmpty()),
                        args.getString("id").orEmpty(), args.getString("source").orEmpty(), { nav.popBackStack() }) { open(it) }
                }
            }
            val player by model.player.collectAsStateWithLifecycle()
            if (player.track != null && active != "player" && active != "recap/{podcasts}") {
                MiniPlayer(player, model) { nav.navigate("player") { launchSingleTop = true } }
            } else if (player.track == null && player.queue.isNotEmpty()) {
                TextButton(model::next, Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Tocar fila · ${player.queue.size} faixas")
                }
            }
        }
    }
}

@Composable
internal fun PageHeader(title: String, back: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (back != null) IconButton(back) { Glyph(R.drawable.ic_next, "Voltar", Modifier.rotate(180f)) }
        if(back==null) BlossomMark(Modifier.size(38.dp).background(MaterialTheme.colorScheme.secondary.copy(alpha=.12f),CircleShape).padding(5.dp))
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium, letterSpacing = (-1).sp, fontWeight = FontWeight.ExtraBold)
        trailing?.invoke()
    }
}

@Composable
internal fun Cover(url: String, modifier: Modifier = Modifier, label: String = "", backup: String = "",
                   shape: Shape = RoundedCornerShape(8.dp), largeSong: Track? = null, imagePx: Int = 1200, onTone: ((Color) -> Unit)? = null) {
    val options = remember(largeSong, url, backup) {
        (largeSong?.let(::artworkOptions).orEmpty() + listOf(url, backup)).filter { it.isNotBlank() }.distinct()
    }
    var option by remember(options) { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val image = if (url.startsWith("downtify:")) key(url) {
        val remote by produceState<java.io.File?>(null) {
            val source = dagger.hilt.android.EntryPointAccessors.fromApplication(
                context.applicationContext, com.redento.data.DownloadDeps::class.java
            ).downtify()
            value = try {
                source.cover(url)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        }
        remote?.absolutePath.orEmpty()
    } else options.getOrNull(option).orEmpty()
    var bitmap by remember(image) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val callback by rememberUpdatedState(onTone)
    if (onTone != null && bitmap != null) LaunchedEffect(image, bitmap) {
        bitmap?.let { b -> extractTone(image, b)?.let { callback?.invoke(it) } }
    }
    val needsTone = onTone != null
    val request = if (image.isBlank()) null else remember(image, needsTone, context, largeSong != null, imagePx) {
        coil3.request.ImageRequest.Builder(context).data(image).allowHardware(!needsTone).apply {
            if (largeSong != null) size(imagePx,imagePx).precision(coil3.size.Precision.EXACT).scale(coil3.size.Scale.FILL)
        }.build()
    }
    val fallback = remember { Brush.linearGradient(listOf(ink, Color(0xFF50213E), Color(0xFF742B55))) }
    Box(modifier.clip(shape).background(fallback), contentAlignment = Alignment.Center) {
        Text(remember(label) { coverInitial(label) },
            style = if (largeSong == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displayLarge,
            color = petal, fontWeight = FontWeight.Bold, maxLines = 1)
        if (request != null && !image.startsWith("http:", ignoreCase = true)) AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(), onSuccess = { if (needsTone) bitmap = (it.result.image as? coil3.BitmapImage)?.bitmap }, filterQuality = androidx.compose.ui.graphics.FilterQuality.High, onError = { if (option < options.lastIndex) option++ })
    }
}

@Composable
internal fun <T> LoadContent(load: Load<T>, retry: (() -> Unit)? = null, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Busy -> Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            Text("Carregando…")
        }
        is Load.Failed -> Column(Modifier.padding(16.dp)) {
            Text(load.reason.ifBlank { "Serviço indisponível." }, color = MaterialTheme.colorScheme.error)
            if (retry != null) TextButton(retry) { Text("Tentar novamente") }
        }
        is Load.Ready -> content(load.value)
    }
}

@Composable
internal fun Empty(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Section(title: String) {
    Text(title, Modifier.semantics { heading() }.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp),
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable
private fun Home(model: MusicModel, open: (MusicCollection, String) -> Unit, podcasts: () -> Unit, search: () -> Unit) {
    val releases by model.releases.collectAsStateWithLifecycle()
    val recommended by model.recommendations.collectAsStateWithLifecycle()
    val plays by model.recentPlays.collectAsStateWithLifecycle()
    val likes by model.likes.collectAsStateWithLifecycle()
    val offline by model.downloads.collectAsStateWithLifecycle()
    val lists by model.playlists.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val offlineCount = remember(offline) { mediaCount(offline.size, offline.count { it.isEpisode }) }
    val musicLikes = remember(likes) { likes.filterNot { it.isEpisode } }
    val recent = remember(plays, filter) { plays.asSequence().map { it.track }.filter { filter != 1 || !it.isEpisode }.distinctBy { it.id }.take(7).toList() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 18.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BlossomMark(Modifier.size(40.dp))
                Text("Re-play", Modifier.weight(1f).padding(start = 7.dp),maxLines = 1, overflow = TextOverflow.Ellipsis, color=MaterialTheme.colorScheme.secondary, fontSize = 25.sp, letterSpacing = (-1.6).sp, fontWeight = FontWeight.Black)
                FilledTonalButton(podcasts, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Podcasts") }
                IconButton(search) { Glyph(R.drawable.ic_search, "Buscar música") }
            }
            Spacer(Modifier.height(6.dp))
            FilterRail(listOf("Tudo","Músicas","Playlists","Baixadas"), filter) { filter = it }
        }
        if (filter <= 1) item { ExploreStyles(model) { open(it,"mix") } }
        if (filter == 0 && recent.isEmpty()) item { DiscoveryHero(search) }
        if (filter == 0 && offline.isNotEmpty() && recent.isEmpty()) item {
            Surface(
                onClick = { model.searchInput.value = SearchInput(offline = true); search() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp)
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(petal, CircleShape), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides ink) { Glyph(R.drawable.ic_download, null) }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("No aparelho", fontWeight = FontWeight.Bold)
                        Text("$offlineCount offline",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Glyph(R.drawable.ic_search, "Buscar nas baixadas")
                }
            }
        }
        if (filter <= 1 && recent.isNotEmpty()) item {
            ListeningCover(recent.first()) { model.start(recent.first(), recent.drop(1)) }
            if (recent.size > 1) Section("Recentes")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recent.drop(1).chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { t ->
                            Row(Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { model.start(t, recent.dropWhile { it.id != t.id }.drop(1)) },
                                verticalAlignment = Alignment.CenterVertically) {
                                Cover(t.art, Modifier.size(56.dp), t.title, shape = RoundedCornerShape(4.dp))
                                Text(t.title, Modifier.padding(horizontal = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (filter <= 1) item {
            val seeds by model.dailySeeds.collectAsStateWithLifecycle()
            val mix = MusicCollection("daily", Kind.PLAYLIST, MUSIC_MIX_TITLE, seeds.firstOrNull()?.art.orEmpty(),
                seeds.joinToString(" • ") { it.artist }.ifBlank { "Uma seleção de músicas para hoje" })
            DailyMix(mix, seeds) { open(mix, "daily") }
        }
        if (filter == 0) item {
            DailyMix(podcastMixCard(), emptyList()) { open(podcastMixCard(), "daily") }
        }
        if (filter == 0) item { AiShelf(model, open) }
        if (filter == 0) item { Shelf("Novos álbuns", releases, model::refreshHome, { open(it,"catalog") }) }
        if (filter == 0) item {
            val familiar = remember(plays,likes) { artistSuggestions((plays.take(50).map { it.track } + likes.take(20)).mapNotNull { it.artistCard() },emptyList()) }
            if (familiar.isNotEmpty()) Shelf("Artistas que você ouve",Load.Ready(familiar),{}, { open(it,"catalog") },artistModel=model)
        }
        if (filter == 0) item { Shelf("Artistas recomendados", recommended, { model.refreshRecommendations() }, { open(it,"catalog") },
            "Ouça uma faixa ou siga um artista para receber sugestões.",artistModel=model) }
        if (filter == 1 || filter == 3) {
            val rows = if (filter == 1) musicLikes else offline
            item { Section(if (filter == 1) "Músicas curtidas" else "Disponíveis offline") }
            if (rows.isEmpty()) item { Empty(if (filter == 1) "Você ainda não curtiu músicas." else "Baixe uma faixa pelo menu de opções.") }
            items(rows.size) { i -> TrackRow(rows[i], model) { if (filter == 3) model.transport.startOffline(rows.drop(i)) else model.start(rows[i], rows.drop(i+1)) } }
        }
        if (filter == 2) {
            item { Section("Suas playlists") }
            if (lists.isEmpty()) item { Empty("Crie ou importe uma playlist na biblioteca.") }
            items(lists) { list ->
                val item = MusicCollection(list.id, Kind.PLAYLIST, list.title, "")
                PlaylistTile(model,item) { open(item, "local") }
            }
        }
    }
}

@Composable
private fun Shelf(
    title: String, load: Load<List<MusicCollection>>, retry: () -> Unit, open: (MusicCollection) -> Unit,
    empty: String = "Nenhum item disponível.", artistModel: MusicModel? = null
) {
    Section(title)
    LoadContent(load, retry) { rows ->
        if (rows.isEmpty()) Empty(empty)
        else LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(rows) { item ->
                Column(Modifier.width(148.dp).clip(RoundedCornerShape(12.dp)).clickable { open(item) }) {
                    Cover(item.art, Modifier.size(148.dp), item.name, shape = if (item.kind == Kind.ARTIST) CircleShape else RoundedCornerShape(6.dp))
                    Text(item.name, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                    if (artistModel != null) FollowButton(artistModel,item)
                }
            }
        }
    }
}

@Composable
private fun Search(model: MusicModel, podcasts: () -> Unit, mix: (MusicCollection) -> Unit, open: (MusicCollection) -> Unit) {
    val input by model.searchInput.collectAsStateWithLifecycle()
    val state by model.search.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    Column {
        PageHeader("Busca", trailing = {
            FilterChip(selected = input.offline, onClick = {
                model.searchInput.value = input.copy(
                    text = if (input.offline) "" else input.text, offline = !input.offline)
                focus.clearFocus()
            }, label = { Text("Baixadas") },
                leadingIcon = { Glyph(if (input.offline) R.drawable.ic_check else R.drawable.ic_download, null) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = petal,
                    selectedLabelColor = ink, selectedLeadingIconColor = ink))
        })
        TextField(input.text, { model.searchInput.value = input.copy(text = it) },
            Modifier.fillMaxWidth().padding(horizontal = 18.dp), placeholder = { Text(if (input.offline) "Buscar no aparelho" else "Faixas, artistas, playlists…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            leadingIcon = { Glyph(R.drawable.ic_search, null) }, shape = CircleShape,
            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { model.rememberSearch(); focus.clearFocus() }),
            trailingIcon = { if (input.text.isNotEmpty()) TextButton({ model.searchInput.value = input.copy(text = "") }) { Text("Limpar") } })
        if (input.offline) {
            val offline by model.downloads.collectAsStateWithLifecycle()
            val matches = trackMatches(offline, input.text)
            val count = remember(matches) {
                matches?.let { mediaCount(it.size, it.count { row -> row.value.isEpisode }) }.orEmpty()
            }
            when {
                matches == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                offline.isEmpty() -> Empty("Baixe músicas ou episódios para ouvir sem internet.")
                matches.isEmpty() -> Empty("Nenhum download corresponde à busca.")
                else -> {
                    val list = androidx.compose.foundation.lazy.rememberLazyListState()
                    LaunchedEffect(input.text) { list.scrollToItem(0) }
                    LazyColumn(state = list) {
                        item {
                            Text("$count no aparelho",
                                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        }
                        items(matches.size, key = { matches[it].value.id }) { index ->
                            TrackRow(matches[index].value, model) {
                                focus.clearFocus()
                                model.transport.startOffline(matches.subList(index, matches.size).map { it.value })
                            }
                        }
                    }
                }
            }
            return@Column
        }
        FilterRail(listOf("Podcasts") + Kind.entries.map { it.label }, input.kind.ordinal + 1) {
            if (it == 0) { focus.clearFocus(); podcasts() }
            else model.searchInput.value = input.copy(kind = Kind.entries[it - 1])
        }
        if (input.text.isBlank()) {
            LazyColumn {
                item {
                    val searches = history.filterNot { it.text.startsWith("https://",true) || it.text.startsWith("http://",true) }
                    if (searches.isNotEmpty()) {
                        Section("Buscas recentes")
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(searches) { row ->
                                SuggestionChip({ model.searchInput.value = input.copy(text = row.text); model.rememberSearch() },
                                    { Text(row.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
                                    icon = { Glyph(R.drawable.ic_timer, null) }, shape = CircleShape)
                            }
                        }
                    }
                    val mixes by model.mixes.collectAsStateWithLifecycle()
                    ExploreStyles(model, mix)
                    val picks by model.favoritesByStyle.collectAsStateWithLifecycle()
                    Section("Explore por gênero")
                    LoadContent(mixes, model::refreshHome) { rows -> GenreGrid(rows.filterNot { it.name in picks }, mix) }
                }
            }
        } else LoadContent(state, model::retrySearch) { rows ->
            if (rows.tracks.isEmpty() && rows.collections.isEmpty()) Empty("Nenhum resultado.")
            LazyColumn {
                items(rows.tracks.size) { index -> TrackRow(rows.tracks[index], model) {
                    model.rememberSearch()
                    model.start(rows.tracks[index], rows.tracks.drop(index + 1))
                } }
                items(rows.collections) { item -> CollectionRow(item,model) { model.rememberSearch(); open(item) } }
            }
        }
    }
}

@Composable
internal fun CollectionRow(item: MusicCollection, model:MusicModel? = null, open: () -> Unit) {
    ListItem(headlineContent = { Text(item.name) },
        supportingContent = { if (item.subtitle.isNotBlank()) Text(item.subtitle) },
        trailingContent = { if (item.kind == Kind.ARTIST && model != null) FollowButton(model,item) },
        leadingContent = { Cover(item.art, Modifier.size(48.dp), item.name, shape = if (item.kind == Kind.ARTIST) CircleShape else RoundedCornerShape(6.dp)) },
        modifier = Modifier.clickable(onClick = open))
}

@Composable
private fun SheetAction(label: @Composable () -> Unit, click: () -> Unit, leadingIcon: (@Composable () -> Unit)? = null) {
    ListItem(headlineContent = label, leadingContent = leadingIcon, modifier = Modifier.clickable(onClick = click))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackRow(track: Track, model: MusicModel, remove: (() -> Unit)? = null, historyItem: HistoryItem? = null, showDuration: Boolean = false, play: () -> Unit) {

    val ids by model.downloadedIds.collectAsStateWithLifecycle()
    val offline = track in ids
    var menu by remember(track.id) { mutableStateOf(false) }
    val ext = if (menu && offline) key(track.id) {
        produceState("") {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { model.extension(track) }
        }.value
    } else ""
    val contract = remember(ext) {
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(mime ?: "application/octet-stream")
    }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(contract) { uri -> if (uri != null) model.exportAudio(track, uri) }
    val activeTransfers by model.activeTransfers.collectAsStateWithLifecycle()
    val tag = remember(track.id) { model.jobTag(track) }
    val activeJob = activeTransfers[tag]
    var choose by remember(track.id) { mutableStateOf(false) }
    var delete by remember(track.id) { mutableStateOf(false) }
    if (delete) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Apagar download?") },
        text = { Text(track.title) }, confirmButton = { TextButton({ model.removeDownload(track); delete = false }) { Text("Apagar") } },
        dismissButton = { TextButton({ delete = false }) { Text("Cancelar") } })
    if (choose) {
        val lists by model.playlists.collectAsStateWithLifecycle()
        AlertDialog(onDismissRequest = { choose = false }, title = { Text("Adicionar à playlist") },
        text = {
            LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(lists) { list ->
                    TextButton({ model.addToList(list.id, track); choose = false }) { Text(list.title) }
                }
                if (lists.isEmpty()) item { Text("Crie uma playlist na Biblioteca.") }
            }
        }, confirmButton = { TextButton({ choose = false }) { Text("Fechar") } })
    }
    val currentId by model.nowPlayingId.collectAsStateWithLifecycle()
    val playing = currentId == track.id && historyItem?.latest != false
    var confirmOrder by remember(track.id) { mutableStateOf(false) }
    fun playNext() {
        val state = model.player.value
        if (state.shuffle || state.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) {
            confirmOrder = true
        } else model.transport.playNext(track)
    }
    if (confirmOrder) AlertDialog(
        onDismissRequest = { confirmOrder = false },
        title = { Text("Tocar a seguir?") },
        text = { Text("Para tocar “${track.title}” em seguida, o Re-play vai desativar o modo aleatório e a repetição individual se estiverem ativos.") },
        confirmButton = { TextButton({
            confirmOrder = false
            model.transport.playNext(track, changeOrder = true)
        }) { Text("Tocar a seguir") } },
        dismissButton = { TextButton({ confirmOrder = false }) { Text("Cancelar") } }
    )
    if (menu) ModalBottomSheet(onDismissRequest = { menu = false }) {
        val likes by model.likedIds.collectAsStateWithLifecycle()
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            ListItem(headlineContent = { Text(track.title, fontWeight = FontWeight.Bold) }, supportingContent = { Text(track.artist) },
                leadingContent = { Cover(track.art, Modifier.size(58.dp), track.title) })
            HorizontalDivider()
            track.artistCard()?.let { artist ->
                Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(artist.name,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                    FollowButton(model,artist)
                }
            }
            if (!offline && activeJob == null) SheetAction({ Text("Baixar áudio") }, { model.download(track); menu = false },
                leadingIcon = { Glyph(R.drawable.ic_download,null) })
            if (activeJob != null) SheetAction({ Text("Cancelar download") }, { model.cancelDownload(activeJob); menu = false })
            SheetAction({ Text("Tocar a seguir") }, { playNext(); menu = false }, leadingIcon = { Glyph(R.drawable.ic_forward,null) })
            if (track.id.startsWith("yt:")) SheetAction({ Text("Rádio da faixa") }, { model.transport.startRadio(track); menu = false },
                leadingIcon = { Glyph(R.drawable.ic_play,null) })
            SheetAction({ Text(if (track.id in likes) "Remover curtida" else "Curtir") }, { model.like(track); menu = false },
                leadingIcon = { Glyph(R.drawable.ic_heart,null) })
            SheetAction({ Text("Adicionar à fila") }, { model.enqueue(track); menu = false }, leadingIcon = { Glyph(R.drawable.ic_queue,null) })
            SheetAction({ Text("Adicionar à playlist") }, { choose = true; menu = false })
            if (offline) {
                if(ext.isNotEmpty()) SheetAction({ Text("Salvar arquivo ${ext.uppercase()}…") }, { menu = false; save.launch(exportStem(track.title, "Faixa") + ".$ext") })
                if (ids.owns(track)) SheetAction({ Text("Apagar download") }, { menu = false; delete = true })
            }
            if (remove != null) SheetAction({ Text("Remover da playlist") }, { menu = false; remove() })
        }
    }
    ListItem(
        headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (playing) FontWeight.Bold else FontWeight.Medium) },
        supportingContent = { Column {
            val subtitle = remember(showDuration, track) {
                if (!showDuration) track.artist else {
                    val duration = if (track.seconds > 0) playbackTime(track.seconds.toFloat()) else "Duração desconhecida"
                    "$duration · ${track.artist}"
                }
            }
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (historyItem != null) Text(historyCaption(historyItem.count,historyItem.time,java.time.ZoneId.systemDefault()),
                style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        } },
        leadingContent = {
            Box(contentAlignment=Alignment.Center){
                Cover(track.art, Modifier.size(50.dp), track.title, shape = RoundedCornerShape(6.dp))
                if(playing) {
                    val playback by model.player.collectAsStateWithLifecycle()
                    if(playback.playing) PlayingMark()
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (activeJob != null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else if (offline) CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { Glyph(R.drawable.ic_check, "Disponível offline") }
                IconButton({ menu = true }) { Glyph(R.drawable.ic_more, "Opções de " + track.title) }
            }
        }, modifier = Modifier.trackSwipe(track.id) { if (it > 0) playNext() }
            .semantics { customActions = listOf(CustomAccessibilityAction("Tocar a seguir") { playNext(); true }) }
            .clickable(onClick = play)
    )
}

@Composable
private fun DetailsScreen(
    model: MusicModel, kind: Kind, id: String, source: String, back: () -> Unit, open: (MusicCollection) -> Unit
) {
    var retry by remember { mutableIntStateOf(0) }
    val podcastMix = isPodcastMix(source, id)
    val state by produceState<Load<Details>>(Load.Busy, kind, id, source, retry) {
        value = Load.Busy
        value = attempt { model.details(kind, id, source) }
    }
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val members by remember(model, id, source) {
        if (source == "local") model.members(id) else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())
    Column {
        PageHeader(if (podcastMix) "Podcasts" else when (kind) { Kind.ARTIST -> "Artista"; Kind.ALBUM -> "Álbum"; else -> "Playlist" }, back)
        LoadContent(state, { retry++ }) { detail ->
            val collection = detail.collection
            val googleSyncAction = if (source == "local" && id.startsWith("import-")) googleSync(model,collection) else null
            val tracks = if (source == "local") members else detail.tracks
            val downloaded by model.downloadedIds.collectAsStateWithLifecycle()
            val readyCount = remember(tracks, downloaded) { tracks.count { it in downloaded } }
            val complete = tracks.isNotEmpty() && readyCount == tracks.size
            var trip by rememberSaveable(id) { mutableStateOf(false) }
            var query by rememberSaveable(id) { mutableStateOf("") }
            var searching by rememberSaveable(id) { mutableStateOf(false) }
            val visible = remember(tracks, query) {
                if (query.isBlank()) tracks else tracks.filter { it.title.contains(query.trim(), true) || it.artist.contains(query.trim(), true) }
            }
            if (trip) TripSheet(model, id, tracks) { trip = false }
            val export = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
            ) { uri -> if (uri != null) model.exportPlaylist(tracks, uri) }
            var confirmDelete by remember { mutableStateOf(false) }
            if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
                title = { Text("Excluir playlist?") }, text = { Text(collection.name) },
                confirmButton = { TextButton({ model.deleteList(id); back() }) { Text("Excluir") } },
                dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } })
            val listState = rememberLazyListState()
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            LaunchedEffect(lifecycle, id, source, visible, listState) {
                if (source == "local" && id.startsWith("import-") && tracks.isNotEmpty()) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        snapshotFlow {
                            if (listState.isScrollInProgress) emptyList()
                            else visibleYoutubeSongs(visible, listState.layoutInfo.visibleItemsInfo.map { it.index })
                        }.collectLatest { songs ->
                            if (songs.isNotEmpty()) {
                                delay(350)
                                model.prepareVisibleSongs(songs)
                            }
                        }
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 12.dp)) {
                item {
                    val backup = tracks.firstOrNull { it.art.isNotBlank() }?.art.orEmpty()
                    val art = collection.art.ifBlank { backup }
                    var tone by artworkTone(art)
                    Column(Modifier.fillMaxWidth().background(artworkGradient(tone))
                        .padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val outline = if (kind == Kind.ARTIST) CircleShape else RoundedCornerShape(14.dp)
                        if (source == "local") PlaylistArt(tracks, Modifier.align(Alignment.CenterHorizontally).size(210.dp).shadow(16.dp,outline),true) { tone = it }
                        else if (podcastMix && art.isBlank()) MotionArt(MotionStyle.VOICE,
                            Modifier.align(Alignment.CenterHorizontally).size(152.dp).background(ink, CircleShape).padding(24.dp), petal)
                        else Cover(art, Modifier.align(Alignment.CenterHorizontally).size(184.dp).shadow(16.dp,outline),
                            collection.name, backup=backup.takeUnless { it==art }.orEmpty(),shape=outline,onTone={tone=it})
                        Column {
                            if (kind == Kind.ARTIST) FollowButton(model,collection)
                            Text(collection.name,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black,letterSpacing=(-.7).sp)
                            Text(listOfNotNull(collection.subtitle.takeIf { it.isNotBlank() },
                                when {
                                    podcastMix && tracks.size == 1 -> "1 episódio"
                                    podcastMix -> "${tracks.size} episódios"
                                    tracks.size == 1 -> "1 faixa"
                                    else -> "${tracks.size} faixas"
                                }).joinToString("  ·  "),
                                color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium,
                                maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Button({ model.start(tracks.first(), tracks.drop(1)) }, enabled = tracks.isNotEmpty()) {
                                Glyph(R.drawable.ic_play, null); Spacer(Modifier.width(6.dp)); Text("Tocar")
                            }
                            IconButton({
                                val shuffled = tracks.shuffled()
                                model.start(shuffled.first(), shuffled.drop(1))
                            }, enabled = tracks.isNotEmpty()) { Glyph(R.drawable.ic_shuffle, "Embaralhar e tocar") }
                            Spacer(Modifier.weight(1f))
                            IconButton({ searching = !searching; if (!searching) query = "" }) { Glyph(R.drawable.ic_search, "Buscar nesta lista") }
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                IconButton({ menu = true }) { Glyph(R.drawable.ic_more, "Ações da coleção") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("Adicionar à fila") }, { menu = false; model.enqueue(tracks) })
                                    if (source != "local") DropdownMenuItem({ Text(if (favorites.any { it.id == id && it.kind == kind.name && it.source == source }) "Remover curtida" else "Curtir") },
                                        { menu = false; model.favorite(collection, source) })
                                    if (source == "local" && id.startsWith("import-")) DropdownMenuItem({ Text("Sincronizar com a origem") }, { menu = false; if (model.usesGoogle(id)) googleSyncAction?.invoke() else model.syncList(id) })
                                    if (source != "local" && com.redento.data.supportedPlaylist(id)) DropdownMenuItem({ Text("Baixar playlist") },
                                        { menu = false; model.importPublic("https://music.youtube.com/playlist?list=$id", download = true, open = false) })
                                    if (source == "local") {
                                        DropdownMenuItem({ Text("Exportar áudio + M3U") }, { menu = false; export.launch(exportStem(collection.name, "Playlist") + ".zip") }, enabled = complete)
                                        DropdownMenuItem({ Text("Excluir playlist") }, { menu = false; confirmDelete = true })
                                    }
                                }
                            }
                        }
                        if (source == "local") {
                            OfflineSummary(readyCount, tracks.size) { trip = true }
                            val importing by model.importing.collectAsStateWithLifecycle()
                            if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (searching) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Buscar nesta lista") }, placeholder = { Text(if (podcastMix) "Episódio ou programa" else "Faixa ou artista") }, shape = CircleShape)
                    }
                }
                if (visible.isEmpty()) item { Empty(if (podcastMix) "Nenhum episódio encontrado." else if (query.isBlank()) "Nenhuma faixa disponível." else "Nenhuma faixa encontrada nesta lista.") }
                items(visible.size, key = if (source == "local") { i -> "track-" + visible[i].id } else null) { index ->
                    val track = visible[index]
                    TrackRow(track, model, if (source == "local") ({ model.removeFromList(id, track) }) else null) {
                        model.start(track, visible.drop(index + 1))
                    }
                }
                if (kind == Kind.ARTIST) {
                    val albums = tracks.filter { it.albumId.isNotBlank() }.distinctBy { it.albumId }
                    if (albums.isNotEmpty()) item { Section("Álbuns das faixas") }
                    items(albums) {
                        val album = MusicCollection(it.albumId, Kind.ALBUM, it.album, it.art, it.artist)
                        CollectionRow(album) { open(album) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryScreen(model: MusicModel, open: (MusicCollection, String) -> Unit, server: () -> Unit) {
    val likes by model.likes.collectAsStateWithLifecycle()
    val follows by model.follows.collectAsStateWithLifecycle()
    val lists by model.playlists.collectAsStateWithLifecycle()
    val historySize by model.historySize.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    val jobs by model.downloadJobs.collectAsStateWithLifecycle()
    val until by model.downloadPauseUntil.collectAsStateWithLifecycle()
    val categories = listOf("Baixadas", "Curtidas", "Playlists", "Artistas", "Histórico")
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var kind by rememberSaveable { mutableStateOf(OfflineKind.ALL) }
    var shortest by rememberSaveable { mutableStateOf(false) }
    val selected = remember(downloads, kind, shortest) { offlineSelection(downloads, kind, shortest) }
    val selectedCount = remember(selected) { mediaCount(selected.size, selected.count { it.isEpisode }) }
    val reduced = LocalReduceMotion.current
    var create by remember { mutableStateOf(false) }
    if (create) {
        var title by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { create = false }, title = { Text("Nova playlist") },
            text = { OutlinedTextField(title, { title = it }, label = { Text("Nome") }, singleLine = true) },
            confirmButton = { TextButton({ model.newList(title); create = false }, enabled = title.isNotBlank()) { Text("Criar") } },
            dismissButton = { TextButton({ create = false }) { Text("Cancelar") } })
    }
    Column {
        PageHeader("Biblioteca", trailing = { TextButton(server) { Text("Servidor") } })
        PlaylistActions(model)
        if (tab == 0 && downloads.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("No aparelho", fontWeight = FontWeight.Bold)
                        Text(selectedCount, style = MaterialTheme.typography.bodySmall)
                    }
                    FilledIconButton({ model.transport.startOffline(selected.shuffled()) }, enabled = selected.isNotEmpty()) {
                        Glyph(R.drawable.ic_shuffle, "Embaralhar baixadas")
                    }
                    FilledIconButton({ model.transport.startOffline(selected) }, enabled = selected.isNotEmpty()) {
                        Glyph(R.drawable.ic_play, "Tocar baixadas")
                    }
                }
            }
        }
        FilterRail(categories.mapIndexed { i, name -> "$name  ${listOf(downloads.size,likes.size,lists.size,follows.size,historySize)[i]}" }, tab) { tab = it }
        if (tab == 0 && downloads.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OfflineKind.entries.forEach { option ->
                    FilterChip(kind == option, { kind = option }, { Text(option.label) })
                }
                FilterChip(shortest, { shortest = !shortest }, { Text("Mais curtos") })
            }
        }
        AnimatedContent(tab, transitionSpec = {
            val sign = if (targetState > initialState) 1 else -1
            if (reduced) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(185)) + slideInHorizontally(tween(220)) { sign * it / 14 }) togetherWith fadeOut(tween(125))
        }, label = "Coleções") { page ->
            if (page == 4) ListeningList(model)
            else LazyColumn {
                when (page) {
                    0 -> {
                        val transfers = jobs.filter { !it.state.isFinished || it.transferState == WorkInfo.State.FAILED }
                        if (transfers.any { !it.state.isFinished } && until > System.currentTimeMillis()) item {
                            val time = android.text.format.DateFormat.getTimeFormat(androidx.compose.ui.platform.LocalContext.current)
                                .format(java.util.Date(until))
                            Text("O YouTube pediu uma pausa. Nova tentativa a partir de $time.",
                                Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                        }
                        val sections = listOf("Baixando agora" to transfers.filter { it.state == WorkInfo.State.RUNNING },
                            "Na fila" to transfers.filter { it.state != WorkInfo.State.RUNNING && !it.state.isFinished },
                            "Falharam" to transfers.filter { it.transferState == WorkInfo.State.FAILED })
                        sections.forEach { (label, rows) ->
                            if (rows.isNotEmpty()) {
                                item { Section("$label · ${rows.size}") }
                                if (label == "Falharam") item {
                                    TextButton({ model.retryFailed(rows) }, Modifier.padding(horizontal = 16.dp)) { Text("Repetir falhas") }
                                }
                                items(rows, key = { it.id.toString() }) { job -> TransferRow(job, model) }
                            }
                        }
                        if (downloads.isNotEmpty()) item { Section("Disponíveis offline") }
                        if (downloads.isEmpty() && transfers.isEmpty()) item { Empty("Abra o menu de uma faixa e toque em Baixar áudio.") }
                        if (downloads.isNotEmpty() && selected.isEmpty()) item {
                            Text("Nenhum download nesta categoria.", Modifier.padding(horizontal = 16.dp))
                            TextButton({ kind = OfflineKind.ALL; shortest = false }, Modifier.padding(start = 8.dp)) {
                                Text("Mostrar tudo")
                            }
                        }
                        items(selected.size, key = { "offline-" + selected[it].id }, contentType = { "offline" }) { index ->
                            TrackRow(selected[index], model, showDuration = shortest) {
                                model.transport.startOffline(selected.drop(index))
                            }
                        }
                    }
                    1 -> {
                        if (likes.isEmpty() && favorites.isEmpty()) item { Empty("Nenhuma curtida.") }
                        items(likes.size) { index -> TrackRow(likes[index], model) { model.start(likes[index], likes.drop(index + 1)) } }
                        items(favorites) {
                            val collection = MusicCollection(it.id, Kind.valueOf(it.kind), it.name, it.art, it.subtitle)
                            CollectionRow(collection) { open(collection, it.source) }
                        }
                    }
                    2 -> {
                        item { Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("Suas playlists", Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                            FilledTonalButton({create=true}) { Text("+ Nova playlist") }
                        } }
                        if (lists.isEmpty()) item { Empty("Nenhuma playlist criada.") }
                        items(lists) {
                            val collection = MusicCollection(it.id, Kind.PLAYLIST, it.title, "", "Playlist sua")
                            PlaylistTile(model,collection) { open(collection, "local") }
                        }
                    }
                    3 -> {
                        if (follows.isEmpty()) item { Empty("Nenhum artista seguido.") }
                        items(follows) {
                            val collection = MusicCollection(it.id, Kind.ARTIST, it.name, it.art)
                            CollectionRow(collection,model) { open(collection, "catalog") }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}


@Composable
private fun TransferRow(job: WorkInfo, model: MusicModel) {
    val title = job.tags.firstOrNull { it.startsWith("title-") }?.removePrefix("title-") ?: "Download anterior"
    val percent = job.progress.getInt("percent", -1)
    val label = when (job.transferState) {
        WorkInfo.State.RUNNING -> if (percent < 0) "Preparando áudio…" else if (percent >= 99) "Salvando arquivo…" else "Baixando · $percent%"
        WorkInfo.State.FAILED -> job.outputData.getString("reason") ?: "Reabra a faixa e tente baixar novamente."
        WorkInfo.State.BLOCKED -> "Na fila · aguardando as músicas anteriores"
        else -> if (job.runAttemptCount > 0) "Aguardando nova tentativa" else "Na fila · aguardando rede ou liberação do Android"
    }
    ListItem(headlineContent = { Text(title, maxLines = 2) }, supportingContent = { Text(label) },
        trailingContent = {
            if (!job.state.isFinished) TextButton({ model.cancelDownload(job.id) }) { Text("Cancelar") }
            else if (job.tags.any { it.startsWith("track-") }) TextButton({ model.retryDownload(job) }) { Text("Tentar de novo") }
        })
}

@Composable
private fun PlaylistArt(tracks:List<Track>, modifier:Modifier, large:Boolean=false, tone:((Color)->Unit)?=null) {
    val tiles = remember(tracks) { mosaicSongs(tracks) }
    val square = androidx.compose.ui.graphics.RectangleShape
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(petal,pool))),
        contentAlignment=Alignment.Center) {
        if (tiles.isEmpty()) RecordArt(Modifier.fillMaxSize(.76f), spinning=false)
        else if (tiles.size == 1) {
            val song=tiles.first()
            Cover(song.art,Modifier.fillMaxSize(),song.title,shape=square,largeSong=song,imagePx=if(large) 900 else 360,onTone=tone)
        } else Column(Modifier.fillMaxSize()) {
            tiles.chunked(2).forEachIndexed { i, pair ->
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    pair.forEachIndexed { j,song ->
                        Cover(song.art,Modifier.weight(1f).fillMaxHeight(),song.title,shape=square,
                            largeSong=song.takeIf { large },imagePx=480,onTone=if(i+j==0) tone else null)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistTile(model:MusicModel, item:MusicCollection, open:()->Unit) {
    key(item.id) {
        val songs by remember(item.id) { model.members(item.id) }.collectAsStateWithLifecycle(initialValue=emptyList())
        val c=MaterialTheme.colorScheme
        val artists=remember(songs) { songs.asSequence().map { it.artist }.filter { it.isNotBlank() }.distinct().take(3).joinToString(" · ") }
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=5.dp).clip(RoundedCornerShape(22.dp))
            .background(Brush.horizontalGradient(listOf(c.secondaryContainer.copy(alpha=.52f),c.surfaceContainer)))
            .clickable(onClick=open).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
            PlaylistArt(songs,Modifier.size(88.dp))
            Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Eyebrow(if(songs.size==1) "1 faixa" else "${songs.size} faixas",c.primary)
                Text(item.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(artists.isNotBlank()) Text(artists,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if(songs.isNotEmpty()) FilledIconButton({ model.start(songs.first(),songs.drop(1)) }) { Glyph(R.drawable.ic_play,"Tocar ${item.name}") }
            else Glyph(R.drawable.ic_next,"Abrir playlist")
        }
    }
}

@Composable
internal fun FollowButton(model:MusicModel, artist:MusicCollection) {
    val followed by model.follows.collectAsStateWithLifecycle()
    val active = followed.any { it.id == artist.id || artistName(it.name).equals(artistName(artist.name),true) }
    val label = if (active) "Seguindo" else "Seguir"
    val description = if (active) "Deixar de seguir ${artist.name}" else "Seguir ${artist.name}"
    FilledTonalButton({model.follow(artist)},modifier=Modifier.semantics { contentDescription=description },
        contentPadding=PaddingValues(horizontal=14.dp,vertical=6.dp),
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=if(active) MaterialTheme.colorScheme.surfaceContainerHigh else petal,
            contentColor=if(active) MaterialTheme.colorScheme.primary else ink)) {
        Text(label,style=MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ListeningList(model:MusicModel) {
    val dates by produceState<HistoryDates?>(null) {
        while (true) {
            val zone = java.time.ZoneId.systemDefault()
            value = historyDates(java.time.LocalDate.now(zone),zone)
            delay(30000)
        }
    }
    val bounds = dates ?: return
    var limit by rememberSaveable { mutableIntStateOf(30) }
    val page by remember(bounds,limit) { model.groupedHistory(bounds,limit) }
        .collectAsStateWithLifecycle(initialValue=null)
    val data = page
    if (data == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    if (data.rows.isEmpty() && !data.more) { Empty("Nenhuma reprodução recente."); return }
    LazyColumn(contentPadding=PaddingValues(bottom=16.dp)) {
        item { Text("Faixas únicas no total · Reproduções a partir de 30 s",
            Modifier.padding(horizontal=20.dp,vertical=8.dp),style=MaterialTheme.typography.bodySmall,
            color=MaterialTheme.colorScheme.onSurfaceVariant) }
        data.rows.groupBy { it.section }.forEach { (section, rows) ->
            item(key="section-$section") { Section(historySections[section]) }
            items(rows,key={ "$section-${it.track.id}" }) { row ->
                TrackRow(row.track,model,historyItem=row) { model.start(row.track) }
            }
        }
        if (data.more) item(key="next") {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            LaunchedEffect(data) { limit += 30 }
        }
    }
}
