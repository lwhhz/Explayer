package com.asmusic.expressive.ui.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RhythmGridClockTest {
    private fun grid(
        bpm: Float = 120f,
        times: List<Float> = listOf(500f, 1_000f, 1_500f, 2_000f),
        confidence: Float = 0.8f,
    ): RhythmGrid = RhythmGrid(bpm = bpm, beatTimesMs = times, confidence = confidence, durationMs = 4_000L)

    @Test
    fun normalPlaybackFiresOncePerCrossedBeat() {
        val clock = RhythmGridClock()
        clock.attach(grid(), positionMs = 0L)
        assertTrue(clock.isActive)
        assertEquals(120f, clock.bpm, 0.001f)
        assertEquals(0.8f, clock.beatConfidence, 0.001f)
        // attach 只前进序号用于对齐，强度为 0，不补发脉冲。
        val attachSeq = clock.beatSeq
        assertEquals(0f, clock.beatStrength, 0.001f)
        assertFalse(clock.onPosition(0L, isPlaying = true))
        assertEquals(attachSeq, clock.beatSeq)

        assertFalse(clock.onPosition(480L, isPlaying = true))
        assertTrue(clock.onPosition(505L, isPlaying = true))
        assertEquals(attachSeq + 1, clock.beatSeq)
        assertEquals(0.944f, clock.beatStrength, 0.005f)

        // 同一拍内后续采样不重复发拍。
        assertFalse(clock.onPosition(550L, isPlaying = true))
        assertEquals(attachSeq + 1, clock.beatSeq)

        assertFalse(clock.onPosition(900L, isPlaying = true))
        assertTrue(clock.onPosition(1_010L, isPlaying = true))
        assertEquals(attachSeq + 2, clock.beatSeq)
    }

    @Test
    fun attachMidTrackSkipsPastBeatsAndStartsAfterCurrentPosition() {
        val clock = RhythmGridClock()
        clock.attach(grid(), positionMs = 1_000L)
        // 当前正好在拍点上：该拍已过去，从 1500 ms 开始。
        assertFalse(clock.onPosition(1_020L, isPlaying = true))
        assertFalse(clock.onPosition(1_400L, isPlaying = true))
        assertTrue(clock.onPosition(1_510L, isPlaying = true))
    }

    @Test
    fun droppedFramesEmitSinglePulseAndSkipToCurrentPosition() {
        val clock = RhythmGridClock()
        clock.attach(grid(times = listOf(300f, 600f, 900f, 1_200f)), positionMs = 0L)
        val seq = clock.beatSeq
        // 单次前进 600 ms（< 750 ms 阈值），跨过 300、600 两个拍点也只发一次。
        assertTrue(clock.onPosition(600L, isPlaying = true))
        assertEquals(seq + 1, clock.beatSeq)
        // 索引已推进到 900 ms，下一次是 900 ms 那一拍。
        assertFalse(clock.onPosition(800L, isPlaying = true))
        assertTrue(clock.onPosition(950L, isPlaying = true))
        assertEquals(seq + 2, clock.beatSeq)
    }

    @Test
    fun seekForwardOrBackwardReanchorsWithoutPulse() {
        val clock = RhythmGridClock()
        clock.attach(grid(), positionMs = 0L)
        assertTrue(clock.onPosition(520L, isPlaying = true))
        val seqAfterBeat = clock.beatSeq

        // 向前 seek 到 1800 ms（跳变 > 750 ms）：只对齐，不出脉冲。
        assertFalse(clock.onPosition(1_800L, isPlaying = true))
        assertEquals(seqAfterBeat + 1, clock.beatSeq)
        assertEquals(0f, clock.beatStrength, 0.001f)
        // 下一个拍点是 2000 ms；1500 ms 已被跳过。
        assertFalse(clock.onPosition(1_950L, isPlaying = true))
        assertTrue(clock.onPosition(2_010L, isPlaying = true))
        assertEquals(seqAfterBeat + 2, clock.beatSeq)

        // 向后 seek 回 900 ms：重锚，不补发 1000/1500 已越过的拍。
        assertFalse(clock.onPosition(900L, isPlaying = true))
        assertEquals(0f, clock.beatStrength, 0.001f)
        assertTrue(clock.onPosition(1_010L, isPlaying = true))
    }

    @Test
    fun pauseFreezesBeatsAndPausedSeekReanchorsOnResume() {
        val clock = RhythmGridClock()
        clock.attach(grid(), positionMs = 0L)
        assertFalse(clock.onPosition(400L, isPlaying = true))
        // 暂停在 400 ms，期间位置不动，不应跨拍。
        val seq = clock.beatSeq
        assertFalse(clock.onPosition(600L, isPlaying = false))
        assertFalse(clock.onPosition(1_200L, isPlaying = false))
        assertEquals(seq, clock.beatSeq)
        // 恢复播放从 1200 ms 继续：1500 下一拍才响。
        assertFalse(clock.onPosition(1_220L, isPlaying = true))
        assertTrue(clock.onPosition(1_510L, isPlaying = true))
        assertEquals(seq + 1, clock.beatSeq)

        // 暂停中 seek 到 300 ms：恢复后从 500 ms 开始，不立刻补拍。
        assertFalse(clock.onPosition(1_600L, isPlaying = false))
        assertFalse(clock.onPosition(300L, isPlaying = false))
        assertFalse(clock.onPosition(320L, isPlaying = true))
        assertTrue(clock.onPosition(505L, isPlaying = true))
    }

    @Test
    fun gridEndsQuietlyAndInvalidGridDetaches() {
        val clock = RhythmGridClock()
        clock.attach(grid(), positionMs = 0L)
        assertTrue(clock.onPosition(550L, isPlaying = true))
        assertTrue(clock.onPosition(1_050L, isPlaying = true))
        assertTrue(clock.onPosition(1_550L, isPlaying = true))
        assertTrue(clock.onPosition(2_050L, isPlaying = true))
        val seq = clock.beatSeq
        // 网格已到末尾，保持 BPM 但不再出拍。
        assertFalse(clock.onPosition(2_500L, isPlaying = true))
        assertEquals(seq, clock.beatSeq)

        clock.attach(RhythmGrid(bpm = 0f, beatTimesMs = listOf(100f)), positionMs = 0L)
        assertFalse(clock.isActive)
        assertEquals(0f, clock.bpm, 0.001f)
        assertEquals(0f, clock.beatConfidence, 0.001f)
        assertFalse(clock.onPosition(1_000L, isPlaying = true))
    }

    @Test
    fun validationRejectsMalformedGrids() {
        assertTrue(grid().isValid)
        assertFalse(grid(bpm = 10f).isValid)
        assertFalse(grid(times = emptyList()).isValid)
        assertFalse(grid(times = listOf(500f, 400f)).isValid)
        assertFalse(grid(times = listOf(500f, 500f)).isValid)
        assertFalse(grid(times = listOf(-10f, 500f)).isValid)
        assertFalse(grid(times = listOf(Float.NaN)).isValid)
        assertFalse(grid(confidence = -0.1f).isValid)
        assertFalse(grid().copy(formatVersion = 99).isValid)
    }
}
