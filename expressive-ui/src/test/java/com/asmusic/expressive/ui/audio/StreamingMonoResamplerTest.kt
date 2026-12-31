package com.asmusic.expressive.ui.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingMonoResamplerTest {
    @Test
    fun passthroughAtSameRateIsSampleAccurateAcrossChunks() {
        val input = floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f)
        val resampler = StreamingMonoResampler(44_100)
        val out = FloatArray(64)
        val n1 = resampler.process(input, 3, out)
        val first = out.copyOf(n1)
        val n2 = resampler.process(input.copyOfRange(3, 6), 3, out)
        val all = first + out.copyOf(n2)
        assertEquals(input.size, all.size)
        for (i in input.indices) assertEquals(input[i], all[i], 0.0001f)
    }

    @Test
    fun downsamplingMatchesWholeBufferAndKeepsLength() {
        val frames = 1_000
        val input48k = FloatArray(frames) { kotlin.math.sin(it * 0.05).toFloat() }
        val wholeOut = FloatArray(StreamingMonoResampler.OUT_CAPACITY)
        val whole = StreamingMonoResampler(48_000).process(input48k, frames, wholeOut)

        val chunked = StreamingMonoResampler(48_000)
        val chunkOut = FloatArray(StreamingMonoResampler.OUT_CAPACITY)
        val collected = ArrayList<Float>()
        var offset = 0
        while (offset < frames) {
            val n = minOf(StreamingMonoResampler.MAX_INPUT_SAMPLES, frames - offset)
            val slice = input48k.copyOfRange(offset, offset + n)
            val outCount = chunked.process(slice, n, chunkOut)
            for (i in 0 until outCount) collected += chunkOut[i]
            offset += n
        }
        // 48 kHz → 44.1 kHz：应比输入短约 8.2%，且分块结果与整段一致。
        val expected = Math.round(frames * 44_100.0 / 48_000.0).toInt()
        assertTrue(kotlin.math.abs(collected.size - expected) <= 2)
        assertTrue(kotlin.math.abs(whole - expected) <= 2)
        assertEquals(whole, collected.size)
        for (i in 0 until collected.size) assertEquals(collected[i], wholeOut[i], 0.0001f)
    }

    @Test
    fun upsamplingLowRateStaysWithinOutputCapacity() {
        val resampler = StreamingMonoResampler(8_000)
        val input = FloatArray(StreamingMonoResampler.MAX_INPUT_SAMPLES) { 1f }
        val out = FloatArray(StreamingMonoResampler.OUT_CAPACITY)
        val n = resampler.process(input, input.size, out)
        val expected = Math.round(input.size * 44_100.0 / 8_000.0).toInt()
        // 流式重采样在块尾保留最后一个采样点到下一输出点之间的插值尾巴，等后续输入补齐；
        // 因此单块输出比整段时长略少（约 1/step 个采样），这里允许该尾巴差异。
        assertTrue(kotlin.math.abs(n - expected) <= 6)
        assertTrue(n in 1..StreamingMonoResampler.OUT_CAPACITY)
        for (i in 0 until n) assertEquals(1f, out[i], 0.0001f)
    }
}
