package com.redento.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.R
import com.redento.domain.*

@Composable
internal fun Glyph(id: Int, description: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(id), description, modifier.size(22.dp))
}

@Composable
internal fun FirstListen(search: () -> Unit, import: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp)) {
        Text("Nada tocado ainda", style = MaterialTheme.typography.headlineSmall)
        Text("Busque uma música ou traga uma playlist do Spotify ou do YouTube.",
            Modifier.padding(top = 6.dp, bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PinkButton(search) { Text("Buscar música") }
            TextButton(import) { Text("Importar playlist") }
        }
    }
}

private class SleeveTone(back: Long, text: Long) { val back = Color(back); val text = Color(text) }
// Blossom pink, sky blue and orange, with two deep tones for contrast.
private val sleeveTones = listOf(SleeveTone(0xFFFE96AF, 0xFF3B0A20), SleeveTone(0xFF03BFFC, 0xFF00202E),
    SleeveTone(0xFFFE9C07, 0xFF2E1A00), SleeveTone(0xFFF9CDD5, 0xFF4A0B22),
    SleeveTone(0xFF004B66, 0xFFC8EFFF), SleeveTone(0xFFA62C55, 0xFFFFFFFF))

@Composable
internal fun GenrePair(pair: List<MusicCollection>, row: Int, sleeves: Map<String, String>, open: (MusicCollection) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pair.forEachIndexed { column, mix ->
            // By position, so that neighbours never share a colour.
            val tone = sleeveTones[(row * 2 + column) % sleeveTones.size]
            val art = sleeves[mix.name.lowercase()]
            Box(Modifier.weight(1f).heightIn(min = 88.dp).clip(tileShape).background(tone.back).clickable { open(mix) }) {
                if (art != null) Cover(art, Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 10.dp).rotate(18f).size(68.dp), mix.name)
                Text(mix.name, Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = if (art == null) 12.dp else 64.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, color = tone.text,
                    style = MaterialTheme.typography.titleMedium)
            }
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
internal fun ListeningCover(track: Track, playing: Boolean, play: () -> Unit) {
    var tone by artworkTone(track.art)
    Surface(onClick = play, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        color = artworkSurface(tone), contentColor = MaterialTheme.colorScheme.onSurface, shape = tileShape) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 142.dp, height = 104.dp)) {
                RecordArt(Modifier.align(Alignment.CenterEnd).size(96.dp), spinning = false)
                Cover(track.art, Modifier.size(104.dp), track.title,
                    shape = androidx.compose.ui.graphics.RectangleShape, onTone = { tone = it })
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), if (playing) "Pausar" else "Voltar a ouvir",
                    Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** Real sleeves when there are any. Otherwise the name itself is the artwork. */
@Composable
private fun MixTile(mix: MusicCollection, tracks: List<Track>, tone: SleeveTone, open: () -> Unit) {
    val hasArt = tracks.any { it.art.isNotBlank() } || mix.art.isNotBlank()
    Column(Modifier.width(148.dp).clickable(onClick = open)) {
        if (tracks.any { it.art.isNotBlank() }) PlaylistArt(tracks, Modifier.size(148.dp))
        else if (hasArt) Cover(mix.art, Modifier.size(148.dp), mix.name, shape = sleeveShape)
        else Box(Modifier.size(148.dp).clip(sleeveShape).background(tone.back).padding(12.dp),
            contentAlignment = Alignment.BottomStart) {
            Text(mix.name, color = tone.text, maxLines = 4, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.headlineSmall)
        }
        if (hasArt) Text(mix.name, Modifier.padding(top = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall)
        if (mix.subtitle.isNotBlank()) Text(mix.subtitle, Modifier.padding(top = if (hasArt) 0.dp else 8.dp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private class MixEntry(val source: String, val mix: MusicCollection, val tracks: List<Track>)

@Composable
internal fun MixShelf(model: MusicModel, music: Boolean, podcasts: Boolean, open: (MusicCollection, String) -> Unit) {
    val seeds by model.dailySeeds.collectAsStateWithLifecycle()
    val personal by model.personalLists.collectAsStateWithLifecycle()
    val entries = remember(seeds, personal, music, podcasts) {
        buildList {
            if (music) add(MixEntry("daily", MusicCollection("daily", Kind.PLAYLIST, MUSIC_MIX_TITLE,
                seeds.firstOrNull()?.art.orEmpty(),
                seeds.joinToString(", ") { it.artist }.ifBlank { "Muda todo dia" }), seeds))
            personal.forEach { add(MixEntry("personal", it.collection, it.tracks)) }
            if (podcasts) add(MixEntry("daily", podcastMixCard(), emptyList()))
        }
    }
    if (entries.isEmpty()) return
    Section("Mixes")
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(entries, key = { _, it -> it.mix.id }) { index, entry -> MixTile(entry.mix, entry.tracks, sleeveTones[(index + 1) % sleeveTones.size]) { open(entry.mix, entry.source) } }
    }
}

@Composable
internal fun ExploreStyles(model: MusicModel, open: (MusicCollection) -> Unit) {
    val picks by model.listeningPicks.collectAsStateWithLifecycle()
    if (picks.isEmpty()) return
    Section("Pelo que você ouve")
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // No keys: the viewport stays anchored to the rank, not to yesterday's leading artist.
        itemsIndexed(picks) { index, pick -> MixTile(pick, emptyList(), sleeveTones[index % sleeveTones.size]) { open(pick) } }
    }
}

@Composable
internal fun CollectionSummary(model: MusicModel) {
    val likes by model.likes.collectAsStateWithLifecycle()
    val lists by model.playlists.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    Text(counted(likes.size, "curtida", "curtidas") + ", " + counted(lists.size, "playlist", "playlists") +
        " e " + counted(downloads.size, "baixada", "baixadas"),
        Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
