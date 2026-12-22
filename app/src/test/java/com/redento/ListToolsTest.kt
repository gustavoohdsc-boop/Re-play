package com.redento

import androidx.compose.ui.graphics.luminance
import com.redento.domain.*
import com.redento.ui.replayColors
import org.junit.Assert.*
import org.junit.Test

class ListToolsTest {
    private fun song(id: String, title: String, artist: String = "A", seconds: Int = 0) =
        Track(id, title, artist, "", "", "", "", seconds)
    private fun ids(rows: List<Track>) = rows.map { it.id }

    @Test fun titleOrderIgnoresCaseAndAccentsAndKeepsTies() {
        val rows = listOf(song("1", "Zebra"), song("2", "água"), song("3", "Bala"), song("4", "Água"))
        assertEquals(listOf("2", "4", "3", "1"), ids(orderedSongs(rows, SongOrder.TITLE)))
        assertSame(rows, orderedSongs(rows, SongOrder.ORIGINAL))
    }

    @Test fun artistOrderFallsBackToTitleAndUnknownDurationsGoLast() {
        val rows = listOf(song("1", "B", "Lua", 90), song("2", "A", "Lua"), song("3", "C", "Ímã", 40))
        assertEquals(listOf("3", "2", "1"), ids(orderedSongs(rows, SongOrder.ARTIST)))
        assertEquals(listOf("3", "1", "2"), ids(orderedSongs(rows, SongOrder.SHORTEST)))
    }

    @Test fun dragSnapsToTheNearestRowInsideTheQueue() {
        assertEquals(2, dropIndex(2, 30f, 72, 5))
        assertEquals(3, dropIndex(2, 40f, 72, 5))
        assertEquals(0, dropIndex(2, -900f, 72, 5))
        assertEquals(5, dropIndex(2, 900f, 72, 5))
        assertEquals(2, dropIndex(2, 900f, 0, 5))
    }

    @Test fun labelsAgreeInNumberAndUseDecimalComma() {
        assertEquals("1 música", songCount(1))
        assertEquals("0 músicas", songCount(0))
        assertEquals(listOf("1×", "1,25×", "0,75×", "2×"), listOf(1f, 1.25f, .75f, 2f).map(::speedLabel))
    }

    @Test fun textIsReadableOnEveryThemeSurface() {
        for (theme in listOf("Dinâmico", "Rosa", "OLED")) for (dark in listOf(false, true)) {
            if (theme == "OLED" && !dark) continue
            val c = replayColors(theme, dark)
            val pairs = listOf(c.surface, c.surfaceContainer, c.surfaceContainerHigh)
                .associateWith { listOf(c.onSurface, c.onSurfaceVariant, c.primary, c.secondary) } +
                (c.primaryContainer to listOf(c.onPrimaryContainer)) + (c.secondaryContainer to listOf(c.onSecondaryContainer))
            for ((back, texts) in pairs) {
                for (text in texts) {
                    val light = maxOf(back.luminance(), text.luminance()) + .05f
                    val shade = minOf(back.luminance(), text.luminance()) + .05f
                    assertTrue("$theme dark=$dark $text on $back", light / shade >= 4.5f)
                }
            }
        }
    }

    @Test fun genreSleevesNeverRepeatACover() {
        fun song(id: String, genre: String, art: String) = Track(id, id, "Artista", "", "", "", art, genre = genre)
        val sleeves = genreSleeves(listOf(song("1", "Rock", "a"), song("2", "MPB", "a"), song("3", "MPB", "b"), song("4", "Rock", "c"), song("5", "Pop", "")))
        assertEquals(mapOf("rock" to "a", "mpb" to "b"), sleeves)
    }
}
