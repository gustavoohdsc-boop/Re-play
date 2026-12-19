package com.redento.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redento.R
import com.redento.domain.*
import kotlin.math.roundToInt

private val frequencyLabels = listOf("80 Hz", "250 Hz", "1 kHz", "3,5 kHz", "10 kHz")

@Composable
private fun BandGraph(profile: SoundProfile) {
    val colors = MaterialTheme.colorScheme
    val accent = if (profile.enabled) colors.primary else colors.onSurfaceVariant
    val end = if (profile.enabled) colors.secondary else accent
    Canvas(Modifier.fillMaxWidth().height(90.dp)
        .background(colors.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(14.dp)) {
        val center = size.height / 2
        val curve = Path()
        val step = size.width / profile.levels.lastIndex
        drawLine(accent.copy(alpha = .28f), Offset(0f, center), Offset(size.width, center), 1.dp.toPx())
        var previous = center
        profile.levels.forEachIndexed { i, db ->
            val x = step * i
            val y = center - db * center / 9
            drawLine(accent.copy(alpha = .12f), Offset(x, 0f), Offset(x, size.height))
            if (i == 0) curve.moveTo(x, y) else {
                val middle = x - step / 2
                curve.cubicTo(middle, previous, middle, y, x, y)
            }
            drawCircle(if (i < 3) accent else end, 4.dp.toPx(), Offset(x, y))
            previous = y
        }
        drawPath(curve, Brush.horizontalGradient(listOf(accent, end)), style = Stroke(2.dp.toPx()))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoundSheet(model: MusicModel, dismiss: () -> Unit) {
    val profile by model.sound.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    DisposableEffect(model) {
        onDispose { model.adjustSound(model.sound.value) }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Equalizador", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(if (profile.enabled) profile.preset else "Desligado", color = colors.primary)
                }
                Switch(profile.enabled, { model.adjustSound(profile.copy(enabled = it)) },
                    Modifier.semantics { contentDescription = "Equalizador" })
            }
            Spacer(Modifier.height(12.dp))
            val compatibility by model.compatibility.collectAsStateWithLifecycle()
            if (compatibility) Text("Modo compatível ativo. Os ajustes ficam salvos e voltam quando o serviço de áudio reiniciar.",
                color = colors.primary)
            BandGraph(profile)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                soundPresets.forEach { (label, values) ->
                    FilterChip(profile.enabled && profile.levels == values,
                        { model.adjustSound(profile.copy(enabled = true, levels = values)) },
                        { Text(label) }, shape = CircleShape)
                }
            }
            profile.levels.forEachIndexed { i, db ->
                val label = frequencyLabels[i]
                val value = (if (db > 0) "+" else "") + "$db dB"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.width(68.dp), style = MaterialTheme.typography.labelLarge)
                    val slider = remember { SliderState(db.toFloat(), steps = 17, trackRange = -9f..9f) }
                    slider.value = db.toFloat()
                    Slider(slider, { newValue ->
                        val current = model.sound.value
                        val updated = current.levels.toMutableList()
                        updated[i] = newValue.roundToInt()
                        model.adjustSound(current.copy(enabled = true, levels = updated), save = false)
                    }, Modifier.weight(1f).semantics { contentDescription = label; stateDescription = value },
                        onValueChangeFinished = { model.adjustSound(model.sound.value) })
                    Text(value, Modifier.width(60.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        color = if (db == 0) colors.onSurfaceVariant else colors.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Normalizar volume", fontWeight = FontWeight.Bold)
                    Text("Ajusta o volume aos poucos para suavizar diferenças entre gravações.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Switch(profile.normalize, { model.adjustSound(profile.copy(normalize = it)) },
                    Modifier.semantics { contentDescription = "Normalizar volume" })
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ model.adjustSound(SoundProfile()) }) { Text("Restaurar padrão") }
                Button(dismiss) { Text("Concluir") }
            }
        }
    }
}

@Composable
internal fun SoundSettings(model: MusicModel) {
    var show by remember { mutableStateOf(false) }
    val profile by model.sound.collectAsStateWithLifecycle()
    val active = listOfNotNull(profile.preset.takeIf { profile.enabled }, "Volume normalizado".takeIf { profile.normalize })
    ListItem(content = { Text("Equalizador e volume") },
        supportingContent = { Text(active.joinToString(" · ").ifBlank { "Efeitos desligados" }) },
        leadingContent = { Glyph(R.drawable.ic_sound, null) }, modifier = Modifier.clickable { show = true })
    if (show) SoundSheet(model) { show = false }
}
