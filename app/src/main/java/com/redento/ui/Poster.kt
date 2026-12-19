package com.redento.ui

import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withClip
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import com.redento.domain.Statistics
import java.text.NumberFormat

internal data class StoryLine(val title: String, val detail: String, val art: String)
internal enum class PosterStyle { TIME, ARTIST, SONGS, ALBUM, GENRE }
internal data class Story(val heading: String, val lines: List<StoryLine>, val style: PosterStyle, val motion: MotionStyle = MotionStyle.BLOOM, val genre: String = "") {
    val list get() = style == PosterStyle.SONGS
    fun description(year: Int) = "$year. $heading. " + lines.joinToString(". ") { "${it.title}, ${it.detail}" }
}

internal fun stories(stats: Statistics): List<Story> = buildList<Story> {
    if (stats.totalMs <= 0) return@buildList
    val minutes = if (stats.totalMs < 60000) "<1" else
        NumberFormat.getIntegerInstance(pt).format(stats.totalMs / 60000)
    val best = stats.tracks.firstOrNull()
    if (stats.podcasts) {
        add(Story("Meus podcasts", listOf(StoryLine(minutes,
            "min · ${daysLabel(stats.calendar.size)} com podcasts", best?.cover.orEmpty())), PosterStyle.TIME))
        stats.artists.firstOrNull()?.let {
            add(Story("Programa nº 1", listOf(StoryLine(it.name, listeningTime(it.ms) + " de escuta", it.cover)), PosterStyle.ARTIST))
        }
        if (best != null) add(Story("Top episódios", stats.tracks.take(5).map {
            StoryLine(it.name, it.songs.first().artist, it.cover)
        }, PosterStyle.SONGS))
        return@buildList
    }
    add(Story("Meu ano em minutos", listOf(StoryLine(minutes,
        "${daysLabel(stats.calendar.size)} com música", best?.cover.orEmpty())), PosterStyle.TIME))
    stats.artists.firstOrNull()?.let {
        add(Story("Artista nº 1", listOf(StoryLine(it.name, listeningTime(it.ms) + " de música", it.cover)), PosterStyle.ARTIST))
    }
    if (best != null) add(Story("Minhas mais ouvidas", stats.tracks.take(5).map {
        StoryLine(it.name, it.songs.first().artist, it.cover)
    }, PosterStyle.SONGS))
    stats.albums.firstOrNull()?.let {
        add(Story("Álbum nº 1", listOf(StoryLine(it.name, it.songs.first().artist, it.cover)), PosterStyle.ALBUM))
    }
    stats.genres.firstOrNull()?.let {
        add(Story("Meu gênero favorito", listOf(StoryLine(it.name, listeningTime(it.ms) + " de música", "")), PosterStyle.GENRE))
    }
}.let { cards: List<Story> ->
    val genre = if (stats.podcasts) "Podcasts" else stats.genres.firstOrNull()?.name.orEmpty()
    val motion = motionFor(genre)
    cards.map { it.copy(motion = motion, genre = genre) }
}

// One fixed layout for preview and sharing. No UI controls or personal account identifiers.
internal class Poster(private val year: Int, private val story: Story) {
    private val ink = 0xff091923.toInt()
    private val cyan = 0xff5af2ec.toInt()
    private val pink = 0xffff9aba.toInt()
    private val accent = intArrayOf(pink, cyan, 0xffffc15d.toInt(), 0xffbaadff.toInt(), story.motion.tint.toInt())[story.style.ordinal]
    private val alt = if (accent == pink) cyan else pink
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private lateinit var canvas: Canvas

    private fun text(value: String, x: Float, y: Float, size: Float, max: Float,
                     color: Int = ink, bold: Boolean = true) {
        paint.color = color
        paint.typeface = Typeface.create(if (bold) "sans-serif-black" else "sans-serif-medium", Typeface.NORMAL)
        paint.textSize = size
        val clean = value.replace('\n',' ').replace('\r',' ').trim()
        val measured = paint.measureText(clean)
        if (measured > max) paint.textSize = (size * max * .98f / measured).coerceAtLeast(minOf(size, 53f))
        val fitted = TextUtils.ellipsize(clean, paint, max, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, x, y, paint)
    }

    private fun record(x: Float, y: Float, r: Float) {
        paint.color = ink
        canvas.drawCircle(x, y, r, paint)
        paint.style = Paint.Style.STROKE
        for (i in 10..23) {
            paint.strokeWidth = if (i % 4 == 0) r * .009f else r * .004f
            paint.color = if (i % 4 == 0) 0x665af2ec else 0x36ffffff
            canvas.drawCircle(x, y, r * i / 24, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = alt
        canvas.drawCircle(x, y, r * .39f, paint)
        paint.color = ink
        canvas.drawCircle(x, y, r * .062f, paint)
    }

    private fun sleeve(image: Bitmap?, x: Float, y: Float, side: Float, radius: Float = side * .055f) {
        if (image == null) {
            record(x + side/2, y + side/2, side/2)
            return
        }
        val d = minOf(image.width, image.height)
        val l = (image.width - d)/2
        val t = (image.height - d)/2
        val dst = RectF(x, y, x + side, y + side)
        canvas.withClip(Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }) {
            paint.color = Color.WHITE
            drawBitmap(image, Rect(l,t,l+d,t+d), dst, paint)
        }
    }

    fun render(images: Map<String, Bitmap>): Bitmap {
        val bitmap = createBitmap(1080,1920,Bitmap.Config.ARGB_8888)
        canvas = Canvas(bitmap)
        paint.shader = LinearGradient(0f, 0f, 1080f, 1690f,
            intArrayOf(accent, accent, pink), floatArrayOf(0f,.52f,1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,1080f,1920f,paint)
        paint.shader = null
        paint.color = alt
        canvas.drawCircle(1060f, -180f, 465f, paint)
        text("Re-play", 76f, 154f, 55f, 480f)
        text(year.toString(), 856f, 154f, 55f, 190f)
        paint.color = ink
        canvas.drawRect(76f, 207f, 1004f, 212f, paint)
        text(story.heading, 76f, 367f, 98f, 928f)
        if (story.list) {
            val gap = if (story.lines.size >= 4) 226f else 296f
            val start = 1000f - (story.lines.size - 1) * gap / 2
            story.lines.forEachIndexed { i, line ->
                val mid = start + gap*i
                text((i+1).toString(), 76f, mid+34, 90f, 95f)
                sleeve(images[line.art], 177f, mid-85f, 170f)
                text(line.title, 385f, mid-5, 63f, 620f)
                text(line.detail, 385f, mid+61, 46f, 620f, bold = false)
            }
        } else {
            val line = story.lines.first()
            val cover = images[line.art]
            when (story.style) {
                PosterStyle.ARTIST -> {
                    canvas.withSave {
                        repeat(32) {
                            paint.color = if (it % 2 == 0) ink else alt
                            drawRoundRect(RectF(524f, 450f, 556f, 595f), 16f, 16f, paint)
                            rotate(11.25f, 540f, 854f)
                        }
                    }
                    record(540f, 854f, 328f)
                    if (cover != null) sleeve(cover, 250f, 564f, 580f, 290f)
                }
                PosterStyle.GENRE -> {
                    val peaks = listOf(80,155,240,125,300,395,201,95,162,304,232,116,254,370,175,96,55)
                    peaks.forEachIndexed { i, amplitude ->
                        val x = 76f + i * 55
                        paint.color = ink
                        canvas.drawRoundRect(RectF(x,854f-amplitude,x+43,854f+amplitude),22f,22f,paint)
                        paint.color = alt
                        val shift = if (i % 2 == 0) amplitude * .38f else amplitude * -.48f
                        canvas.drawCircle(x+21.5f,854f+shift,15f,paint)
                    }
                }
                PosterStyle.ALBUM -> {
                    canvas.withSave {
                        for (i in 0..3) {
                            paint.color = if (i % 2 == 0) ink else alt
                            drawRoundRect(RectF(210f,524f,870f,1184f),38f,38f,paint)
                            rotate(10f,540f,854f)
                        }
                    }
                    sleeve(cover,210f,524f,660f)
                }
                else -> {
                    record(if (cover == null) 540f else 771f, 854f, 392f)
                    if (cover != null) {
                        canvas.withRotation(-7f, 435f, 854f) {
                            paint.color = alt
                            drawRoundRect(RectF(92f,535f,807f,1250f), 39f,39f,paint)
                            sleeve(cover, 76f, 497f, 712f)
                        }
                    }
                }
            }
            text(line.title, 76f, 1478f, if (story.style == PosterStyle.TIME) 205f else 132f, 928f)
            text(line.detail, 82f, 1584f, 61f, 916f, bold = false)
        }
        paint.color = ink
        canvas.drawRect(0f, 1690f, 1080f, 1920f, paint)
        if (story.genre.isBlank()) text("RETROSPECTIVA", 76f, 1816f, 46f, 610f, accent)
        else {
            text("RETROSPECTIVA", 76f, 1770f, 35f, 610f, pink)
            text(story.genre, 76f, 1850f, 66f, 610f, story.motion.tint.toInt())
        }
        for (i in 0..11) {
            val h = intArrayOf(12,29,49,20,37,17)[i%6].toFloat()
            paint.color = if (i % 3 == 0) alt else accent
            val x = 735f + 23*i
            canvas.drawRoundRect(RectF(x,1796f-h,x+14,1796f+h),7f,7f,paint)
        }
        return bitmap
    }
}
