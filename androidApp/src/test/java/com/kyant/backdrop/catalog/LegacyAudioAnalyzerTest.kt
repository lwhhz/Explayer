package com.kyant.backdrop.catalog.expressive

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.kyant.backdrop.catalog.LegacyAudioAnalyzer
import com.kyant.backdrop.catalog.LegacyPcmFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
