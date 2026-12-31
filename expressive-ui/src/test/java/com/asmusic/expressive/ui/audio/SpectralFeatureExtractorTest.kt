package com.asmusic.expressive.ui.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

class SpectralFeatureExtractorTest {
    private fun collect(
        sampleRate: Int,
        samples: FloatArray,
    ): List<SpectralFeatures> {
        val frames = ArrayList<SpectralFeatures>()
        val extractor = SpectralFeatureExtractor(sampleRate) { frames += it }
        for (sample in samples) extractor.push(sample)
        return frames
    }

    private fun steadyTone(
        sampleRate: Int,
        seconds: Float,
        amplitude: Float,
    ): FloatArray {
        val count = (sampleRate * seconds).toInt()
        return FloatArray(count) { i ->
            val t = i.toFloat() / sampleRate
            amplitude *
                (
                    0.5f * sin(2f * PI.toFloat() * 80f * t) +
                        0.35f * sin(2f * PI.toFloat() * 440f * t) +
                        0.15f * sin(2f * PI.toFloat() * 3_000f * t)
                )
        }
    }

    /** 220 Hz 稳态铺底 + 每拍一个 75 Hz 衰减底鼓脉冲（低频主导），可选很小的 4 kHz 敲击。 */
    private fun clickTrack(
        sampleRate: Int,
        seconds: Float,
        bpm: Float,
        masterGain: Float,
        startMs: Float = 500f,
    ): FloatArray {
        val count = (sampleRate * seconds).toInt()
        val out =
            FloatArray(count) { i ->
                val t = i.toFloat() / sampleRate
                masterGain * (0.07f * sin(2f * PI.toFloat() * 220f * t) + 0.02f * sin(2f * PI.toFloat() * 2_000f * t))
            }
        val period = 60f / bpm
        var beat = startMs / 1000f
        while (beat < seconds - 0.1f) {
            val start = (beat * sampleRate).toInt()
            val length = (0.06f * sampleRate).toInt()
            for (j in 0 until length) {
                val index = start + j
                if (index >= count) break
                val t = j.toFloat() / sampleRate
                val env = exp(-t / 0.018f)
                val kick = env * 0.55f * sin(2f * PI.toFloat() * 75f * t)
                val tick = env * 0.06f * sin(2f * PI.toFloat() * 4_000f * t)
                out[index] += masterGain * (kick + tick)
            }
            beat += period
        }
        for (i in out.indices) out[i] = out[i].coerceIn(-1f, 1f)
        return out
    }

    private fun newOnsets(frames: List<SpectralFeatures>): List<SpectralFeatures> {
        val events = ArrayList<SpectralFeatures>()
        var seenSeq = 0
        for (frame in frames) {
            if (frame.onsetSeq != seenSeq) {
                seenSeq = frame.onsetSeq
                events += frame
            }
        }
        return events
    }

    @Test
    fun steadyLoudSignalSettlesNearCentreAndNeverPinsAtOne() {
        val sampleRate = 44_100
        val frames = collect(sampleRate, steadyTone(sampleRate, 8f, amplitude = 0.8f))
        assertTrue(frames.size > 600)

        val settled = frames.drop(120)
        val averageLevel = settled.map { it.level }.average()
        assertTrue("AGC should centre steady loud music near 0.7, was $averageLevel", averageLevel in 0.6..0.8)
        assertTrue("level must keep headroom instead of pinning at 1.0", settled.maxOf { it.level } < 0.95f)
        assertTrue("bass keeps headroom instead of pinning at 1.0", settled.maxOf { it.bass } < 0.95f)
        assertTrue("steady loud music must not emit onsets", frames.none { it.onsetSeq > 0 })
        assertTrue(frames.last().flux < 1f)
    }

    @Test
    fun clickTrainEmitsOnsetsAtBeatTimesOnQuietAndLoudMasters() {
        val sampleRate = 44_100
        for (gain in floatArrayOf(0.15f, 1f)) {
            val frames = collect(sampleRate, clickTrack(sampleRate, 8f, bpm = 120f, masterGain = gain))
            val events = newOnsets(frames)
            // 0.5 s 的起音落在约 0.6 s 的统计暖机期内被跳过；之后 1.0 s 到 7.5 s 的 14 拍都应触发。
            val expectedMs = (1..14).map { 500f + it * 500f }
            assertEquals("gain $gain: expected 14 beats after warmup, got ${events.size}", expectedMs.size, events.size)
            for (index in events.indices) {
                val error = events[index].streamMs - expectedMs[index]
                assertTrue(
                    "gain $gain beat $index landed at ${events[index].streamMs}ms, expected ${expectedMs[index]}ms",
                    error in -15f..50f,
                )
                assertTrue("gain $gain onset strength out of range: ${events[index].onset}", events[index].onset in 0.3f..1f)
                assertEquals("kick should be tagged as the low band", 0, events[index].onsetBand)
            }
            for (frame in frames) {
                assertTrue("flux score stays bounded: ${frame.flux}", frame.flux in 0f..8f)
                assertTrue(frame.level in 0f..1f)
            }
        }
    }

    @Test
    fun silenceStaysZeroAndStationaryNoiseDoesNotSpawnOnsets() {
        val sampleRate = 44_100
        val silenceFrames = collect(sampleRate, FloatArray(sampleRate * 2))
        assertTrue(silenceFrames.isNotEmpty())
        assertTrue(silenceFrames.all { it.silent && it.level == 0f && it.bass == 0f && it.onsetSeq == 0 })

        val random = Random(1234)
        val noise = FloatArray(sampleRate * 8) { (random.nextFloat() * 2f - 1f) * 0.08f }
        val noiseFrames = collect(sampleRate, noise)
        val events = newOnsets(noiseFrames)
        assertTrue("stationary noise should not produce musical onsets, got ${events.size}", events.size <= 2)
        // 稳态噪声同样被 AGC 归一到中位附近，而不是贴底或贴顶。
        val settled = noiseFrames.drop(160)
        val averageLevel = settled.map { it.level }.average()
        assertTrue("AGC should centre steady noise near 0.7, was $averageLevel", averageLevel in 0.55..0.85)
    }

    @Test
    fun loudnessStepAdaptsWithinTwoSeconds() {
        val sampleRate = 44_100
        val quiet = steadyTone(sampleRate, 4f, amplitude = 0.08f)
        val loud = steadyTone(sampleRate, 5f, amplitude = 0.5f)
        val frames = collect(sampleRate, quiet + loud)

        val transitionMs = 4_000f
        val rightAfter = frames.first { it.streamMs > transitionMs }
        assertTrue("a +16 dB step should briefly saturate before AGC adapts, was ${rightAfter.level}", rightAfter.level > 0.95f)

        val twoSecondsAfter = frames.last { it.streamMs <= transitionMs + 2_000f }
        assertTrue("AGC should recover within 2 s, was ${twoSecondsAfter.level}", twoSecondsAfter.level < 0.9f)

        val settled = frames.filter { it.streamMs > transitionMs + 3_500f }
        val averageLevel = settled.map { it.level }.average()
        assertTrue("AGC should settle near 0.7 again, was $averageLevel", averageLevel in 0.62..0.8)
    }

    @Test
    fun clickTrainLocksBeatClockAndPublishesBeatFields() {
        val sampleRate = 44_100
        val frames = collect(sampleRate, clickTrack(sampleRate, 12f, bpm = 120f, masterGain = 1f))
        val last = frames.last()
        assertTrue("click track should lock near 120 BPM, was ${last.bpm}", last.bpm in 118.5f..121.5f)
        assertTrue("beat confidence should be musical, was ${last.beatConfidence}", last.beatConfidence >= 0.3f)

        val beatEvents = ArrayList<SpectralFeatures>()
        var seenSeq = 0
        for (frame in frames) {
            if (frame.beatSeq != seenSeq) {
                seenSeq = frame.beatSeq
                beatEvents += frame
            }
        }
        assertTrue("expected tracked beats after lock, got ${beatEvents.size}", beatEvents.size >= 8)
        val settled = beatEvents.filter { it.streamMs > 6_000f }
        assertTrue("expected steady beats in the second half, got ${settled.size}", settled.size >= 6)
        for (event in settled) {
            assertTrue("beat strength out of range: ${event.beatStrength}", event.beatStrength in 0.3f..1f)
            val nearest = 500f + ((event.streamMs - 500f) / 500f).roundToInt() * 500f
            val error = event.streamMs - nearest
            assertTrue("beat at ${event.streamMs}ms should sit near the 500 ms grid, off by $error ms", error in -45f..45f)
        }
        val intervals = settled.zipWithNext { a, b -> b.streamMs - a.streamMs }
        assertEquals("mean beat interval", 500f, intervals.average().toFloat(), 25f)
    }

    @Test
    fun frameCadenceFollowsSampleRate() {
        for (sampleRate in intArrayOf(44_100, 48_000, 96_000)) {
            val frames = collect(sampleRate, steadyTone(sampleRate, 2f, amplitude = 0.3f))
            val fps = frames.size / 2f
            assertTrue("sampleRate $sampleRate produced $fps frames/s", fps in 82f..98f)
            assertTrue("streamMs should advance with the window centre", frames.last().streamMs > 1_900f)
        }
    }
}
