package com.kyant.backdrop.catalog.rhythm

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import com.asmusic.expressive.ui.audio.StreamingMonoResampler
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class RhythmDecodeException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

internal class RhythmAnalysisCancelledException : Exception("rhythm analysis cancelled")

/**
 * 离线节拍分析的 PCM 解码器：MediaExtractor + MediaCodec 解出 16-bit / float PCM，下混单声道，
 * 流式重采样到 44.1 kHz 后通过 [onSamples] 交给原生分析器。
 *
 * 仅用于后台 IO 线程（不播放、不改动播放器状态）；解码失败、编码不支持、曲目超过 8 分钟或协程取消时
 * 抛异常 / 停止，由 [RhythmGridManager] 记日志并回退实时节拍钟。
 */
internal object RhythmPcmDecoder {
    const val TARGET_SAMPLE_RATE_HZ: Int = 44_100

    const val MAX_DURATION_MS: Long = 480_000L

    const val MAX_OUTPUT_SAMPLES: Int = TARGET_SAMPLE_RATE_HZ * 480

    data class Stats(
        val sampleCount: Int,
        val durationMs: Long,
        val sourceSampleRateHz: Int,
        val sourceChannels: Int,
    )

    fun decodeFile(
        context: Context,
        file: File,
        isCancelled: () -> Boolean,
        onSamples: (FloatArray, Int) -> Boolean,
    ): Stats = decode(context, Uri.fromFile(file), isCancelled, onSamples)

    fun decode(
        context: Context,
        uri: Uri,
        isCancelled: () -> Boolean,
        onSamples: (FloatArray, Int) -> Boolean,
    ): Stats {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            openExtractor(context, extractor, uri)
            val trackIndex = findAudioTrack(extractor)
            if (trackIndex < 0) throw RhythmDecodeException("no audio track")
            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: throw RhythmDecodeException("missing mime")
            val declaredDurationUs = inputFormat.optLong(MediaFormat.KEY_DURATION, 0L)
            if (declaredDurationUs > MAX_DURATION_MS * 1_000L + 5_000_000L) {
                throw RhythmDecodeException("track too long: ${declaredDurationUs / 1_000_000L}s")
            }
            var sourceSampleRate = inputFormat.optInt(MediaFormat.KEY_SAMPLE_RATE, 0)
            var sourceChannels = inputFormat.optInt(MediaFormat.KEY_CHANNEL_COUNT, 0)
            var pcmEncoding = inputFormat.optInt(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            var totalOutputSamples = 0

            val codec = MediaCodec.createDecoderByType(mime)
            decoder = codec
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var resampler: StreamingMonoResampler? =
                if (sourceSampleRate > 0) {
                    StreamingMonoResampler(sourceSampleRate, TARGET_SAMPLE_RATE_HZ)
                } else {
                    null
                }
            val monoChunk = FloatArray(StreamingMonoResampler.MAX_INPUT_SAMPLES)
            val resampled = FloatArray(StreamingMonoResampler.OUT_CAPACITY)

            fun emitResampled(
                input: FloatArray,
                count: Int,
            ) {
                if (count <= 0) return
                val activeResampler = resampler ?: throw RhythmDecodeException("missing source sample rate")
                val produced = activeResampler.process(input, count, resampled)
                if (produced <= 0) return
                totalOutputSamples += produced
                if (totalOutputSamples > MAX_OUTPUT_SAMPLES) {
                    throw RhythmDecodeException("decoded audio exceeds 8 minutes")
                }
                if (!onSamples(resampled, produced)) {
                    throw RhythmDecodeException("native feed rejected")
                }
            }

            var inputDone = false
            var outputDone = false
            var lastProgressAt = SystemClock.elapsedRealtime()
            val bufferInfo = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (isCancelled()) throw RhythmAnalysisCancelledException()

                var progressed = false
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer =
                            codec.getInputBuffer(inputIndex)
                                ?: throw RhythmDecodeException("null decoder input buffer")
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        progressed = true
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outputIndex >= 0 -> {
                        if (bufferInfo.size > 0) {
                            val outputBuffer =
                                codec.getOutputBuffer(outputIndex)
                                    ?: throw RhythmDecodeException("null decoder output buffer")
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val encoding = pcmEncoding
                            val channels = sourceChannels
                            val frames =
                                convertToMono(
                                    buffer = outputBuffer.duplicate(),
                                    encoding = encoding,
                                    channels = channels,
                                    monoChunk = monoChunk,
                                    onMonoChunk = { array, count -> emitResampled(array, count) },
                                )
                            if (frames < 0) {
                                throw RhythmDecodeException("unsupported pcm encoding $encoding")
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        progressed = true
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }

                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = codec.outputFormat
                        val newSampleRate = outputFormat.optInt(MediaFormat.KEY_SAMPLE_RATE, sourceSampleRate)
                        val newChannels = outputFormat.optInt(MediaFormat.KEY_CHANNEL_COUNT, sourceChannels)
                        val newEncoding = outputFormat.optInt(MediaFormat.KEY_PCM_ENCODING, pcmEncoding)
                        if (totalOutputSamples > 0 && newSampleRate != sourceSampleRate) {
                            throw RhythmDecodeException("sample rate changed mid-stream: $newSampleRate")
                        }
                        sourceSampleRate = newSampleRate
                        sourceChannels = newChannels
                        pcmEncoding = newEncoding
                        if (sourceSampleRate > 0) {
                            resampler = StreamingMonoResampler(sourceSampleRate, TARGET_SAMPLE_RATE_HZ)
                        }
                        progressed = true
                    }

                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        Unit
                    }
                }

                if (progressed) {
                    lastProgressAt = SystemClock.elapsedRealtime()
                } else if (SystemClock.elapsedRealtime() - lastProgressAt > STALL_TIMEOUT_MS) {
                    throw RhythmDecodeException("decoder stalled")
                }
            }

            if (totalOutputSamples < MIN_OUTPUT_SAMPLES) {
                throw RhythmDecodeException("decoded audio too short: $totalOutputSamples")
            }
            return Stats(
                sampleCount = totalOutputSamples,
                durationMs = totalOutputSamples * 1_000L / TARGET_SAMPLE_RATE_HZ,
                sourceSampleRateHz = sourceSampleRate,
                sourceChannels = sourceChannels,
            )
        } finally {
            if (decoder != null) {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
            }
            runCatching { extractor.release() }
        }
    }

    private fun openExtractor(
        context: Context,
        extractor: MediaExtractor,
        uri: Uri,
    ) {
        if (uri.scheme == "file") {
            val path = uri.path ?: throw RhythmDecodeException("empty file uri")
            extractor.setDataSource(path)
        } else {
            extractor.setDataSource(context, uri, null)
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime?.startsWith("audio/") == true) return i
        }
        return -1
    }

    /**
     * 将一帧解码输出下混成单声道并分片调用 [onMonoChunk]；返回原始帧数，遇到不支持的位深返回 -1。
     * 输出缓冲的 position/limit 已由调用方限定为有效 PCM 数据。
     */
    private fun convertToMono(
        buffer: ByteBuffer,
        encoding: Int,
        channels: Int,
        monoChunk: FloatArray,
        onMonoChunk: (FloatArray, Int) -> Unit,
    ): Int {
        if (channels <= 0) return -1
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        var filled = 0
        var totalFrames = 0
        when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> {
                val shorts = buffer.asShortBuffer()
                val frames = shorts.remaining() / channels
                for (f in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until channels) sum += shorts.get() / 32_768f
                    monoChunk[filled++] = sum / channels
                    totalFrames++
                    if (filled == monoChunk.size) {
                        onMonoChunk(monoChunk, filled)
                        filled = 0
                    }
                }
            }

            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floats = buffer.asFloatBuffer()
                val frames = floats.remaining() / channels
                for (f in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val value = floats.get()
                        if (value.isFinite()) sum += value.coerceIn(-1f, 1f)
                    }
                    monoChunk[filled++] = sum / channels
                    totalFrames++
                    if (filled == monoChunk.size) {
                        onMonoChunk(monoChunk, filled)
                        filled = 0
                    }
                }
            }

            else -> {
                return -1
            }
        }
        if (filled > 0) onMonoChunk(monoChunk, filled)
        return totalFrames
    }

    private fun MediaFormat.optInt(
        key: String,
        defaultValue: Int,
    ): Int = if (containsKey(key)) getInteger(key) else defaultValue

    private fun MediaFormat.optLong(
        key: String,
        defaultValue: Long,
    ): Long = if (containsKey(key)) getLong(key) else defaultValue

    private const val TIMEOUT_US: Long = 10_000L

    private const val STALL_TIMEOUT_MS: Long = 20_000L

    private const val MIN_OUTPUT_SAMPLES: Int = TARGET_SAMPLE_RATE_HZ / 2
}
