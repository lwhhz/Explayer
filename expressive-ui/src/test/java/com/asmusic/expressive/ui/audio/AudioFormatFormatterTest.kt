package com.asmusic.expressive.ui.audio

import com.asmusic.expressive.ui.port.AudioFormatUi
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioFormatFormatterTest {
    @Test
    fun formatsSampleRateBitDepthBitrateAndCodec() {
        assertEquals("—", AudioFormatFormatter.sampleRate(0))
        assertEquals("44.1 kHz", AudioFormatFormatter.sampleRate(44_100))
        assertEquals("48 kHz", AudioFormatFormatter.sampleRate(48_000))
        assertEquals("96 kHz", AudioFormatFormatter.sampleRate(96_000))
        assertEquals("22.05 kHz", AudioFormatFormatter.sampleRate(22_050))
        assertEquals("—", AudioFormatFormatter.bitDepth(0))
        assertEquals("16-bit", AudioFormatFormatter.bitDepth(16))
        assertEquals("24-bit", AudioFormatFormatter.bitDepth(24))
        assertEquals("—", AudioFormatFormatter.bitrate(0))
        assertEquals("320 kbps", AudioFormatFormatter.bitrate(320))
        assertEquals("1.4 Mbps", AudioFormatFormatter.bitrate(1411))
        assertEquals("2 Mbps", AudioFormatFormatter.bitrate(2000))
        assertEquals("2.3 Mbps", AudioFormatFormatter.bitrate(2300))
        assertEquals("2（立体声）", AudioFormatFormatter.channels(2))
        assertEquals("1（单声道）", AudioFormatFormatter.channels(1))
        assertEquals("6 声道", AudioFormatFormatter.channels(6))
    }

    @Test
    fun normalizesMimeAndCodecStrings() {
        assertEquals("FLAC", AudioFormatFormatter.normalizeCodec("audio/flac"))
        assertEquals("AAC", AudioFormatFormatter.normalizeCodec("audio/mp4", "mp4a.40.2"))
        assertEquals("ALAC", AudioFormatFormatter.normalizeCodec("audio/mp4", "alac"))
        assertEquals("MP3", AudioFormatFormatter.normalizeCodec("audio/mpeg"))
        assertEquals("Opus", AudioFormatFormatter.normalizeCodec("audio/ogg", "opus"))
        assertEquals("Ogg Vorbis", AudioFormatFormatter.normalizeCodec("audio/ogg", "vorbis"))
        assertEquals("PCM", AudioFormatFormatter.normalizeCodec("audio/raw"))
        assertEquals("—", AudioFormatFormatter.codec(null))
    }

    @Test
    fun compactShowsDashesWhenFormatIsUnknown() {
        assertEquals("— · — · — · —", AudioFormatFormatter.compact(AudioFormatUi()))
        assertEquals(
            "96 kHz · 24-bit · 2.3 Mbps · FLAC",
            AudioFormatFormatter.compact(AudioFormatUi(96_000, 24, 2300, "FLAC", 2)),
        )
    }

    @Test
    fun mergePolicyPrefersLocalThenRuntimeThenPcmThenFallbackBitrate() {
        val local = AudioFormatUi(sampleRateHz = 96_000, bitDepth = 24, bitrateKbps = 2300, codec = "FLAC", channels = 2)
        val runtime = AudioFormatUi(sampleRateHz = 48_000, bitDepth = 16, bitrateKbps = 1400, codec = "AAC", channels = 1)
        val pcm = AudioFormatUi(sampleRateHz = 48_000, bitDepth = 32, codec = "PCM", channels = 2)
        val merged = AudioFormatMergePolicy.merge(local, runtime, pcm, fallbackBitrateKbps = 999)
        assertEquals(local, merged)

        val partial =
            AudioFormatMergePolicy.merge(
                local = AudioFormatUi(sampleRateHz = 44_100),
                runtime = AudioFormatUi(bitDepth = 16, bitrateKbps = 320, codec = "audio/aac"),
                pcm = AudioFormatUi(sampleRateHz = 48_000, bitDepth = 16, codec = "PCM", channels = 2),
                fallbackBitrateKbps = 128,
            )
        assertEquals(
            AudioFormatUi(sampleRateHz = 44_100, bitDepth = 16, bitrateKbps = 320, codec = "AAC", channels = 2),
            partial,
        )

        val onlyPcm = AudioFormatMergePolicy.merge(null, null, pcm, fallbackBitrateKbps = 192)
        assertEquals(
            AudioFormatUi(sampleRateHz = 48_000, bitDepth = 32, bitrateKbps = 192, codec = "PCM", channels = 2),
            onlyPcm,
        )
    }
}
