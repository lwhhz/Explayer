package com.kyant.backdrop.catalog.rhythm

import android.content.Context
import android.net.Uri
import com.asmusic.expressive.ui.audio.RhythmGrid
import java.io.File

/**
 * Essentia RhythmExtractor2013（multifeature）离线分析器：解码 → 原生计算 → [RhythmGrid]。
 *
 * 只在后台 IO 线程调用，每次分析独立 handle；任何失败抛异常，由 [RhythmGridManager] 统一记录并回退。
 */
internal class OfflineRhythmAnalyzer(
    private val context: Context,
) {
    fun analyzeUri(
        uri: Uri,
        expectedDurationMs: Long,
        isCancelled: () -> Boolean,
    ): RhythmGrid =
        analyze(expectedDurationMs, isCancelled) { handle, cancel ->
            RhythmPcmDecoder.decode(context, uri, cancel) { samples, count ->
                EssentiaRhythmBridge.feed(handle, samples, count)
            }
        }

    fun analyzeFile(
        file: File,
        expectedDurationMs: Long,
        isCancelled: () -> Boolean,
    ): RhythmGrid =
        analyze(expectedDurationMs, isCancelled) { handle, cancel ->
            RhythmPcmDecoder.decodeFile(context, file, cancel) { samples, count ->
                EssentiaRhythmBridge.feed(handle, samples, count)
            }
        }

    private fun analyze(
        expectedDurationMs: Long,
        isCancelled: () -> Boolean,
        decode: (handle: Long, isCancelled: () -> Boolean) -> RhythmPcmDecoder.Stats,
    ): RhythmGrid {
        if (!EssentiaRhythmBridge.isAvailable) {
            throw RhythmDecodeException("libessentia_rhythm unavailable")
        }
        if (expectedDurationMs > RhythmPcmDecoder.MAX_DURATION_MS + 5_000L) {
            throw RhythmDecodeException("track too long: ${expectedDurationMs / 1_000L}s")
        }
        val expectedSamples =
            if (expectedDurationMs > 0L) {
                (
                    (
                        expectedDurationMs.coerceAtMost(RhythmPcmDecoder.MAX_DURATION_MS) *
                            RhythmPcmDecoder.TARGET_SAMPLE_RATE_HZ
                    ) / 1_000L
                ).toInt()
            } else {
                0
            }
        val handle = EssentiaRhythmBridge.create(RhythmPcmDecoder.TARGET_SAMPLE_RATE_HZ, expectedSamples)
        if (handle == 0L) throw RhythmDecodeException("native create failed")
        try {
            val stats = decode(handle, isCancelled)
            if (isCancelled()) throw RhythmAnalysisCancelledException()
            val raw =
                EssentiaRhythmBridge.finish(handle)
                    ?: throw RhythmDecodeException("essentia returned no rhythm result")
            return parseNativeResult(raw, stats.durationMs)
                ?: throw RhythmDecodeException("essentia result rejected as invalid grid")
        } finally {
            EssentiaRhythmBridge.destroy(handle)
        }
    }

    internal companion object {
        const val MIN_BEATS: Int = 4

        /** Essentia BeatTrackerMultiFeature 的 confidence 范围是 [0, 5.32]，统一归一到 [0, 1]。 */
        const val ESSENTIA_MAX_CONFIDENCE: Float = 5.32f

        /**
         * 把 JNI 返回的 `[bpm, confidence, tickSeconds...]` 转成秒 → 毫秒的 [RhythmGrid]。
         * 无效 / 拍点过少返回 null，由调用方回退实时节拍钟。
         */
        fun parseNativeResult(
            raw: FloatArray,
            durationMs: Long,
        ): RhythmGrid? {
            if (raw.size < 2 + MIN_BEATS) return null
            val bpm = raw[0]
            val confidence = raw[1]
            if (!bpm.isFinite() || bpm <= 0f || !confidence.isFinite()) return null
            val beats = ArrayList<Float>(raw.size - 2)
            for (i in 2 until raw.size) {
                val seconds = raw[i]
                if (!seconds.isFinite() || seconds < 0f) continue
                beats += seconds * 1_000f
            }
            if (beats.size < MIN_BEATS) return null
            val grid =
                RhythmGrid(
                    bpm = bpm,
                    beatTimesMs = beats,
                    confidence = (confidence / ESSENTIA_MAX_CONFIDENCE).coerceIn(0f, 1f),
                    durationMs = durationMs.coerceAtLeast(0L),
                    engine = RhythmGrid.ENGINE_ESSENTIA_RHYTHM_2013,
                    formatVersion = RhythmGrid.FORMAT_VERSION,
                )
            return grid.takeIf { it.isValid }
        }
    }
}
