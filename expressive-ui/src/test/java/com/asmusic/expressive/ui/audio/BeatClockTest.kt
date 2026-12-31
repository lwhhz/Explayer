package com.asmusic.expressive.ui.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

class BeatClockTest {
    private val frameMs = 1_000f / 86.13f

    private class Recorder(
        val clock: BeatClock,
        val frameMs: Float,
    ) {
        var timeMs = 0f
        private var lastBeatSeq = 0
        val beats = ArrayList<Double>()
        var lockedAtMs = -1f
        var lockedBpm = 0f

        fun feed(
            odf: Float,
            silent: Boolean = false,
        ) {
            clock.process(timeMs, odf, silent)
            if (clock.isLocked && lockedAtMs < 0f) {
                lockedAtMs = timeMs
                lockedBpm = clock.bpm
            }
            if (clock.beatSeq != lastBeatSeq) {
                lastBeatSeq = clock.beatSeq
                beats += clock.lastBeatTimeMs
            }
            timeMs += frameMs
        }

        fun feed(odf: FloatArray) {
            for (v in odf) feed(v)
        }
    }

    /** 把拍点时刻（毫秒）渲染成 ODF：主峰 + 下一帧 0.35 倍拖尾，每拍随机强度 0.65..1，底噪 0..noiseScale。 */
    private fun renderBeats(
        beatTimesMs: List<Double>,
        durationMs: Int,
        seed: Int,
        noiseScale: Float = 0.5f,
        impulseScale: Float = 7f,
    ): FloatArray {
        val random = Random(seed)
        val frames = (durationMs / frameMs).toInt() + 1
        val out = FloatArray(frames) { random.nextFloat() * noiseScale }
        for (beat in beatTimesMs) {
            val index = (beat / frameMs).roundToInt()
            if (index < 0 || index >= frames) continue
            val impulse = (0.65f + 0.35f * random.nextFloat()) * impulseScale
            out[index] += impulse
            if (index + 1 < frames) out[index + 1] += impulse * 0.35f
        }
        return out
    }

    private fun clickTimes(
        durationMs: Int,
        bpm: Float,
        startMs: Double = 600.0,
    ): List<Double> {
        val period = 60_000.0 / bpm
        val times = ArrayList<Double>()
        var t = startMs
        while (t < durationMs - 50) {
            times += t
            t += period
        }
        return times
    }

    @Test
    fun locksToTempoAndPhaseFor90_120_150Bpm() {
        for ((case, bpm) in floatArrayOf(90f, 120f, 150f).withIndex()) {
            val clicks = clickTimes(12_000, bpm)
            val odf = renderBeats(clicks, 12_000, seed = 100 + case)
            val rec = Recorder(BeatClock(frameMs), frameMs)
            rec.feed(odf)
            val clock = rec.clock
            assertTrue("bpm $bpm should lock within 3–5 s, locked at ${rec.lockedAtMs}", rec.lockedAtMs in 1_000f..5_000f)
            assertTrue(
                "bpm $bpm locked to ${clock.bpm} (locked candidate ${rec.lockedBpm})",
                abs(clock.bpm - bpm) <= 1f,
            )
            assertTrue("bpm $bpm should stay locked at the end", clock.isLocked)
            assertTrue("bpm $bpm confidence ${clock.beatConfidence}", clock.beatConfidence >= 0.3f)

            val period = 60_000.0 / bpm
            val origin = clicks.first()
            val evaluated = rec.beats.filter { it >= 6_000.0 && it <= 11_500.0 }
            assertTrue("bpm $bpm expected beats after lock, got ${rec.beats.size}", evaluated.size >= 7)
            val errors =
                evaluated.map { beat ->
                    val k = ((beat - origin) / period).roundToInt()
                    beat - (origin + k * period)
                }
            val meanAbs = errors.map { abs(it) }.average()
            assertTrue("bpm $bpm beat phase mean error $meanAbs ms (errors=$errors)", meanAbs < 30.0)

            val intervals = evaluated.zipWithNext { a, b -> b - a }
            assertEquals("bpm $bpm mean beat interval", period, intervals.average(), 20.0)
        }
    }

    @Test
    fun silenceWhiteNoiseAndAperiodicContentStayQuietWithoutBeats() {
        val silence = Recorder(BeatClock(frameMs), frameMs)
        repeat(700) { silence.feed(0f, silent = true) }
        assertEquals(0, silence.clock.beatSeq)
        assertFalse(silence.clock.isLocked)
        assertEquals(0f, silence.clock.beatConfidence, 0f)
        assertEquals(0f, silence.clock.bpm, 0f)

        // 均匀白噪：平坦功率谱在 lag 上没有峰，置信度低且不出拍。
        for (seed in 1..6) {
            val random = Random(seed)
            val noise = FloatArray(900) { random.nextFloat() * 3f }
            val rec = Recorder(BeatClock(frameMs), frameMs)
            rec.feed(noise)
            assertEquals("noise seed $seed must not emit beats", 0, rec.clock.beatSeq)
            assertTrue("noise seed $seed confidence ${rec.clock.beatConfidence}", rec.clock.beatConfidence < 0.3f)
        }

        // 无拍内容：稀疏无规律脉冲。
        val random = Random(77)
        val sparse = FloatArray(900) { if (random.nextFloat() < 0.04f) 1f + 4f * random.nextFloat() else 0.2f * random.nextFloat() }
        val sparseRecorder = Recorder(BeatClock(frameMs), frameMs)
        sparseRecorder.feed(sparse)
        assertEquals(0, sparseRecorder.clock.beatSeq)
        assertTrue(sparseRecorder.clock.beatConfidence < 0.3f)

        // 恒定 ODF（稳态能量，无起伏）：方差为零，置信度为 0。
        val constant = Recorder(BeatClock(frameMs), frameMs)
        repeat(700) { constant.feed(2f) }
        assertEquals(0, constant.clock.beatSeq)
        assertEquals(0f, constant.clock.beatConfidence, 0f)
    }

    @Test
    fun sustainedSilenceDropsConfidenceAndStopsBeatsThenRelocks() {
        val clock = BeatClock(frameMs)
        val rec = Recorder(clock, frameMs)
        rec.feed(renderBeats(clickTimes(8_000, 120f), 8_000, seed = 5))
        assertTrue(clock.isLocked)
        assertTrue(clock.beatSeq >= 4)
        val beatsBeforeSilence = clock.beatSeq
        val beatsRecorded = rec.beats.size

        repeat((4_000 / frameMs).toInt()) { rec.feed(0f, silent = true) }
        assertEquals("silence must not emit new beats", beatsBeforeSilence, clock.beatSeq)
        assertEquals(beatsRecorded, rec.beats.size)
        assertEquals(0f, clock.beatConfidence, 0f)
        assertEquals(0f, clock.bpm, 0f)
        assertFalse(clock.isLocked)

        rec.feed(renderBeats(clickTimes(10_000, 120f, startMs = 400.0), 10_000, seed = 6))
        assertTrue("music after silence should relock", clock.isLocked)
        assertEquals(120f, clock.bpm, 1f)
        assertTrue(clock.beatSeq > beatsBeforeSilence + 3)
    }

    @Test
    fun loudTransientDoesNotBreakLockedBeats() {
        // 已锁定后出现一个远高于常规拍点的强瞬态（如重镲/爆炸音效）：相对阈值被抬高使网格支持度骤降，
        // 但不能把已锁定的节拍钟判成弱段而停拍（网格支持门只用于锁定准入）。
        val durationMs = 13_000
        val clicks = clickTimes(durationMs, 120f)
        val odf = renderBeats(clicks, durationMs, seed = 41)
        val transientIndex = (7_200.0 / frameMs).roundToInt()
        odf[transientIndex] += 17f
        val clock = BeatClock(frameMs)
        val rec = Recorder(clock, frameMs)
        rec.feed(odf)
        assertTrue("should stay locked through loud transient", clock.isLocked)
        val evaluated = rec.beats.filter { it >= 6_000.0 && it <= 12_500.0 }
        assertTrue(
            "expected continuous beats, got ${evaluated.size}: $evaluated locked=${clock.isLocked} " +
                "bpm=${clock.bpm} conf=${clock.beatConfidence} seq=${clock.beatSeq}",
            evaluated.size >= 12,
        )
        val intervals = evaluated.zipWithNext { a, b -> b - a }
        val period = 60_000.0 / 120f
        assertTrue(
            "beats must not drop out after transient, intervals=$intervals",
            intervals.all { abs(it - period) <= 100.0 },
        )
    }

    @Test
    fun followsGradualTempoChangeWithinTwoSeconds() {
        val fromBpm = 120f
        val toBpm = 126f
        val rampStartMs = 6_000.0
        val rampDurationMs = 2_000.0
        val durationMs = 16_000
        val beatTimes = ArrayList<Double>()
        var t = 600.0
        val steadyPeriod = 60_000.0 / fromBpm
        while (t < rampStartMs) {
            beatTimes += t
            t += steadyPeriod
        }
        // 2 s 内从 120 线性渐变到 126：按瞬时 BPM 积分相位出拍。
        var phase = 0.0
        var time = rampStartMs
        while (time < rampStartMs + rampDurationMs) {
            val bpm = fromBpm + (toBpm - fromBpm) * ((time - rampStartMs) / rampDurationMs).toFloat()
            phase += bpm / 60_000.0
            if (phase >= 1.0) {
                phase -= 1.0
                beatTimes += time
            }
            time += 1.0
        }
        val newPeriod = 60_000.0 / toBpm
        var tail = rampStartMs + rampDurationMs + (1.0 - phase) * newPeriod
        while (tail < durationMs - 50) {
            beatTimes += tail
            tail += newPeriod
        }
        val clock = BeatClock(frameMs)
        val rec = Recorder(clock, frameMs)
        val odf = renderBeats(beatTimes, durationMs, seed = 21)
        val rampEndMs = rampStartMs + rampDurationMs
        var bpmTwoSecondsAfterRamp = 0f
        for (v in odf) {
            rec.feed(v)
            if (rec.timeMs >= rampEndMs + 2_000.0 && bpmTwoSecondsAfterRamp == 0f) {
                bpmTwoSecondsAfterRamp = clock.bpm
            }
        }
        assertTrue(
            "BPM 2 s after ramp end should be within 1 of 126, was $bpmTwoSecondsAfterRamp",
            abs(bpmTwoSecondsAfterRamp - toBpm) <= 1f,
        )
        assertTrue("final BPM should stay at 126, was ${clock.bpm}", abs(clock.bpm - toBpm) <= 1f)
        assertTrue(clock.isLocked)
    }
}
