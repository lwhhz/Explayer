package com.kyant.backdrop.catalog

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.asmusic.expressive.ui.audio.SpectralFeatureExtractor
import com.asmusic.expressive.ui.audio.SpectralFeatures
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Latest analysed spectral frame of decoded playback audio (see [SpectralFeatures] for field semantics). */
data class LegacyAudioFrame(
    val level: Float = 0f,
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val flux: Float = 0f,
    val onset: Float = 0f,
    val onsetBand: Int = 0,
    val onsetSeq: Int = 0,
    val streamMs: Float = 0f,
    val timestampNanos: Long = 0L,
)

/** Decoded PCM format snapshot seen at the analyzer tap (used by Signal Path / bit-depth fallback). */
data class LegacyPcmFormat(
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val channelCount: Int = 0,
    val isFloat: Boolean = false,
)

/**
 * Zero-copy pass-through Media3 [AudioProcessor] that taps decoded PCM before it reaches the
 * speaker. It never mutates samples and needs no RECORD_AUDIO permission: the player already has
 * the exact stream that is audible, including network streams and local files.
 *
 * Feature extraction (STFT band energies, spectral flux and peak-picked onsets) lives in the pure
 * Kotlin [SpectralFeatureExtractor] so it can be unit-tested without Android; this class only
 * converts decoded PCM to mono samples and publishes the extractor's latest frame.
 */
@OptIn(UnstableApi::class)
class LegacyAudioAnalyzer : BasePassthroughTap() {
    private var sampleRate = 0
    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var bytesPerSample = 0

    private var extractor: SpectralFeatureExtractor? = null

    @Volatile private var snapshot = LegacyAudioFrame()

    @Volatile private var pcmFormat = LegacyPcmFormat()

    /** Optional listener for format changes; may be called from the audio thread. */
    @Volatile var onFormatChanged: (() -> Unit)? = null

    fun frame(): LegacyAudioFrame = snapshot

    fun pcmFormat(): LegacyPcmFormat? = pcmFormat.takeIf { it.sampleRateHz > 0 && it.channelCount > 0 && it.bitDepth > 0 }

    override fun onConfigure(format: AudioProcessor.AudioFormat): Boolean {
        sampleRate = format.sampleRate
        channels = format.channelCount
        encoding = format.encoding
        bytesPerSample =
            when (encoding) {
                C.ENCODING_PCM_8BIT -> 1
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_24BIT -> 3
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
                else -> 0
            }
        if (sampleRate <= 0 || channels <= 0 || bytesPerSample == 0) {
            extractor = null
            pcmFormat = LegacyPcmFormat()
            onFormatChanged?.invoke()
            return false
        }
        pcmFormat =
            LegacyPcmFormat(
                sampleRateHz = sampleRate,
                bitDepth =
                    when (encoding) {
                        C.ENCODING_PCM_8BIT -> 8
                        C.ENCODING_PCM_16BIT -> 16
                        C.ENCODING_PCM_24BIT -> 24
                        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                        else -> 0
                    },
                channelCount = channels,
                isFloat = encoding == C.ENCODING_PCM_FLOAT,
            )
        onFormatChanged?.invoke()
        extractor =
            SpectralFeatureExtractor(sampleRate) { features ->
                publish(features)
            }
        snapshot = LegacyAudioFrame()
        return true
    }

    override fun onFlush() {
        extractor?.reset()
        snapshot = LegacyAudioFrame()
    }

    override fun onReset() {
        sampleRate = 0
        channels = 0
        encoding = C.ENCODING_INVALID
        bytesPerSample = 0
        extractor = null
        pcmFormat = LegacyPcmFormat()
        snapshot = LegacyAudioFrame()
        onFormatChanged?.invoke()
    }

    override fun analyze(buffer: ByteBuffer) {
        val ch = channels
        val bps = bytesPerSample
        val target = extractor ?: return
        if (sampleRate <= 0 || ch <= 0 || bps <= 0) return
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.remaining() >= ch * bps) {
            var mono = 0f
            for (c in 0 until ch) {
                mono += readSample(buffer, encoding, bps)
            }
            target.push(mono / ch)
        }
    }

    private fun publish(features: SpectralFeatures) {
        snapshot =
            LegacyAudioFrame(
                level = features.level,
                bass = features.bass,
                mid = features.mid,
                treble = features.treble,
                flux = features.flux,
                onset = features.onset,
                onsetBand = features.onsetBand,
                onsetSeq = features.onsetSeq,
                streamMs = features.streamMs,
                timestampNanos = System.nanoTime(),
            )
    }

    private fun readSample(
        buffer: ByteBuffer,
        encoding: Int,
        bps: Int,
    ): Float =
        when (encoding) {
            C.ENCODING_PCM_8BIT -> {
                ((buffer.get().toInt() and 0xFF) - 128) / 128f
            }

            C.ENCODING_PCM_16BIT -> {
                buffer.short.toFloat() / 32768f
            }

            C.ENCODING_PCM_24BIT -> {
                val b0 = buffer.get().toInt() and 0xFF
                val b1 = buffer.get().toInt() and 0xFF
                val b2 = buffer.get()
                val value = b0 or (b1 shl 8) or (b2.toInt() shl 16)
                (if (value and 0x800000 != 0) value or 0xFF000000.toInt() else value) / 8388608f
            }

            C.ENCODING_PCM_32BIT -> {
                buffer.int.toFloat() / 2147483648f
            }

            C.ENCODING_PCM_FLOAT -> {
                val value = buffer.float
                if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
            }

            else -> {
                buffer.position(buffer.position() + bps)
                0f
            }
        }
}

/**
 * Minimal pass-through [AudioProcessor]: analyses a duplicate view and forwards the original
 * decoded bytes unchanged into a reusable direct buffer.
 */
@OptIn(UnstableApi::class)
abstract class BasePassthroughTap : AudioProcessor {
    private var configuredFormat = AudioProcessor.AudioFormat.NOT_SET
    private var active = false
    private var pendingOutput: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var copyBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    protected abstract fun onConfigure(format: AudioProcessor.AudioFormat): Boolean

    protected open fun onFlush() = Unit

    protected open fun onReset() = Unit

    protected abstract fun analyze(buffer: ByteBuffer)

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        configuredFormat = inputAudioFormat
        active = onConfigure(inputAudioFormat)
        return inputAudioFormat
    }

    override fun isActive(): Boolean = active

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (active) runCatching { analyze(inputBuffer.duplicate()) }
        val remaining = inputBuffer.remaining()
        if (remaining > 0) {
            if (copyBuffer.capacity() < remaining) {
                copyBuffer = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
            }
            copyBuffer.clear()
            copyBuffer.put(inputBuffer)
            copyBuffer.flip()
            pendingOutput = copyBuffer
        }
        inputBuffer.position(inputBuffer.limit())
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val out = pendingOutput
        pendingOutput = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && !pendingOutput.hasRemaining()

    override fun flush() {
        pendingOutput = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        onFlush()
    }

    override fun reset() {
        pendingOutput = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        configuredFormat = AudioProcessor.AudioFormat.NOT_SET
        active = false
        onReset()
    }
}
