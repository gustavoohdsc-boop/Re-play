package com.redento.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.redento.R
import com.redento.domain.MusicCollection

@Composable
internal fun Glyph(id: Int, description: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(id), description, modifier.size(22.dp))
}

@Composable
internal fun DiscoveryHero(search: () -> Unit) {
    Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(136.dp)
        .clip(RoundedCornerShape(22.dp)).clickable(onClick = search)) {
        coil3.compose.AsyncImage(R.drawable.discovery, null, Modifier.matchParentSize().background(ink), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xF52C1026), Color(0x1AFF8BAD)))))
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 22.dp)) {
            Text("Descobrir música", fontSize = 29.sp, lineHeight = 39.sp, letterSpacing = (-1.6).sp,
                fontWeight = FontWeight.Black, color = Color.White)
            Spacer(Modifier.height(14.dp))
            Surface(shape = CircleShape, color = petal, contentColor = ink) {
                Row(Modifier.padding(horizontal = 15.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_search, null)
                    Spacer(Modifier.width(7.dp))
                    Text("Buscar", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private val sleeves = listOf(0xFFAA2857, 0xFF006373, 0xFF6B3969, 0xFF9A4516, 0xFF106354, 0xFF94274C)

@Composable
internal fun GenrePair(row: Int, pair: List<MusicCollection>, open: (MusicCollection) -> Unit) {
    Row(Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pair.forEachIndexed { col, mix ->
            val tone = Color(sleeves[(row * 2 + col) % sleeves.size])
            Box(Modifier.weight(1f).height(70.dp).clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(tone, androidx.compose.ui.graphics.lerp(tone,ink,.44f)))).clickable { open(mix) }) {
                Canvas(Modifier.matchParentSize()) {
                    val center = Offset(size.width * .96f, size.height * .97f)
                    val radius = size.height * .82f
                    drawCircle(Color(0xB21B1725), radius, center)
                    for (ring in 4..9) drawCircle(Color.White.copy(alpha = .12f),
                        radius * ring / 10, center, style = Stroke(width = 1.dp.toPx()))
                    drawCircle(tone, radius * .32f, center)
                    drawCircle(Color(0xFFFAD3DE), radius * .06f, center)
                }
                Text(mix.name, Modifier.align(Alignment.CenterStart).padding(start = 14.dp,end=22.dp), maxLines=2, overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = Color.White,
                    fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
internal fun ListeningCover(track: com.redento.domain.Track, play: () -> Unit) {
    var tone by artworkTone(track.art)
    Surface(onClick = play, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        color = artworkSurface(tone), contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(112.dp)) {
                RecordArt(Modifier.size(84.dp).align(Alignment.CenterEnd))
                Cover(track.art, Modifier.size(84.dp), track.title, shape = RoundedCornerShape(8.dp), onTone = { tone = it })
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Volte a ouvir", style = MaterialTheme.typography.labelLarge, fontWeight=FontWeight.SemiBold)
                Text(track.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_play, "Tocar") }
            }
        }
    }
}

@Composable
internal fun DailyMix(mix: MusicCollection, tracks: List<com.redento.domain.Track>, open: () -> Unit) {
    val voice = mix.id == com.redento.domain.PODCAST_MIX
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)
        .clip(RoundedCornerShape(20.dp))
        .then(if (voice) Modifier.background(Color(0xFFFFDCE6))
            else Modifier.background(Brush.horizontalGradient(listOf(petal, Color(0xFFFFB8CE), Color(0xFFFFDCE6)))))
        .clickable(onClick = open)) {
        if (!voice) Canvas(Modifier.matchParentSize()) {
            val origin=Offset(size.width*.93f, size.height*.54f)
            repeat(5) { i ->
                drawCircle(Color.White.copy(alpha=.35f), size.height*(.48f+.085f*i), origin,
                    style=Stroke(width=1.3.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Eyebrow("Feito para você",ink)
                Text(mix.name, color=ink,fontWeight = FontWeight.Black, letterSpacing = (-1).sp,
                    style = MaterialTheme.typography.headlineSmall)
                Text(mix.subtitle, color=ink,style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Box(Modifier.size(108.dp, 86.dp)) {
                if (voice) MotionArt(MotionStyle.VOICE, Modifier.align(Alignment.CenterEnd)
                    .size(80.dp).background(ink, CircleShape).padding(14.dp), petal, continuous = false)
                else {
                    RecordArt(Modifier.align(Alignment.CenterEnd).size(80.dp), pool)
                    tracks.firstOrNull()?.let {
                        Cover(it.art, Modifier.align(Alignment.CenterStart).size(76.dp).rotate(-8f), mix.name)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExploreStyles(model: MusicModel, open: (MusicCollection) -> Unit) {
    val picks by model.listeningPicks.collectAsStateWithLifecycle()
    if (picks.isEmpty()) return
    Section("Pelo que você ouve")
    androidx.compose.foundation.lazy.LazyRow(contentPadding=PaddingValues(horizontal=16.dp), horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        // Keep the viewport anchored to the rank, not to yesterday's leading artist.
        items(picks.size) { index ->
            val pick = picks[index]
            val reveal = entrance(pick.id, 260)
            val name = pick.name
            val tint = if(index%2==0) petal else pool
            val width = if (picks.size > 2) Modifier.widthIn(max = 184.dp).fillParentMaxWidth(.435f)
                else Modifier.width(170.dp)
            Box(width.height(92.dp).graphicsLayer {
                alpha = reveal.value
                translationY = (1f - reveal.value) * 10.dp.toPx()
            }.clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(tint,Color(0xFFFFDBCC))))
                .clickable { open(pick) }) {
                RecordArt(Modifier.size(74.dp).align(Alignment.BottomEnd).offset(30.dp,16.dp),tint)
                Column(Modifier.align(Alignment.CenterStart).padding(start=14.dp,end=36.dp)) {
                    Eyebrow("Mix",ink)
                    Text(name,color=ink,fontWeight=FontWeight.Black,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun CollectionBanner(model: MusicModel) {
    val likes by model.likes.collectAsStateWithLifecycle()
    val lists by model.playlists.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    Box(Modifier.padding(horizontal=16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.linearGradient(listOf(petal,Color(0xFFFFD0BF),pool)))) {
        RecordArt(Modifier.align(Alignment.CenterEnd).size(116.dp).offset(x=26.dp),pool)
        Column(Modifier.padding(start=18.dp,end=94.dp,top=18.dp,bottom=18.dp)) {
            Eyebrow("Minha coleção",ink)
            Text("${likes.size} curtidas",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black,color=ink)
            Text("${lists.size} playlists  ·  ${downloads.size} baixadas",color=ink,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
