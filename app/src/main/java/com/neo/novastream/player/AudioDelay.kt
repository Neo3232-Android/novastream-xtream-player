package com.neo.novastream.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real audio delay / lip-sync (v1.2.63).
 *
 * A PCM [AudioProcessor] in the DefaultAudioSink chain: positive delay
 * inserts that much silence after every flush (start/seek), so audio
 * genuinely plays later than video; negative delay drops that much
 * audio after a flush, so audio plays earlier. This is wired into the
 * renderer, not a subtitle offset in disguise.
 *
 * Honest limit: encoded passthrough/offload audio bypasses PCM
 * processors, so delay applies to decoded PCM playback (the normal
 * phone-speaker/headphone path), not HDMI passthrough.
 */
@androidx.media3.common.util.UnstableApi
class AudioDelayProcessor : BaseAudioProcessor() {

    @Volatile
    var delayMs: Long = 0L
        set(value) {
            field = value.coerceIn(-2_000L, 2_000L)
        }

    private var pendingSilenceBytes: Int = 0
    private var pendingDropBytes: Int = 0

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        // Only PCM encodings can be silence-padded/dropped safely.
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_8BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT
        ) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    private fun bytesForMs(ms: Long): Int {
        val format = inputAudioFormat
        if (format == AudioProcessor.AudioFormat.NOT_SET) return 0
        val bytesPerFrame = format.channelCount *
            when (format.encoding) {
                C.ENCODING_PCM_8BIT -> 1
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_24BIT -> 3
                else -> 4
            }
        val frames = format.sampleRate * ms / 1_000L
        return (frames * bytesPerFrame).toInt()
    }

    override fun onFlush() {
        val delay = delayMs
        pendingSilenceBytes = if (delay > 0) bytesForMs(delay) else 0
        pendingDropBytes = if (delay < 0) bytesForMs(-delay) else 0
    }

    override fun onReset() {
        pendingSilenceBytes = 0
        pendingDropBytes = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        var buffer = inputBuffer
        if (pendingDropBytes > 0) {
            val drop = minOf(pendingDropBytes, buffer.remaining())
            buffer.position(buffer.position() + drop)
            pendingDropBytes -= drop
            if (!buffer.hasRemaining()) return
        }
        if (pendingSilenceBytes > 0) {
            val silence = replaceOutputBuffer(pendingSilenceBytes + buffer.remaining())
            silence.order(ByteOrder.nativeOrder())
            // 8-bit PCM silence is 128, everything else is 0.
            val silenceByte: Byte =
                if (inputAudioFormat.encoding == C.ENCODING_PCM_8BIT) {
                    128.toByte()
                } else {
                    0
                }
            repeat(pendingSilenceBytes) { silence.put(silenceByte) }
            pendingSilenceBytes = 0
            silence.put(buffer)
            silence.flip()
            return
        }
        val output = replaceOutputBuffer(buffer.remaining())
        output.put(buffer)
        output.flip()
    }

    companion object {
        const val MIN_MS = -2_000L
        const val MAX_MS = 2_000L
        const val STEP_MS = 50L

        fun clamp(ms: Long): Long = ms.coerceIn(MIN_MS, MAX_MS)

        fun label(ms: Long): String = when {
            ms == 0L -> "0 ms (in sync)"
            ms > 0 -> "+$ms ms (audio later)"
            else -> "$ms ms (audio earlier)"
        }
    }
}
