package com.asmusic.expressive.ui.audio

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一帧频谱分析结果（约 11.6 ms 一帧）。
 *
 * - [level] / [bass] / [mid] / [treble]：AGC 归一化后的 0..1 频带能量。稳态乐段约 0.7，鼓点等
 *   瞬态能打到 0.9 以上，安静段回落到 0；不再用固定 dB 线性映射，母带响度不会把能量顶死在 1.0。
 * - [flux]：无量纲谱通量（ODF）分数，约 1.0 表示明显起音。
 * - [onset] / [onsetBand] / [onsetSeq]：特征层按分析帧率峰值挑选出的起音（强度 0.3..1，主频带
 *   0=低 / 1=中 / 2=高）。它们保持到下一次起音为止，[onsetSeq] 每发一次起音自增，UI 轮询时
 *   用序号判断有没有新起音，不会因为轮询掉帧而漏事件。
 * - [streamMs]：该帧窗口中心相对上次 [reset] 的输出 PCM 时间（毫秒）。
 * - [beatSeq] / [beatStrength] / [bpm] / [beatConfidence]：因果节拍钟（[BeatClock]）的输出。
 *   [beatSeq] 每发一拍自增，[beatStrength]（0.3..1）保持到下一拍；[bpm] 为当前锁定的速度（未锁定为 0），
 *   [beatConfidence] 为自相关峰显著度（0..1，低于阈值时不打拍）。与起音一样，UI 按序号增量消费不漏拍。
 */
data class SpectralFeatures(
    val level: Float,
    val bass: Float,
    val mid: Float,
    val treble: Float,
    val flux: Float,
    val onset: Float,
    val onsetBand: Int,
    val onsetSeq: Int,
    val streamMs: Float,
    val silent: Boolean,
    val beatSeq: Int = 0,
    val beatStrength: Float = 0f,
    val bpm: Float = 0f,
    val beatConfidence: Float = 0f,
)

/**
 * 纯 Kotlin 实时频谱特征提取：流式单声道 PCM → STFT 分频带能量 + 谱通量 ODF + 峰值挑选起音 + AGC。
 *
 * 设计约束：
 * - 运行在音频线程：FFT 表与各类缓冲在构造时预分配，[push] 不产生临时对象（每帧只回调一个
 *   [SpectralFeatures]）。
 * - 与 UI 帧率解耦：按分析帧率（约 86 帧/秒）处理全部帧，起音峰值在下一帧到达时确认局部极大，
 *   因此 UI 以 60 fps 轮询也不会漏掉起音。
 * - 窗长约 23 ms（44.1 kHz / 48 kHz 为 1024 点，96 kHz 为 2048 点），hop 约 11.6 ms。
 */
class SpectralFeatureExtractor(
    sampleRateHz: Int,
    private val onFrame: (SpectralFeatures) -> Unit,
) {
    private val sampleRate: Int = sampleRateHz.coerceAtLeast(8_000)

    private val fftSize: Int = nearestPowerOfTwo(sampleRate * TARGET_WINDOW_SECONDS)

    private val halfSize: Int = fftSize / 2

    private val hop: Int = max(1, min((sampleRate / TARGET_FRAME_RATE_HZ + 0.5f).roundToInt(), halfSize))

    private val frameSeconds: Float = hop.toFloat() / sampleRate

    private val beatClock = BeatClock(frameSeconds * 1_000f)

    private val window = FloatArray(fftSize) { 0.5f - 0.5f * cos(TWO_PI * it / fftSize) }

    private val windowSum: Float = window.sum()

    private val invWindowSum: Float = 1f / windowSum

    private val bits: Int = Integer.numberOfTrailingZeros(fftSize)

    private val bitRev = IntArray(fftSize) { Integer.reverse(it) ushr (32 - bits) }

    private val cosTable = FloatArray(halfSize) { cos(TWO_PI * it / fftSize) }

    private val sinTable = FloatArray(halfSize) { sin(TWO_PI * it / fftSize) }

    private val binHz: Float = sampleRate.toFloat() / fftSize

    private val lowRange: IntRange =
        run {
            val first = ceil(LOW_MIN_HZ / binHz).toInt().coerceIn(1, halfSize - 2)
            val last = floor(LOW_MAX_HZ / binHz).toInt().coerceIn(first, halfSize - 2)
            first..last
        }

    private val midRange: IntRange =
        run {
            val first = lowRange.last + 1
            val last = floor(MID_MAX_HZ / binHz).toInt().coerceIn(first, halfSize - 2)
            first..last
        }

    private val highRange: IntRange =
        run {
            val first = midRange.last + 1
            val last = floor(HIGH_MAX_HZ / binHz).toInt().coerceIn(first, halfSize - 2)
            first..last
        }

    private val frameBuffer = FloatArray(fftSize)

    private var frameFill = 0

    private val re = FloatArray(fftSize)

    private val im = FloatArray(fftSize)

    private val prevLogMag = FloatArray(halfSize)

    private var hasPrevSpectrum = false

    private var totalSamples = 0L

    private var frameIndex = 0L

    private val agcCoef = 1f - exp(-frameSeconds / AGC_TAU_SECONDS)

    private var refLevelDb = Float.NaN

    private var refBassDb = Float.NaN

    private var refMidDb = Float.NaN

    private var refTrebleDb = Float.NaN

    private val fluxStatsCoef = 1f - exp(-frameSeconds / FLUX_STATS_TAU_SECONDS)

    private var fluxMean = 0f

    private var fluxVariance = 0f

    private var fluxM2 = 0f

    private var fluxFrames = 0

    private var lastOnsetStrength = 0f

    private var lastOnsetBand = 0

    private var onsetSeq = 0

    private var pendingValid = false

    private var pendingZ = 0f

    private var pendingPrevZ = 0f

    private var pendingLowFlux = 0f

    private var pendingMidFlux = 0f

    private var pendingHighFlux = 0f

    private var pendingAboveGate = false

    private var lastOnsetFrame = Long.MIN_VALUE / 4

    private val minOnsetGapFrames: Long = max(1L, (MIN_ONSET_GAP_SECONDS / frameSeconds).toLong())

    private val lowBinCount: Float = (lowRange.last - lowRange.first + 1).toFloat()

    private val midBinCount: Float = (midRange.last - midRange.first + 1).toFloat()

    private val highBinCount: Float = (highRange.last - highRange.first + 1).toFloat()

    /** 最近一帧的原始谱通量（调试 / 单测用）。 */
    internal var lastRawFlux: Float = 0f
        private set

    /** 最近一次发出起音时峰值帧的 z 分数（调试 / 单测用）。 */
    internal var lastOnsetZ: Float = 0f
        private set

    /** 追加一个单声道样本（约 -1..1）；样本攒满一帧时触发 [onFrame]。 */
    fun push(sample: Float) {
        frameBuffer[frameFill++] = sample
        totalSamples++
        if (frameFill == fftSize) {
            analyzeFrame()
            frameBuffer.copyInto(frameBuffer, destinationOffset = 0, startIndex = hop, endIndex = fftSize)
            frameFill = fftSize - hop
        }
    }

    /** 清空全部状态（seek / 切歌 / 重置时调用）。 */
    fun reset() {
        frameFill = 0
        hasPrevSpectrum = false
        totalSamples = 0L
        frameIndex = 0L
        refLevelDb = Float.NaN
        refBassDb = Float.NaN
        refMidDb = Float.NaN
        refTrebleDb = Float.NaN
        fluxMean = 0f
        fluxVariance = 0f
        fluxM2 = 0f
        fluxFrames = 0
        lastOnsetStrength = 0f
        lastOnsetBand = 0
        onsetSeq = 0
        pendingValid = false
        pendingZ = 0f
        pendingPrevZ = 0f
        pendingLowFlux = 0f
        pendingMidFlux = 0f
        pendingHighFlux = 0f
        pendingAboveGate = false
        lastOnsetFrame = Long.MIN_VALUE / 4
        beatClock.reset()
        prevLogMag.fill(0f)
    }

    private fun analyzeFrame() {
        for (i in 0 until fftSize) {
            re[i] = frameBuffer[i] * window[i]
            im[i] = 0f
        }
        fft(re, im)

        val hadPrevSpectrum = hasPrevSpectrum
        var levelPower = 0f
        var bassPower = 0f
        var midPower = 0f
        var treblePower = 0f
        var rawFlux = 0f
        var lowFlux = 0f
        var midFlux = 0f
        var highFlux = 0f

        for (k in 1 until halfSize) {
            val amplitude = 2f * sqrt(re[k] * re[k] + im[k] * im[k]) * invWindowSum
            val logValue = ln(1f + LOG_COMPRESSION * amplitude)
            if (hadPrevSpectrum) {
                val diff = logValue - prevLogMag[k]
                if (diff > 0f) {
                    rawFlux += diff
                    when {
                        k <= lowRange.last -> lowFlux += diff
                        k <= midRange.last -> midFlux += diff
                        k <= highRange.last -> highFlux += diff
                    }
                }
            }
            prevLogMag[k] = logValue

            val power = 0.5f * amplitude * amplitude
            levelPower += power
            when {
                k in lowRange -> bassPower += power
                k in midRange -> midPower += power
                k in highRange -> treblePower += power
            }
        }
        hasPrevSpectrum = true

        val levelDb = amplitudeDb(sqrt(levelPower))
        val silent = levelDb < SILENCE_DB

        val level: Float
        val bass: Float
        val mid: Float
        val treble: Float
        if (silent) {
            level = 0f
            bass = 0f
            mid = 0f
            treble = 0f
        } else {
            val bassDb = amplitudeDb(sqrt(bassPower))
            val midDb = amplitudeDb(sqrt(midPower))
            val trebleDb = amplitudeDb(sqrt(treblePower))
            refLevelDb = updateReference(refLevelDb, levelDb)
            refBassDb = updateReference(refBassDb, bassDb)
            refMidDb = updateReference(refMidDb, midDb)
            refTrebleDb = updateReference(refTrebleDb, trebleDb)
            level = agcNormalise(levelDb, refLevelDb)
            bass = agcNormalise(bassDb, refBassDb)
            mid = agcNormalise(midDb, refMidDb)
            treble = agcNormalise(trebleDb, refTrebleDb)
        }

        val z: Float
        if (fluxFrames < FLUX_WARMUP_FRAMES) {
            // 暖机期用 Welford 精确累计原始谱通量的均值/方差，期间不出 z 与起音：EMA 方差尚未
            // 收敛时做 z 归一化会把底噪或开头的稳态声放大成假起音。
            fluxFrames++
            val delta = rawFlux - fluxMean
            fluxMean += delta / fluxFrames
            fluxM2 += delta * (rawFlux - fluxMean)
            fluxVariance = if (fluxFrames > 1) fluxM2 / fluxFrames else 0f
            z = 0f
        } else {
            val std = sqrt(fluxVariance + FLUX_VARIANCE_FLOOR)
            z =
                if (silent || !hadPrevSpectrum) {
                    0f
                } else {
                    ((rawFlux - fluxMean) / std).coerceIn(0f, MAX_FLUX_SCORE)
                }
            val delta = rawFlux - fluxMean
            fluxMean += fluxStatsCoef * delta
            fluxVariance += fluxStatsCoef * (delta * delta - fluxVariance)
        }
        lastRawFlux = rawFlux

        if (fluxFrames >= FLUX_WARMUP_FRAMES) {
            detectOnset(
                z = z,
                rawFlux = rawFlux,
                lowFlux = lowFlux,
                midFlux = midFlux,
                highFlux = highFlux,
                aboveGate = !silent && rawFlux > MIN_RAW_FLUX && rawFlux > fluxMean * FLUX_MEAN_RATIO,
            )
        }

        val streamMs = max(0L, totalSamples - fftSize / 2) * 1000f / sampleRate
        beatClock.process(streamMs, if (silent) 0f else z, silent)
        frameIndex++
        onFrame(
            SpectralFeatures(
                level = level,
                bass = bass,
                mid = mid,
                treble = treble,
                flux = z,
                onset = lastOnsetStrength,
                onsetBand = lastOnsetBand,
                onsetSeq = onsetSeq,
                streamMs = streamMs,
                silent = silent,
                beatSeq = beatClock.beatSeq,
                beatStrength = beatClock.beatStrength,
                bpm = beatClock.bpm,
                beatConfidence = beatClock.beatConfidence,
            ),
        )
    }

    /**
     * 峰值挑选：下一帧到达后才能确认上一帧是局部极大（上一帧 > 再上一帧 且 >= 当前帧），
     * 超过阈值并满足不应期时发出起音；比“边到边判”多约 11.6 ms 延迟，但不会把鼓点上升沿误当峰。
     */
    private fun detectOnset(
        z: Float,
        rawFlux: Float,
        lowFlux: Float,
        midFlux: Float,
        highFlux: Float,
        aboveGate: Boolean,
    ) {
        if (
            pendingValid &&
            pendingAboveGate &&
            pendingZ >= ONSET_Z_THRESHOLD &&
            pendingZ > pendingPrevZ &&
            pendingZ >= z &&
            frameIndex - lastOnsetFrame >= minOnsetGapFrames
        ) {
            val excess = ((pendingZ - ONSET_Z_THRESHOLD) / ONSET_SCORE_SPAN).coerceIn(0f, 1f)
            lastOnsetZ = pendingZ
            lastOnsetStrength = MIN_ONSET_STRENGTH + (1f - MIN_ONSET_STRENGTH) * excess
            lastOnsetBand =
                when {
                    pendingLowFlux >= pendingMidFlux && pendingLowFlux >= pendingHighFlux -> 0
                    pendingMidFlux >= pendingHighFlux -> 1
                    else -> 2
                }
            onsetSeq++
            lastOnsetFrame = frameIndex
        }
        pendingPrevZ = pendingZ
        pendingZ = z
        // 按频带 bin 数归一，避免宽带（高频 bin 多）仅凭 bin 数量压过集中在少数 bin 的低频鼓点。
        pendingLowFlux = lowFlux / lowBinCount
        pendingMidFlux = midFlux / midBinCount
        pendingHighFlux = highFlux / highBinCount
        pendingAboveGate = aboveGate
        pendingValid = true
    }

    private fun updateReference(
        reference: Float,
        db: Float,
    ): Float =
        when {
            db < REF_NOISE_FLOOR_DB -> reference
            reference.isNaN() -> db
            else -> reference + (db - reference) * agcCoef
        }

    private fun agcNormalise(
        db: Float,
        reference: Float,
    ): Float = if (reference.isNaN()) 0f else (AGC_CENTER + (db - reference) / AGC_RANGE_DB).coerceIn(0f, 1f)

    private fun amplitudeDb(amplitude: Float): Float = 20f * log10(max(amplitude, 1e-7f))

    private fun fft(
        re: FloatArray,
        im: FloatArray,
    ) {
        for (i in 0 until fftSize) {
            val j = bitRev[i]
            if (j > i) {
                val tr = re[i]
                re[i] = re[j]
                re[j] = tr
                val ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        var len = 2
        while (len <= fftSize) {
            val half = len shr 1
            val step = fftSize / len
            var start = 0
            while (start < fftSize) {
                var k = 0
                while (k < half) {
                    val wr = cosTable[k * step]
                    val wi = -sinTable[k * step]
                    val a = start + k
                    val b = a + half
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    k++
                }
                start += len
            }
            len = len shl 1
        }
    }

    private companion object {
        const val TWO_PI = (2.0 * PI).toFloat()
        const val TARGET_WINDOW_SECONDS = 0.0232f
        const val TARGET_FRAME_RATE_HZ = 86.13f
        const val LOW_MIN_HZ = 20f
        const val LOW_MAX_HZ = 200f
        const val MID_MAX_HZ = 2_000f
        const val HIGH_MAX_HZ = 12_000f
        const val LOG_COMPRESSION = 100f

        /** 全带 RMS 低于该 dBFS 视为静音：输出归零且不更新 AGC 参考，避免放大底噪。 */
        const val SILENCE_DB = -60f

        /** 单个频带低于该 dB 时不更新参考电平，避免把参考电平拖到噪声底。 */
        const val REF_NOISE_FLOOR_DB = -85f
        const val AGC_CENTER = 0.7f
        const val AGC_RANGE_DB = 24f
        const val AGC_TAU_SECONDS = 1.5f
        const val FLUX_STATS_TAU_SECONDS = 1.2f

        /** 方差下限（std 下限 0.5）：稳态音/底噪的原始谱通量只有极小的纹波，不设下限会被 z 分数放大成假起音。 */
        const val FLUX_VARIANCE_FLOOR = 0.25f
        const val FLUX_WARMUP_FRAMES = 52
        const val MAX_FLUX_SCORE = 8f
        const val MIN_RAW_FLUX = 0.05f

        /**
         * 峰值至少要是近期均值的 2 倍：稳态宽带噪声（白噪/底噪）谱通量均值很大、波动只有约 1.3 倍，
         * 纯 z 分数仍可能在长尾上偶发越线，加这道比值门可稳定压掉非音乐噪声。
         */
        const val FLUX_MEAN_RATIO = 2.0f
        const val ONSET_Z_THRESHOLD = 3.0f
        const val ONSET_SCORE_SPAN = 2.5f
        const val MIN_ONSET_STRENGTH = 0.3f
        const val MIN_ONSET_GAP_SECONDS = 0.07f

        fun nearestPowerOfTwo(value: Float): Int {
            val exponent = ln(max(value, 128f).toDouble()) / ln(2.0)
            val power = exponent.roundToInt().coerceIn(8, 13)
            return 2.0.pow(power).toInt()
        }
    }
}
