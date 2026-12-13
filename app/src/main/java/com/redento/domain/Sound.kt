package com.redento.domain

import java.nio.ByteBuffer
import kotlin.math.*

val bandFrequencies = listOf(80, 250, 1000, 3500, 10000)
val soundPresets = linkedMapOf(
    "Neutro" to listOf(0, 0, 0, 0, 0),
    "Graves" to listOf(5, 3, 0, -1, 0),
    "Voz" to listOf(-3, -1, 3, 3, 0),
    "Brilho" to listOf(-1, 0, 0, 2, 4),
    "Acústico" to listOf(2, 0, 2, 1, 2)
)

data class SoundProfile(
    val enabled: Boolean = false,
    val normalize: Boolean = false,
    val levels: List<Int> = soundPresets.getValue("Neutro")
) {
    init { require(levels.size == bandFrequencies.size && levels.all { it in -9..9 }) }
    val preset get() = soundPresets.entries.firstOrNull { it.value == levels }?.key ?: "Personalizado"
}

// Each state-variable band has its own channel history. Only its output mix changes on a slider move.
private class Band(rate: Int, frequency: Int, channels: Int) {
    private val g = tan(PI * frequency / rate)
    private val a = 1.0 / (1.0 + g * (g + 1.0))
    private val b = g * a
    private val c = g * b
    private val first = DoubleArray(channels)
    private val second = DoubleArray(channels)
    var target = 0.0
    var mix = 0.0
    fun filter(input: Double, channel: Int): Double {
        val diff = input - second[channel]
        val pass = a * first[channel] + b * diff
        val low = second[channel] + b * first[channel] + c * diff
        first[channel] = 2 * pass - first[channel]
        second[channel] = 2 * low - second[channel]
        return input + mix * pass
    }
}

internal class SoundEngine(private val rate: Int, private val channels: Int) {
    private val bands = bandFrequencies.filter { it < rate * .48 }.map { Band(rate, it, channels) }.toTypedArray()
    private val adjustment = 1.0 - exp(-1.0 / (rate * .01))
    private var previous: SoundProfile? = null
    private var gain = 1.0
    private var targetGain = 1.0
    private var energy = 0.0
    private var frames = 0
    private var smoothing = adjustment
    private var bypass = true

    private fun update(profile: SoundProfile) {
        if (previous == profile) return
        for (i in bands.indices) {
            val level = if (profile.enabled) profile.levels[i] else 0
            bands[i].target = 10.0.pow(level / 20.0) - 1
        }
        if (previous?.normalize != profile.normalize) {
            frames = 0
            energy = 0.0
            targetGain = 1.0
            smoothing = adjustment
        }
        bypass = !profile.normalize && bands.all { it.target == 0.0 }
        previous = profile
    }

    private fun measure() {
        val rms = sqrt(energy / (frames * channels))
        // Ignore silence. Aim for -18 dBFS RMS with at most +6 dB and -18 dB correction.
        if (rms > .008) {
            targetGain = (.126 / rms).coerceIn(.126, 2.0)
            val seconds = if (targetGain < gain) .18 else 1.8
            smoothing = 1.0 - exp(-1.0 / (rate * seconds))
        }
        frames = 0
        energy = 0.0
    }

    fun process(input: ByteBuffer, output: ByteBuffer, profile: SoundProfile) {
        if (!input.hasRemaining()) return
        update(profile)
        // Keep read and write cursors independent for in-place PCM processing.
        val source = if (input === output) input.duplicate().order(input.order()) else input
        while (source.remaining() >= channels * 2) {
            // Finish the fade on the same frame regardless of decoder block size.
            if (bypass && abs(gain - 1) < .00001 && bands.all { abs(it.mix) < .00001 }) {
                if (input === output) input.position(input.limit()) else output.put(source)
                return
            }
            for (band in bands) band.mix += (band.target - band.mix) * adjustment
            gain += (targetGain - gain) * smoothing
            for (channel in 0 until channels) {
                var sample = source.short / 32768.0
                for (band in bands) sample = band.filter(sample, channel)
                if (profile.normalize) energy += sample * sample
                val scaled = sample * gain
                // Smoothly compress peaks above 90% without integer wraparound.
                val peak = abs(scaled)
                val limited = if (peak <= .9) scaled else sign(scaled) * (1 - .01 / (peak - .8))
                output.putShort((limited * 32768).roundToInt().coerceIn(-32768, 32767).toShort())
            }
            if (profile.normalize && ++frames >= rate / 10) measure()
        }
    }
}
