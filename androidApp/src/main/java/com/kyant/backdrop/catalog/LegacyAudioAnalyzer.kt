package com.kyant.backdrop.catalog

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.asmusic.expressive.ui.audio.AudioTimeline
import com.asmusic.expressive.ui.audio.SpectralFeatureExtractor
import com.asmusic.expressive.ui.audio.SpectralFeatures
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Latest analysed spectral frame of decoded playback audio (see [SpectralFeatures] for field semantics).
 * [timestampNanos] is [System.nanoTime] when the frame was published or looked up.
 */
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
    val beatSeq: Int = 0,
    val beatStrength: Float = 0f,
    val bpm: Float = 0f,
    val beatConfidence: Float = 0f,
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
 * converts decoded PCM to mono samples and publishes the extractor's latest frame. Each frame is
 * also appended to an [AudioTimeline] ring buffer, so the UI can look up the frame that matches the
 * player's audible position instead of the newest (pre-buffered) one.
 */
@OptIn(UnstableApi::class)
class LegacyAudioAnalyzer : BasePassthroughTap() {
    private var sampleRate = 0
    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var bytesPerSample = 0

    private var extractor: SpectralFeatureExtractor? = null

    private val timeline = AudioTimeline()

    @Volatile private var snapshot = LegacyAudioFrame()

    @Volatile private var pcmFormat = LegacyPcmFormat()

    /** Optional listener for format changes; may be called from the audio thread. */
    @Volatile var onFormatChanged: (() -> Unit)? = null

    fun frame(): LegacyAudioFrame = snapshot

    fun pcmFormat(): LegacyPcmFormat? = pcmFormat.takeIf { it.sampleRateHz > 0 && it.channelCount > 0 && it.bitDepth > 0 }

    /** 当前 epoch；每次 PCM flush / 重置 / 重新配置自增（seek、切歌、换格式都会开启新 epoch）。 */
    val epoch: Int
        get() = timeline.epoch

    /** 环形缓冲里最旧一帧的 streamMs；缓冲为空为 null。 */
    val earliestStreamMs: Float?
        get() = timeline.earliestStreamMs

    /** 环形缓冲里最新一帧（预缓冲最前端）的 streamMs；缓冲为空为 null。 */
    val latestStreamMs: Float?
        get() = timeline.latestStreamMs

    /** 当前 epoch 已锚定的基准播放位置（毫秒）；本 epoch 还没按播放位置取过帧时为 null。 */
    val anchorBaseMs: Long?
        get() = timeline.anchorBaseMs

    /** 取 streamMs 离 [streamMs] 最近的历史帧；缓冲为空返回 null，越界时取最旧 / 最新帧。 */
    fun frameAt(streamMs: Float): LegacyAudioFrame? = timeline.frameAt(streamMs)?.toLegacyFrame()

    /**
     * 取播放器当前播放位置（毫秒）对应的历史帧，抵消「分析点在 AudioTrack 之前」造成的 0.25–0.75 s
     * 视觉超前：首次看到新 epoch 时把 [positionMs] 记为基准，之后按 `positionMs − 基准` 取帧。
     * 缓冲为空（刚 flush）返回 null，由调用方回退到 [frame]；本 epoch 的锚定基准见 [anchorBaseMs]。
     */
    fun frameAtPlaybackPosition(positionMs: Long): LegacyAudioFrame? = timeline.frameForPosition(positionMs)?.toLegacyFrame()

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
            timeline.onFlush()
            snapshot = LegacyAudioFrame()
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
        // 新格式的 PCM 时间轴从 0 重新计时：开启新 epoch 并清空上一段流的帧。
        timeline.onFlush()
        snapshot = LegacyAudioFrame()
        return true
    }

    override fun onFlush() {
        extractor?.reset()
        timeline.onFlush()
        snapshot = LegacyAudioFrame()
    }

    override fun onReset() {
        sampleRate = 0
        channels = 0
        encoding = C.ENCODING_INVALID
        bytesPerSample = 0
        extractor = null
        pcmFormat = LegacyPcmFormat()
        timeline.onFlush()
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
        timeline.onFrame(features)
        snapshot = features.toLegacyFrame()
    }

    private fun SpectralFeatures.toLegacyFrame(): LegacyAudioFrame =
        LegacyAudioFrame(
            level = level,
            bass = bass,
            mid = mid,
            treble = treble,
            flux = flux,
            onset = onset,
            onsetBand = onsetBand,
            onsetSeq = onsetSeq,
            streamMs = streamMs,
            beatSeq = beatSeq,
            beatStrength = beatStrength,
            bpm = bpm,
            beatConfidence = beatConfidence,
            timestampNanos = System.nanoTime(),
        )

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
