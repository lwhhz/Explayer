package com.kyant.backdrop.catalog.expressive

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.kyant.backdrop.catalog.LegacyAudioAnalyzer
import com.kyant.backdrop.catalog.LegacyPcmFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class LegacyAudioAnalyzerTest {
    @Test
    fun configurePublishesDecodedPcmFormatAndResetClearsIt() {
        val analyzer = LegacyAudioAnalyzer()
        var changes = 0
        analyzer.onFormatChanged = { changes++ }
        val pcm24 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT)
        assertEquals(pcm24, analyzer.configure(pcm24))
        assertEquals(LegacyPcmFormat(48_000, 24, 2, false), analyzer.pcmFormat())
        assertEquals(1, changes)

        analyzer.reset()
        assertNull(analyzer.pcmFormat())
        assertEquals(2, changes)

        val pcmFloat = AudioProcessor.AudioFormat(96_000, 1, C.ENCODING_PCM_FLOAT)
        assertEquals(pcmFloat, analyzer.configure(pcmFloat))
        assertEquals(LegacyPcmFormat(96_000, 32, 1, true), analyzer.pcmFormat())
        val invalid = AudioProcessor.AudioFormat(0, 2, C.ENCODING_PCM_16BIT)
        assertEquals(invalid, analyzer.configure(invalid))
        assertNull(analyzer.pcmFormat())
    }

    @Test
    fun queueInputPublishesSpectralFrameAndPassesDecodedPcmThroughUntouched() {
        val analyzer = LegacyAudioAnalyzer()
        val sampleRate = 44_100
        assertEquals(
            AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT),
            analyzer.configure(AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT)),
        )

        // 1.2 s of a steady 440 Hz bed plus a 90 Hz kick-like burst at 0.8 s.
        val frames = sampleRate * 12 / 10
        val buffer = ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        val clickStart = (0.8f * sampleRate).toInt()
        for (i in 0 until frames) {
            val t = i.toFloat() / sampleRate
            var sample = 0.25f * sin(2f * PI.toFloat() * 440f * t)
            if (i in clickStart until clickStart + 600) {
                val tj = (i - clickStart).toFloat() / sampleRate
                sample += 0.55f * exp(-tj / 0.015f) * sin(2f * PI.toFloat() * 90f * tj)
            }
            buffer.putShort((sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }
        buffer.flip()
        val byteCount = buffer.remaining()
        val firstSample = buffer.getShort(0)

        analyzer.queueInput(buffer)
        assertEquals("queueInput must consume the input buffer", 0, buffer.remaining())

        val frame = analyzer.frame()
        assertTrue("spectral frame should be published from queued PCM", frame.timestampNanos > 0L)
        assertTrue("level should be AGC-normalised in 0..1, was ${frame.level}", frame.level in 0.05f..1f)
        assertTrue("streamMs should follow the analysed window, was ${frame.streamMs}", frame.streamMs > 1_150f)
        assertTrue("kick burst at 0.8 s should raise an onset", frame.onsetSeq >= 1)
        assertTrue(frame.onset in 0.3f..1f)
        assertEquals("kick burst should be tagged as the low band", 0, frame.onsetBand)
        assertTrue(frame.flux >= 0f)

        val output = analyzer.getOutput()
        assertEquals("decoded PCM must pass through unchanged", byteCount, output.remaining())
        assertEquals("decoded PCM bytes must not be modified", firstSample, output.getShort(0))
    }

    @Test
    fun flushStartsNewEpochAndClearsTimelineForPositionLookups() {
        val analyzer = LegacyAudioAnalyzer()
        val sampleRate = 48_000
        val format = AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT)
        assertEquals(format, analyzer.configure(format))
        val configuredEpoch = analyzer.epoch
        assertNull("no frames before PCM is queued", analyzer.earliestStreamMs)
        assertNull("lookup falls through before any frame", analyzer.frameAtPlaybackPosition(5_000L))

        analyzer.queueInput(toneBuffer(sampleRate, 1f))
        val earliest = analyzer.earliestStreamMs!!
        val latest = analyzer.latestStreamMs!!
        assertTrue("first window centre around 10 ms, was $earliest", earliest in 5f..15f)
        assertTrue("1 s of PCM should analyse up to about 1 s, was $latest", latest in 950f..1_000f)
        assertEquals(earliest, analyzer.frameAt(0f)!!.streamMs, 0.01f)
        assertEquals(latest, analyzer.frameAt(60_000f)!!.streamMs, 0.01f)

        // 按播放位置取帧：先锚定（位置 5_000 ms → target 0），300 ms 后取到 ~300 ms 的历史帧，而不是 1 s 处的最新帧。
        assertEquals(earliest, analyzer.frameAtPlaybackPosition(5_000L)!!.streamMs, 0.01f)
        assertEquals(5_000L, analyzer.anchorBaseMs)
        val audible = analyzer.frameAtPlaybackPosition(5_300L)!!
        assertEquals(300f, audible.streamMs, 12f)
        assertTrue(audible.streamMs < analyzer.frame().streamMs - 600f)

        // flush（seek / 切歌）→ 新 epoch、环形缓冲清空、按位置取帧返回 null 让调用方回退。
        analyzer.flush()
        assertEquals(configuredEpoch + 1, analyzer.epoch)
        assertNull(analyzer.earliestStreamMs)
        assertNull(analyzer.anchorBaseMs)
        assertNull(analyzer.frameAt(300f))
        // 新 epoch 还没有帧：按新播放位置取帧返回 null 并锚定基准，不复用上一段流。
        assertNull(analyzer.frameAtPlaybackPosition(9_000L))
        assertEquals(9_000L, analyzer.anchorBaseMs)

        // 新 epoch 只解出 0.25 s PCM：streamMs 从 0 重新计时，沿用 9_000 ms 基准，不复用旧基准（5_000 ms）。
        analyzer.queueInput(toneBuffer(sampleRate, 0.25f))
        val restartedEarliest = analyzer.earliestStreamMs!!
        val restartedLatest = analyzer.latestStreamMs!!
        assertTrue("stream time restarts at 0, was $restartedEarliest", restartedEarliest in 5f..15f)
        assertTrue("0.25 s of PCM should analyse up to about 0.25 s, was $restartedLatest", restartedLatest in 230f..250f)
        assertEquals(restartedEarliest, analyzer.frameAtPlaybackPosition(9_000L)!!.streamMs, 0.01f)
        assertEquals(9_000L, analyzer.anchorBaseMs)
        assertEquals(120f, analyzer.frameAtPlaybackPosition(9_120L)!!.streamMs, 12f)
        // target 超出新 epoch 的最新帧 → 回退到最新帧，不越界也不返回上一段流的旧帧。
        assertEquals(restartedLatest, analyzer.frameAtPlaybackPosition(9_400L)!!.streamMs, 0.01f)

        // reset 同样开启新 epoch 并清空。
        analyzer.reset()
        assertEquals(configuredEpoch + 2, analyzer.epoch)
        assertNull(analyzer.earliestStreamMs)
        assertNull(analyzer.frameAt(120f))
        assertNull(analyzer.frameAtPlaybackPosition(9_400L))
    }

    private fun toneBuffer(
        sampleRate: Int,
        seconds: Float,
    ): ByteBuffer {
        val frames = (sampleRate * seconds).toInt()
        val buffer = ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = 0.25f * sin(2f * PI.toFloat() * 440f * i / sampleRate)
            buffer.putShort((sample * 32767f).toInt().toShort())
        }
        buffer.flip()
        return buffer
    }
}
