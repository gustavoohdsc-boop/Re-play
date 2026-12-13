package com.redento.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.redento.R
import com.redento.domain.statistics
import com.redento.domain.isEpisode
import kotlinx.coroutines.*
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

@Composable
internal fun RecapScreen(model: MusicModel, initialPodcasts: Boolean, back: () -> Unit) {
    var podcasts by rememberSaveable { mutableStateOf(initialPodcasts) }
    val events by model.plays.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var year by rememberSaveable { mutableIntStateOf(today.year) }
    val earliest = remember(events, zone, today, podcasts) {
        events.asSequence().filter { it.track.isEpisode == podcasts }.minOfOrNull { it.timestamp }?.let { Instant.ofEpochMilli(it).atZone(zone).year } ?: today.year
    }
    val cards = key(year, today, zone, podcasts) {
        val selected = podcasts
        val requestedYear = year
        produceState<List<Story>?>(null, events) {
            value = withContext(Dispatchers.Default) {
                stories(statistics(events, LocalDate.of(requestedYear, 1, 1),
                    if (requestedYear == today.year) today else LocalDate.of(requestedYear, 12, 31), zone, selected))
            }
        }.value
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Glyph(R.drawable.ic_next, "Voltar", Modifier.rotate(180f)) }
            Text("Retrospectiva", Modifier.weight(1f), fontWeight = FontWeight.Black,
                style = MaterialTheme.typography.titleLarge)
            IconButton({ year-- }, enabled = year > earliest) { Glyph(R.drawable.ic_next, "Ano anterior", Modifier.rotate(180f)) }
            Text(year.toString(), fontWeight = FontWeight.Bold)
            IconButton({ year++ }, enabled = year < today.year) { Glyph(R.drawable.ic_next, "Ano seguinte") }
        }
        ListeningCategories(podcasts) { podcasts = it }
        if (cards == null) { LoadContent(Load.Busy) {}; return }
        if (cards.isEmpty()) { Empty(if (podcasts) "Nenhum podcast ouvido em $year." else "Nenhuma música ouvida em $year."); return }
        key(year, podcasts, cards.size) {
            val pager = rememberPagerState { cards.size }
            val scope = rememberCoroutineScope()
            val c = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(cards.size) {
                    Box(Modifier.weight(1f).height(4.dp).background(
                        if (it <= pager.currentPage) c.primary else c.surfaceContainerHigh, CircleShape))
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 8.dp) { i ->
                val card = cards[i]
                Column(Modifier.fillMaxSize().graphicsLayer {
                    val offset = abs(pager.getOffsetDistanceInPages(i)).coerceIn(0f, 1f)
                    scaleX = 1f - .09f * offset
                    scaleY = scaleX
                    alpha = 1f - .5f * offset
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    val ctx = LocalContext.current
                    val preview = key(card) {
                        produceState<Load<Bitmap>>(Load.Busy) {
                            value = attempt { posterBitmap(ctx, year, card) }
                        }.value
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        LoadContent(preview) {
                            Box(Modifier.aspectRatio(9/16f).clip(RoundedCornerShape(22.dp))) {
                                Image(it.asImageBitmap(), card.description(year), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                if (pager.currentPage == i) {
                                    Box(Modifier.align(Alignment.BottomEnd).fillMaxWidth(.35f).fillMaxHeight(.119f)
                                        .background(androidx.compose.ui.graphics.Color(0xff091923)), contentAlignment = Alignment.Center) {
                                        MotionArt(card.motion, Modifier.fillMaxSize(.9f), petal)
                                    }
                                    if (card.style == PosterStyle.GENRE) {
                                        Box(Modifier.fillMaxWidth().fillMaxHeight(.70f), contentAlignment = Alignment.BottomCenter) {
                                            Box(Modifier.fillMaxWidth(.91f).aspectRatio(1.05f)
                                                .background(ink, RoundedCornerShape(40.dp)), contentAlignment = Alignment.Center) {
                                                MotionArt(card.motion, Modifier.fillMaxSize(.90f),
                                                    androidx.compose.ui.graphics.Color(card.motion.tint))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                        IconButton({ scope.launch { pager.animateScrollToPage(i-1) } }, enabled = i > 0) {
                            Glyph(R.drawable.ic_next, "Cartão anterior", Modifier.rotate(180f))
                        }
                        var saving by remember { mutableStateOf(false) }
                        Button({
                            if (preview is Load.Ready && !saving) {
                                saving = true
                                scope.launch {
                                    try {
                                        val result = attempt { shareCard(ctx, year, preview.value) }
                                        if (result is Load.Failed) model.message.tryEmit(result.reason)
                                    } finally { saving = false }
                                }
                            }
                        }, enabled = preview is Load.Ready && !saving) { Text(if (saving) "Salvando…" else "Compartilhar") }
                        IconButton({ scope.launch { pager.animateScrollToPage(i+1) } }, enabled = i < cards.lastIndex) {
                            Glyph(R.drawable.ic_next, "Próximo cartão")
                        }
                    }
                }
            }
        }
    }
}

private suspend fun posterBitmap(context: Context, year: Int, story: Story): Bitmap = coroutineScope {
    val loader = SingletonImageLoader.get(context)
    val images = story.lines.map { it.art }.distinct().filter { it.isNotBlank() && !it.startsWith("http:", true) }
        .map { url ->
            async(Dispatchers.IO) {
                val bmp = try {
                    withTimeoutOrNull(3500) {
                        val data = if (url.startsWith("downtify:")) {
                            dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext,
                                com.redento.data.DownloadDeps::class.java).downtify().cover(url)
                        } else url
                        val edge = if (story.list) 256 else 760
                        val result = loader.execute(ImageRequest.Builder(context).data(data).size(edge,edge)
                            .allowHardware(false).build())
                        (result.image as? BitmapImage)?.bitmap
                    }
                } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
                bmp?.let { url to it }
            }
        }.awaitAll().filterNotNull().toMap()
    withContext(Dispatchers.Default) { Poster(year, story).render(images) }
}

private suspend fun shareCard(context: Context, year: Int, bitmap: Bitmap) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.filter { (it.name.startsWith("redento-") || it.name.startsWith("re-play-")) && it.lastModified() < System.currentTimeMillis() - 86400000L }
            ?.forEach { it.delete() }
        File.createTempFile("re-play-$year-", ".png", dir).also { output ->
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("Retrospectiva", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Compartilhar retrospectiva"))
}
