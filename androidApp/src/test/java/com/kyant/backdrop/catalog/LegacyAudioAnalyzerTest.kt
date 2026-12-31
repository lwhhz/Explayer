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
}
