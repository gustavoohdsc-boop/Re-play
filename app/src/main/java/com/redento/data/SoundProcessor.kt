package com.redento.data

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.redento.domain.SoundEngine
import com.redento.domain.SoundProfile
import java.nio.ByteBuffer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SoundRenderers(context: Context, private val settings: Settings) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
        DefaultAudioSink.Builder(context)
            .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(SoundProcessor { settings.sound.value }))
            .build()
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SoundProcessor(private val profile: () -> SoundProfile) : BaseAudioProcessor() {
    private var engine: SoundEngine? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush(streamMetadata: androidx.media3.common.audio.AudioProcessor.StreamMetadata) {
        engine = if (inputAudioFormat.channelCount > 0 && inputAudioFormat.sampleRate > 0)
            SoundEngine(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val source = inputBuffer.duplicate().order(inputBuffer.order())
        val output = replaceOutputBuffer(inputBuffer.remaining())
        engine?.process(source, output, profile()) ?: output.put(source)
        inputBuffer.position(source.position())
        output.flip()
    }
}
