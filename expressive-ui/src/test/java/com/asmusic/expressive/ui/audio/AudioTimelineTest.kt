package com.asmusic.expressive.ui.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTimelineTest {
    private fun frame(
        streamMs: Float,
        onsetSeq: Int = 0,
        onset: Float = 0f,
    ): SpectralFeatures =
        SpectralFeatures(
            level = 0.5f,
            bass = 0.4f,
            mid = 0.5f,
            treble = 0.3f,
            flux = 0f,
            onset = onset,
            onsetBand = 0,
            onsetSeq = onsetSeq,
            streamMs = streamMs,
            silent = false,
        )

    @Test
    fun playbackPositionPicksAudibleFrameInsteadOfNewest() {
        val timeline = AudioTimeline()
        // 分析点已跑到 2 s（最新帧 2000 ms），但此刻听到的只是 250 ms 处的声音。
        for (i in 1..200) timeline.onFrame(frame(streamMs = i * 10f))
        assertEquals(2000f, timeline.latestStreamMs!!, 0.01f)

        // 第一次采样（播放位置 60_000 ms）锚定基准：target = 0，取最旧帧 10 ms。
        val first = timeline.frameForPosition(60_000L)!!
        assertEquals(10f, first.streamMs, 0.01f)
        assertEquals(60_000L, timeline.anchorBaseMs)

        // 250 ms 后取到 250 ms 的帧，而不是预缓冲到 2000 ms 的最新帧。
        val audible = timeline.frameForPosition(60_250L)!!
        assertEquals(250f, audible.streamMs, 0.01f)
        assertTrue(audible.streamMs < timeline.latestStreamMs!! - 1_000f)

        // 同一 epoch 内不再重新锚定：位置 60_500 → target 500。
        assertEquals(500f, timeline.frameForPosition(60_500L)!!.streamMs, 0.01f)
        assertEquals(60_000L, timeline.anchorBaseMs)

        // 取最近帧：target 254 更近 250，target 256 更近 260。
        assertEquals(250f, timeline.frameForPosition(60_254L)!!.streamMs, 0.01f)
        assertEquals(260f, timeline.frameForPosition(60_256L)!!.streamMs, 0.01f)
    }

    @Test
    fun flushStartsNewEpochAndReanchorsAtSeekPosition() {
        val timeline = AudioTimeline()
        for (i in 1..100) timeline.onFrame(frame(streamMs = i * 10f, onsetSeq = i))
        timeline.frameForPosition(60_000L)
        assertEquals(1_000f, timeline.frameForPosition(61_000L)!!.streamMs, 0.01f)

        // seek 到 120_000 ms：flush 开启新 epoch，旧帧全部清空，尚未锚定。
        timeline.onFlush()
        assertEquals(1, timeline.epoch)
        assertNull(timeline.anchorBaseMs)
        assertNull(timeline.earliestStreamMs)
        assertNull(timeline.frameForPosition(120_000L))

        // 新 epoch 只解出 0..300 ms：按新播放位置重新锚定，不复用旧基准（旧基准会把 target 算成 60 s+）。
        for (i in 1..30) timeline.onFrame(frame(streamMs = i * 10f))
        val first = timeline.frameForPosition(120_000L)!!
        assertEquals(10f, first.streamMs, 0.01f)
        assertEquals(120_000L, timeline.anchorBaseMs)
        assertEquals(200f, timeline.frameForPosition(120_200L)!!.streamMs, 0.01f)
        assertEquals(30, timeline.frameCount)
    }

    @Test
    fun targetOutsideBufferClampsToOldestOrNewestFrame() {
        val timeline = AudioTimeline(capacity = 16)
        for (i in 1..16) timeline.onFrame(frame(streamMs = i * 100f))
        assertEquals(16, timeline.frameCount)

        // frameAt：早于最旧帧 → 最旧帧；晚于最新帧 → 最新帧。
        assertEquals(100f, timeline.frameAt(-500f)!!.streamMs, 0.01f)
        assertEquals(100f, timeline.frameAt(0f)!!.streamMs, 0.01f)
        assertEquals(1_600f, timeline.frameAt(5_000f)!!.streamMs, 0.01f)

        // frameForPosition 沿用同一套回退：target 为负夹到 0，超过最新帧时取最新帧。
        assertEquals(100f, timeline.frameForPosition(1_000L)!!.streamMs, 0.01f)
        assertEquals(1_600f, timeline.frameForPosition(20_000L)!!.streamMs, 0.01f)

        // 写满后环形覆盖：只保留最后 capacity 帧，最旧的帧被覆盖、不残留旧引用。
        val ring = AudioTimeline(capacity = 8)
        for (i in 1..12) ring.onFrame(frame(streamMs = i * 10f))
        assertEquals(8, ring.frameCount)
        assertEquals(50f, ring.earliestStreamMs!!, 0.01f)
        assertEquals(120f, ring.latestStreamMs!!, 0.01f)
        assertEquals(50f, ring.frameAt(0f)!!.streamMs, 0.01f)
        assertEquals(80f, ring.frameAt(80f)!!.streamMs, 0.01f)
        assertEquals(120f, ring.frameAt(999f)!!.streamMs, 0.01f)
    }

    @Test
    fun catchUpAfterFlushNeverReturnsPreviousEpochFrames() {
        val timeline = AudioTimeline()
        for (i in 1..10) timeline.onFrame(frame(streamMs = i * 100f, onsetSeq = 40 + i, onset = 0.8f))
        timeline.frameForPosition(1_000L)

        timeline.onFlush()
        assertEquals(1, timeline.epoch)
        // 新 epoch 还没有任何帧：返回 null（调用方回退），不返回旧 epoch 的帧。
        assertNull(timeline.frameForPosition(2_000L))
        assertEquals(2_000L, timeline.anchorBaseMs)

        // 只解出第一帧时，按位置锚定后取到的是新帧（序号已清零），不是上一段流的起音帧。
        timeline.onFrame(frame(streamMs = 11.6f))
        val first = timeline.frameForPosition(2_000L)!!
        assertEquals(11.6f, first.streamMs, 0.01f)
        assertEquals(0, first.onsetSeq)

        // 追赶期：播放位置已到 200 ms，而新 epoch 的最新帧只在 23.2 ms → 回退到最新帧（仍是本 epoch）。
        timeline.onFrame(frame(streamMs = 23.2f))
        val catchingUp = timeline.frameForPosition(2_200L)!!
        assertEquals(23.2f, catchingUp.streamMs, 0.01f)
        assertEquals(0, catchingUp.onsetSeq)

        // 播放位置早于锚定基准（位置回退但没有 flush）：target 夹到 0，取最旧帧。
        assertEquals(11.6f, timeline.frameForPosition(1_900L)!!.streamMs, 0.01f)
    }
}
