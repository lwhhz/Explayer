package com.asmusic.expressive.ui.audio

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 因果节拍钟：从逐帧 ODF（谱通量 z 分数）里在线估计 BPM 并锁定拍点相位，输出周期性 beat 事件。
 *
 * 结构（参考 Ellis 的节拍跟踪做法）：
 * 1. 环形缓冲保留最近约 8 s 的 ODF（按分析帧率等间隔采样，帧间隔由 [frameMs] 给出）。
 * 2. 约每 0.5 s 对最近一段窗口做归一化自相关（lag 覆盖 60–200 BPM），乘以以 118 BPM 为中心、
 *    σ≈0.9 octave 的对数高斯先验后取峰，抛物线插值得到亚帧 lag → 候选 BPM；对 160 BPM 以上 /
 *    70 BPM 以下的候选做半速 / 倍速消歧（优先 70–160）。
 * 3. 迟滞：未锁定时需连续 2 次候选一致（±3%）才锁定；锁定后候选偏离 > 3% 也需连续 2 次胜出
 *    才切换速度，避免间奏/过门把速度带跑。
 * 4. PLL：`phase += dt / period`；预测拍附近 ±[beatWindowMs] 的 ODF 峰相对预测拍边界的偏差 e
 *    用来微调 `phase -= kp·e/period`、`period += ki·e`；相位过零发 beat（强度取窗口内 ODF 峰），
 *    置信度取自相关峰显著度（0..1）。未锁定时置信度低于 [MIN_BEAT_CONFIDENCE] 不会锁定；已锁定后
 *    发拍门槛放宽到 [MIN_BEAT_CONFIDENCE_LOCKED]（滞回），弱段落不会直接空白；低于后者或持续静音
 *    才不发拍并在连续 [UNLOCK_AFTER_LOW_UPDATES] 次后解锁。
 *
 * 约束：运行在音频线程，构造时预分配全部缓冲，[process] 不分配临时对象；所有状态只在调用线程访问。
 * 该帧的节拍结果通过 [beatSeq] / [beatStrength] / [bpm] / [beatConfidence] 暴露，由
 * [SpectralFeatureExtractor] 填进 [SpectralFeatures]。
 */
class BeatClock(
    frameMs: Float = 1_000f / 86.13f,
) {
    private val frameMs: Double = frameMs.toDouble().coerceIn(4.0, 60.0)

    private val ringCapacity: Int = max(64, ceil(BUFFER_SECONDS * 1_000.0 / this.frameMs).toInt())

    private val ring = FloatArray(ringCapacity)

    /** 自相关窗口的临时副本（去均值后）；最大不超过环形缓冲容量。 */
    private val window = FloatArray(ringCapacity)

    /** 窗口平方的前缀和（长度 window + 1）。 */
    private val squarePrefix = DoubleArray(ringCapacity + 1)

    /** 各 lag 的归一化自相关值。 */
    private val correlation = DoubleArray(MAX_LAG_FRAMES)

    /** 各 lag 乘以先验后的加权分数。 */
    private val weighted = DoubleArray(MAX_LAG_FRAMES)

    private val windowFrames: Int = max(8, ceil(AUTOCORR_WINDOW_SECONDS * 1_000.0 / this.frameMs).toInt())

    private val minAutocorrFrames: Int = max(8, ceil(MIN_AUTOCORR_SECONDS * 1_000.0 / this.frameMs).toInt())

    private val autocorrIntervalFrames: Int = max(1, (AUTOCORR_INTERVAL_MS / this.frameMs).roundToInt())

    private val minLag: Int = max(1, floor((60_000.0 / BPM_MAX) / this.frameMs).toInt())

    private val maxLag: Int = min(MAX_LAG_FRAMES - 2, ceil((60_000.0 / BPM_MIN) / this.frameMs).toInt())

    private val silenceClearFrames: Int = max(1, (SILENCE_CLEAR_MS / this.frameMs).roundToInt())

    private val beatWindowFrames: Int = max(1, (BEAT_WINDOW_MS / this.frameMs).roundToInt())

    private var writeIndex = 0

    private var ringCount = 0

    /** 自上次清空环形缓冲以来写入的帧数（全局帧号 = frameCounter 减 1 是最后一帧）。 */
    private var frameCounter = 0L

    /** 第一帧的 streamMs；帧 i 的时间 = t0Ms + i · frameMs。 */
    private var t0Ms = Double.NaN

    private var lastTimeMs = Double.NaN

    private var framesSinceAutocorr = 0

    private var silentFrames = 0

    private var locked = false

    private var stableBpm = 0f

    private var phase = 0.0

    private var periodMs = 0.0

    private var pendingBpm = 0f

    private var pendingCount = 0

    private var contenderBpm = 0f

    private var contenderCount = 0

    private var windowActive = false

    private var windowBoundaryMs = 0.0

    /** 已锁定时连续低置信度更新的次数；单次抖弱不立刻丢锁，连续 [UNLOCK_AFTER_LOW_UPDATES] 次才解锁。 */
    private var lowConfidenceStreak = 0

    /** 最近一次 beat 的序号；每发一拍自增，并在后续帧保持到下一拍（reset 归零）。 */
    var beatSeq: Int = 0
        private set

    /** 最近一拍在拍点附近 ODF 峰映射出的强度（0.3..1），保持到下一拍。 */
    var beatStrength: Float = 0f
        private set

    /** 当前锁定 / 跟踪的 BPM；未锁定或低置信度时为 0。 */
    var bpm: Float = 0f
        private set

    /** 自相关峰显著度（0..1）；低置信度不会锁定，已锁定后低于 [MIN_BEAT_CONFIDENCE_LOCKED] 时停拍。 */
    var beatConfidence: Float = 0f
        private set

    /** 最近一拍估计的拍点时刻（streamMs，毫秒，已按相位过零插值）；未出过拍为 NaN。单测 / 调试用。 */
    internal var lastBeatTimeMs: Double = Double.NaN
        private set

    /** 是否已锁定速度与相位。 */
    internal val isLocked: Boolean
        get() = locked

    /** 清空全部状态（seek / 切歌 / 重置时调用），序号归零。 */
    fun reset() {
        writeIndex = 0
        ringCount = 0
        frameCounter = 0L
        t0Ms = Double.NaN
        lastTimeMs = Double.NaN
        framesSinceAutocorr = 0
        silentFrames = 0
        clearTempoState()
        beatSeq = 0
        beatStrength = 0f
        bpm = 0f
        beatConfidence = 0f
        lastBeatTimeMs = Double.NaN
    }

    /**
     * 处理一帧。
     *
     * @param timeMs 该帧的流内时间（毫秒，单调递增；窗口中心口径与 [SpectralFeatures.streamMs] 一致）
     * @param odf 非负的起音强度（[SpectralFeatureExtractor] 传入谱通量 z 分数，静音 / 暖机期为 0）
     * @param silent 是否为静音帧（持续静音会自动降置信并停止输出）
     */
    fun process(
        timeMs: Float,
        odf: Float,
        silent: Boolean = false,
    ) {
        val t = timeMs.toDouble()
        if (t.isNaN()) return
        if (lastTimeMs.isNaN()) {
            lastTimeMs = t
            t0Ms = t
        }
        val dt = t - lastTimeMs
        if (dt < -1.0 || dt > MAX_FRAME_GAP_MS) {
            // 时间轴不连续（异常跳变或上层忘记 reset）：清空节奏状态与缓冲，重新对时，不带着旧相位继续打拍。
            lastTimeMs = t
            clearTempoState()
            clearRing()
            bpm = 0f
            beatConfidence = 0f
            beatStrength = 0f
            return
        }
        lastTimeMs = t

        if (silent) {
            silentFrames++
        } else {
            silentFrames = 0
        }
        maybeFinishBeatWindow(t)
        if (locked) advancePhase(dt, t)

        if (silentFrames >= silenceClearFrames) {
            // 持续静音：降置信、解除锁定、清空 ODF 缓冲，停拍。
            beatConfidence = 0f
            clearTempoState()
            bpm = 0f
            beatStrength = 0f
            clearRing()
            return
        }

        if (ringCount == 0 && frameCounter == 0L) {
            frameCountStart(t)
        }
        appendOdf(max(0f, odf))
        framesSinceAutocorr++
        if (framesSinceAutocorr >= autocorrIntervalFrames && ringCount >= minAutocorrFrames) {
            framesSinceAutocorr = 0
            updateTempo(t)
        }
        maybeFinishBeatWindow(t)
    }

    private fun clearTempoState() {
        locked = false
        stableBpm = 0f
        phase = 0.0
        periodMs = 0.0
        pendingBpm = 0f
        pendingCount = 0
        contenderBpm = 0f
        contenderCount = 0
        windowActive = false
        windowBoundaryMs = 0.0
        lowConfidenceStreak = 0
    }

    private fun clearRing() {
        writeIndex = 0
        ringCount = 0
        frameCounter = 0L
        t0Ms = Double.NaN
        framesSinceAutocorr = 0
    }

    private fun frameCountStart(nowMs: Double) {
        t0Ms = nowMs
        framesSinceAutocorr = 0
    }

    private fun appendOdf(value: Float) {
        ring[writeIndex] = value
        writeIndex++
        if (writeIndex == ringCapacity) writeIndex = 0
        if (ringCount < ringCapacity) ringCount++
        frameCounter++
    }

    private fun advancePhase(
        dt: Double,
        nowMs: Double,
    ) {
        if (periodMs <= 0.0) return
        phase += dt / periodMs
        if (phase < 1.0) return
        val overshoot = phase - 1.0
        val boundaryMs = nowMs - overshoot * periodMs
        phase -= 1.0
        if (phase >= 1.0) phase -= floor(phase)
        if (beatConfidence >= MIN_BEAT_CONFIDENCE_LOCKED && silentFrames == 0) {
            findPeak(boundaryMs - BEAT_WINDOW_MS, nowMs)
            beatSeq++
            lastBeatTimeMs = boundaryMs
            beatStrength = (peakValue / BEAT_STRENGTH_REF).coerceIn(MIN_BEAT_STRENGTH, 1f)
        }
        windowActive = true
        windowBoundaryMs = boundaryMs
    }

    private fun maybeFinishBeatWindow(nowMs: Double) {
        if (!windowActive) return
        if (nowMs < windowBoundaryMs + BEAT_WINDOW_MS) return
        windowActive = false
        if (!locked || periodMs <= 0.0) return
        val startMs = windowBoundaryMs - BEAT_WINDOW_MS
        val endMs = windowBoundaryMs + BEAT_WINDOW_MS
        findPeak(startMs, endMs)
        if (peakValue < MIN_CORRECTION_ODF) return
        val errorMs = (peakTimeMs - windowBoundaryMs).coerceIn(-BEAT_WINDOW_MS, BEAT_WINDOW_MS)
        phase -= PLL_KP * (errorMs / periodMs)
        periodMs += PLL_KI * errorMs
        val basePeriod = 60_000.0 / stableBpm
        val minPeriod = basePeriod * (1.0 - MAX_PLL_PERIOD_DEV)
        val maxPeriod = basePeriod * (1.0 + MAX_PLL_PERIOD_DEV)
        periodMs = periodMs.coerceIn(minPeriod, maxPeriod)
        phase -= floor(phase)
    }

    // region 自相关测速

    private fun updateTempo(nowMs: Double) {
        val n = min(ringCount, windowFrames)
        if (n < minAutocorrFrames || n <= 4) return
        val firstFrame = frameCounter - n
        var mean = 0.0
        for (i in 0 until n) {
            val v = ring[((firstFrame + i) % ringCapacity).toInt()]
            window[i] = v
            mean += v
        }
        mean /= n
        var sumSq = 0.0
        squarePrefix[0] = 0.0
        for (i in 0 until n) {
            val d = window[i] - mean
            window[i] = d.toFloat()
            sumSq += d * d
            squarePrefix[i + 1] = sumSq
        }
        if (sumSq < MIN_WINDOW_VARIANCE * n) {
            // 窗口内几乎没有变化（静音 / 稳态底噪）：没有可跟踪的节拍。
            beatConfidence = 0f
            clearTempoState()
            bpm = 0f
            return
        }
        val lastLag = min(maxLag, n - 3)
        if (lastLag < minLag) return
        var bestLag = minLag
        var bestScore = Double.NEGATIVE_INFINITY
        for (k in minLag..lastLag) {
            val r = normalisedAutocorrelation(k, n)
            correlation[k] = r
            val score = r * tempoPrior(k)
            weighted[k] = score
            if (score > bestScore) {
                bestScore = score
                bestLag = k
            }
        }
        if (bestScore <= 0.0) {
            beatConfidence = 0f
            clearTempoState()
            bpm = 0f
            return
        }
        var refinedLag = bestLag.toDouble()
        if (bestLag > minLag && bestLag < lastLag) {
            val left = weighted[bestLag - 1]
            val centre = weighted[bestLag]
            val right = weighted[bestLag + 1]
            val denom = left - 2.0 * centre + right
            if (denom < -1e-12) {
                val delta = (0.5 * (left - right) / denom).coerceIn(-0.5, 0.5)
                refinedLag += delta
            }
        }
        var rawPeak = correlation[bestLag]
        var candidateBpm = 60_000.0 / (refinedLag * frameMs)

        // 半 / 倍速消歧：优先 70–160 BPM。候选超过 160 时，若半速 lag 相关性也足够强则改选半速；
        // 候选的两倍仍落在 160 以内且半周期 lag 本身有足够相关性（例如 150 BPM 互拍因帧量化
        // 在 2 拍 lag 上自相关更强而被误判成 75）则改选倍速。
        if (candidateBpm > PREFERRED_MAX_BPM && candidateBpm / 2.0 >= PREFERRED_MIN_BPM) {
            val halfLag = refinedLag * 2.0
            val halfCorr = interpolatedCorrelation(halfLag, lastLag)
            if (halfCorr >= HALF_DOUBLE_RATIO * rawPeak) {
                refinedLag = halfLag
                rawPeak = halfCorr
                candidateBpm = 60_000.0 / (refinedLag * frameMs)
            }
        } else if (candidateBpm * 2.0 in PREFERRED_MIN_BPM..PREFERRED_MAX_BPM) {
            val doubleLag = refinedLag / 2.0
            val doubleCorr = interpolatedCorrelation(doubleLag, lastLag)
            if (doubleCorr >= HALF_LAG_DOUBLE_RATIO * rawPeak) {
                refinedLag = doubleLag
                rawPeak = doubleCorr
                candidateBpm = 60_000.0 / (refinedLag * frameMs)
            }
        }
        val candidate = candidateBpm.toFloat()
        val confidence = rawPeak.coerceIn(0.0, 1.0).toFloat()
        val support = gridSupport(firstFrame, refinedLag)
        val supportBad = support < MIN_LOCK_SUPPORT
        val outOfRange = candidate !in BPM_MIN..BPM_MAX
        // 网格支持门只用于「未锁定 → 锁定」的准入门槛（防止稀疏随机脉冲偶发假锁）；已锁定后不再用
        // support 否决，否则歌曲里一个强镲片把相对阈值抬高、只剩 3 个显著峰会误判为弱段而停拍。
        val weak =
            outOfRange ||
                confidence < MIN_BEAT_CONFIDENCE_LOCKED ||
                (!locked && (supportBad || confidence < MIN_BEAT_CONFIDENCE))
        if (weak) {
            beatConfidence =
                if (outOfRange || (!locked && supportBad)) {
                    0f
                } else {
                    confidence.coerceIn(0f, 1f)
                }
            if (locked) {
                // 已锁定后偶发的低置信度窗口（过门、弱段、切分）先进入宽限：相位与周期继续跑，
                // 置信度如实报低；连续多次仍低才真正解锁。
                lowConfidenceStreak++
                bpm = 0f
                if (lowConfidenceStreak >= UNLOCK_AFTER_LOW_UPDATES) {
                    clearTempoState()
                    beatConfidence = 0f
                }
            } else {
                pendingCount = 0
                contenderCount = 0
                bpm = 0f
            }
            return
        }
        lowConfidenceStreak = 0
        beatConfidence = confidence
        if (!locked) {
            if (pendingCount > 0 && abs(candidate - pendingBpm) <= SWITCH_TOLERANCE * pendingBpm) {
                pendingCount++
                pendingBpm += (candidate - pendingBpm) / pendingCount
            } else {
                pendingBpm = candidate
                pendingCount = 1
            }
            if (pendingCount >= LOCK_AGREEMENTS) lock(pendingBpm, nowMs)
            return
        }
        val diff = abs(candidate - stableBpm) / stableBpm
        if (diff <= SWITCH_TOLERANCE) {
            contenderCount = 0
            stableBpm += SMOOTHING * (candidate - stableBpm)
            bpm = stableBpm
            val basePeriod = 60_000.0 / stableBpm
            periodMs = periodMs.coerceIn(basePeriod * (1.0 - MAX_PLL_PERIOD_DEV), basePeriod * (1.0 + MAX_PLL_PERIOD_DEV))
            return
        }
        if (contenderCount > 0 && abs(candidate - contenderBpm) <= SWITCH_TOLERANCE * contenderBpm) {
            contenderCount++
        } else {
            contenderBpm = candidate
            contenderCount = 1
        }
        if (contenderCount >= LOCK_AGREEMENTS) {
            stableBpm = candidate
            bpm = stableBpm
            periodMs = 60_000.0 / stableBpm
            contenderCount = 0
        }
    }

    private fun lock(
        candidate: Float,
        nowMs: Double,
    ) {
        stableBpm = candidate
        bpm = candidate
        periodMs = 60_000.0 / candidate
        pendingCount = 0
        contenderCount = 0
        locked = true
        phase = initialPhase(nowMs, periodMs)
    }

    /** 窗口内局部 ODF 峰（帧号）的临时数组。 */
    private val peakFrames = LongArray(ringCapacity)

    /**
     * 候选周期 [periodFrames] 的网格支持度：窗口内显著的 ODF 局部峰里，最多有多少个落在同一条
     * 「周期网格」的 ±[SUPPORT_TOLERANCE_FRAMES] 内。稀疏随机脉冲/偶发两个强音碰巧同 lag 时自相关
     * 也会很高，但凑不出 4 个同相位的峰；真实节拍（≥90 BPM 时 4 s 窗口内有 6 拍以上）轻松满足。
     */
    private fun gridSupport(
        firstFrame: Long,
        periodFrames: Double,
    ): Int {
        if (periodFrames < 2.0) return 0
        val oldest = frameCounter - ringCount
        var maxOdf = 0f
        val startFrame = max(oldest, firstFrame)
        for (i in startFrame until frameCounter) {
            val v = ring[(i % ringCapacity).toInt()]
            if (v > maxOdf) maxOdf = v
        }
        val threshold = max(PEAK_MIN_ODF, PEAK_RELATIVE_THRESHOLD * maxOdf)
        var peakCount = 0
        for (i in startFrame until frameCounter) {
            val slot = (i % ringCapacity).toInt()
            val v = ring[slot]
            if (v < threshold) continue
            val prev = if (i > startFrame) ring[((i - 1) % ringCapacity).toInt()] else -1f
            val next = if (i + 1 < frameCounter) ring[((i + 1) % ringCapacity).toInt()] else -1f
            if (v >= prev && v >= next && peakCount < peakFrames.size) peakFrames[peakCount++] = i
        }
        if (peakCount < MIN_LOCK_SUPPORT) return peakCount
        var best = 0
        for (a in 0 until peakCount) {
            val phaseA = peakFrames[a].toDouble() % periodFrames
            var count = 0
            for (b in 0 until peakCount) {
                val phaseB = peakFrames[b].toDouble() % periodFrames
                val d = abs(phaseA - phaseB)
                val circular = min(d, periodFrames - d)
                if (circular <= SUPPORT_TOLERANCE_FRAMES) count++
            }
            if (count > best) best = count
        }
        return best
    }

    /** 用最近一个周期里最强的 ODF 峰对齐初始相位（0 = 拍点），让锁定时第一拍就落在真实拍点上。 */
    private fun initialPhase(
        nowMs: Double,
        period: Double,
    ): Double {
        findPeak(nowMs - period, nowMs)
        if (peakValue <= 0f) return 0.5
        val elapsed = (nowMs - peakTimeMs).coerceIn(0.0, period * 0.999)
        return elapsed / period
    }

    private fun normalisedAutocorrelation(
        lag: Int,
        n: Int,
    ): Double {
        var numerator = 0.0
        val last = n - lag
        for (i in 0 until last) {
            numerator += window[i].toDouble() * window[i + lag]
        }
        val leftSq = squarePrefix[last]
        val rightSq = squarePrefix[n] - squarePrefix[lag]
        val denom = sqrt(leftSq * rightSq)
        if (denom <= 1e-12) return 0.0
        return (numerator / denom).coerceIn(-1.0, 1.0)
    }

    private fun interpolatedCorrelation(
        lag: Double,
        lastLag: Int,
    ): Double {
        val lower = floor(lag).toInt()
        if (lower < minLag || lower + 1 > lastLag) return 0.0
        val fraction = lag - lower
        return correlation[lower] * (1.0 - fraction) + correlation[lower + 1] * fraction
    }

    private fun tempoPrior(lag: Int): Double {
        val bpm = 60_000.0 / (lag * frameMs)
        val octaves = ln(bpm / PRIOR_CENTER_BPM) / LN2
        val z = octaves / PRIOR_SIGMA_OCTAVES
        return exp(-0.5 * z * z)
    }

    // endregion

    // region ODF 峰查询

    /** 最近一次 [findPeak] 的结果：区间内的最大 ODF 值及其帧时间（不分配对象）。 */
    private var peakValue = 0f

    private var peakTimeMs = 0.0

    /** 在 [startMs, endMs] 内查最大 ODF 及其帧时间；结果写入 [peakValue] / [peakTimeMs]。 */
    private fun findPeak(
        startMs: Double,
        endMs: Double,
    ) {
        peakValue = 0f
        peakTimeMs = startMs
        if (ringCount <= 0 || t0Ms.isNaN()) return
        val oldest = frameCounter - ringCount
        val lastFrame = frameCounter - 1
        val rawStart = ceil((startMs - t0Ms) / frameMs).toLong()
        val rawEnd = floor((endMs - t0Ms) / frameMs).toLong()
        val from = max(oldest, rawStart).coerceAtMost(lastFrame + 1)
        val to = min(lastFrame, rawEnd)
        if (from > to) return
        var bestFrame = from
        var bestValue = ring[(from % ringCapacity).toInt()]
        for (i in from + 1..to) {
            val v = ring[(i % ringCapacity).toInt()]
            if (v > bestValue) {
                bestValue = v
                bestFrame = i
            }
        }
        peakValue = bestValue.coerceAtLeast(0f)
        peakTimeMs = t0Ms + bestFrame * frameMs
    }

    // endregion

    private companion object {
        const val BUFFER_SECONDS = 8.0
        const val AUTOCORR_WINDOW_SECONDS = 4.0
        const val MIN_AUTOCORR_SECONDS = 1.5
        const val AUTOCORR_INTERVAL_MS = 500.0
        const val BPM_MIN = 60f
        const val BPM_MAX = 200f
        const val PREFERRED_MIN_BPM = 70.0
        const val PREFERRED_MAX_BPM = 160.0
        const val PRIOR_CENTER_BPM = 118.0
        const val PRIOR_SIGMA_OCTAVES = 0.9
        const val LN2 = 0.6931471805599453

        /** 半 / 倍速消歧时，替代 lag 的相关性至少达到原峰该比例才改选。 */
        const val HALF_DOUBLE_RATIO = 0.7

        /** 候选速度翻倍仍在 70–160 内时，半周期 lag 相关性至少达到原峰该比例才翻倍。 */
        const val HALF_LAG_DOUBLE_RATIO = 0.35

        /** 同一速度判定的相对容差（3%）：候选在此范围内视为同一速度，超出则进入切换迟滞。 */
        const val SWITCH_TOLERANCE = 0.03f
        const val LOCK_AGREEMENTS = 2
        const val SMOOTHING = 0.3f
        const val MIN_WINDOW_VARIANCE = 1e-4
        const val MAX_LAG_FRAMES = 256
        const val MIN_BEAT_CONFIDENCE = 0.3f

        /** 已锁定后的发拍置信度下限（滞回）：歌曲弱段落置信度会短暂落到 0.2–0.3，仍按节拍钟继续打拍。 */
        const val MIN_BEAT_CONFIDENCE_LOCKED = 0.2f

        /** 锁定时连续多少次低置信度更新（约 0.5 s 一次）才解锁。 */
        const val UNLOCK_AFTER_LOW_UPDATES = 3

        /** 「未锁定 → 锁定」准入时要求窗口内至少这么多个显著 ODF 峰同相位落在候选周期网格上。 */
        const val MIN_LOCK_SUPPORT = 4
        const val PEAK_MIN_ODF = 0.6f
        const val PEAK_RELATIVE_THRESHOLD = 0.35f
        const val SUPPORT_TOLERANCE_FRAMES = 1.5

        const val BEAT_WINDOW_MS = 70.0
        const val PLL_KP = 0.25
        const val PLL_KI = 0.04
        const val MAX_PLL_PERIOD_DEV = 0.08
        const val MIN_CORRECTION_ODF = 0.5f
        const val BEAT_STRENGTH_REF = 6f
        const val MIN_BEAT_STRENGTH = 0.3f

        const val SILENCE_CLEAR_MS = 1_200.0
        const val MAX_FRAME_GAP_MS = 250.0
    }
}
