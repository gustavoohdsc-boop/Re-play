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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.redento.domain.sharperArt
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
            val reduced = LocalReduceMotion.current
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
                    val offset = if (reduced) 0f else abs(pager.getOffsetDistanceInPages(i)).coerceIn(0f, 1f)
                    rotationZ = offset * (if (i % 2 == 0) 4f else -4f)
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
                                val reveal = if (pager.settledPage == i) entrance(card, 850) else null
                                Image(it.asImageBitmap(), card.description(year), Modifier.fillMaxSize()
                                    .drawWithContent {
                                        drawContent()
                                        if (reveal != null && reveal.value < 1f) revealStory(card, reveal.value)
                                    }, contentScale = ContentScale.Fit)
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
                        suspend fun load(source: Any?): Bitmap? {
                            val result = loader.execute(ImageRequest.Builder(context).data(source).size(edge,edge)
                                .allowHardware(false).build())
                            return (result.image as? BitmapImage)?.bitmap
                        }
                        val sharp = sharperArt(url, edge)
                        if (sharp == url) load(data) else load(sharp) ?: load(data)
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

// The printed poster remains unchanged. Coordinates use Poster.render's 1080 x 1920 grid.
private fun androidx.compose.ui.graphics.drawscope.DrawScope.revealStory(story: Story, progress: Float) {
    val unit = size.width / 1080f
    val fade = 1f - progress
    val pivot = Offset(center.x, 854f * unit)
    when (story.style) {
        PosterStyle.SONGS -> {
            val gap = if (story.lines.size >= 4) 226f else 296f
            val start = 1000f - (story.lines.size - 1) * gap / 2
            story.lines.indices.forEach { i ->
                val left = (progress * 1.8f - i * .2f).coerceIn(0f, 1f)
                drawRect(ink, Offset((64f + 952f * left) * unit, (start + gap*i - 94f)*unit),
                    Size(952f * (1f - left) * unit, 188f * unit))
            }
        }
        PosterStyle.ARTIST -> repeat(3) { i ->
            drawCircle(ink, (315f + (95f + 35f*i)*progress)*unit, pivot,
                alpha = fade, style = Stroke((5f + i*3f)*unit))
        }
        PosterStyle.TIME -> repeat(16) { i ->
            val wave = (1f - abs(progress - i/20f)*4f).coerceAtLeast(0f)
            val height = 380f * wave * fade * unit
            val x = (90f + i*60f)*unit
            drawLine(petal, Offset(x, pivot.y - height), Offset(x, pivot.y + height),
                36f*unit, androidx.compose.ui.graphics.StrokeCap.Round, alpha = fade)
        }
        PosterStyle.ALBUM -> repeat(4) { i ->
            val height = (fade * 1.6f - i*.2f).coerceIn(0f,1f) * 660f * unit
            drawRect(if (i % 2 == 0) ink else petal,
                Offset((210f + 165f*i)*unit, 524f*unit), Size(165f*unit, height))
        }
        PosterStyle.GENRE -> Unit // live genre animation occupies this area
    }
}
