package com.kyant.backdrop.catalog.expressive

import com.asmusic.expressive.ui.port.AudioFormatUi
import com.asmusic.expressive.ui.port.AudioSourceKindUi
import com.asmusic.expressive.ui.port.TrackUi
import com.kyant.backdrop.catalog.LegacyPcmFormat
import com.kyant.backdrop.catalog.tags.LocalTagData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioInfoMapperTest {
    private val localTrack =
        TrackUi(
            key = "local:content://music/1",
            title = "夜航",
            artist = "林间",
            album = "夜航专辑",
            durationMs = 214_000L,
            platformId = "local",
            platformLabel = "本地",
            isLocal = true,
            trackNo = 3,
            trackTotal = 12,
            discNo = 1,
            discTotal = 2,
            albumArtist = "专辑歌手",
            year = 2024,
            composer = "作曲人",
            lyricist = "作词人",
            hasEmbeddedArtwork = true,
            hasEmbeddedLyrics = true,
        )

    @Test
    fun mapsLocalTagFieldsAndFiveStageSignalPath() {
        val tag =
            LocalTagData(
                genre = "电子",
                comment = "备注",
                isrc = "ISRC-1",
                bpm = 128,
                sampleRateHz = 96_000,
                bitDepth = 24,
                bitrateKbps = 2300,
                codec = "FLAC",
                channels = 2,
                hasArtwork = true,
                hasLyrics = true,
            )
        val info =
            AudioInfoMapper.map(
                AudioInfoInput(
                    track = localTrack,
                    format = AudioFormatUi(96_000, 24, 2300, "FLAC", 2),
                    localTag = tag,
                    pcm = LegacyPcmFormat(96_000, 32, 2, false),
                    sourceKind = AudioSourceKindUi.LocalFile,
                    outputDeviceLabel = "有线耳机",
                    fileLocation = "content://music/1",
                    fileSizeBytes = 26_214_400L,
                    loading = false,
                    isPlaying = true,
                ),
            )
        val fields = info.fields.associate { it.label to it.value }
        assertEquals("夜航", fields["标题"])
        assertEquals("林间", fields["歌手"])
        assertEquals("3 / 12", fields["曲目"])
        assertEquals("1 / 2", fields["碟号"])
        assertEquals("2024", fields["年份"])
        assertEquals("电子", fields["流派"])
        assertEquals("128", fields["BPM"])
        assertEquals("3:34", fields["时长"])
        assertEquals("96 kHz · 24-bit · 2.3 Mbps · FLAC", fields["音频规格"])
        assertEquals("2（立体声）", fields["声道"])
        assertEquals("有", fields["内嵌封面"])
        assertEquals("有", fields["内嵌歌词"])
        assertEquals("25.0 MB", fields["文件大小"])
        assertEquals("本地文件", fields["平台来源"])
        assertTrue(info.isPlaying)
        assertFalse(info.loading)
        assertEquals(5, info.signalPath.size)
        assertEquals(listOf("source", "encoding", "decode", "processing", "output"), info.signalPath.map { it.id })
        assertEquals("本地文件", info.signalPath[0].subtitle)
        assertEquals("96 kHz · 24-bit · 2.3 Mbps · FLAC", info.signalPath[1].subtitle)
        assertEquals("本地标签（TagLib）", info.signalPath[1].detail)
        assertEquals("PCM · 96 kHz · 32-bit · 2 声道", info.signalPath[2].subtitle)
        assertEquals("只读直通分析", info.signalPath[3].subtitle)
        assertEquals("有线耳机", info.signalPath[4].subtitle)
    }

    @Test
    fun mapsOnlineRuntimeFormatAndPcmFallbackWhileLoading() {
        val onlineTrack =
            TrackUi(
                key = "netease:123",
                title = "在线曲目",
                artist = "在线歌手",
                platformId = "netease",
                platformLabel = "网易云音乐",
                durationMs = 180_000L,
            )
        val loadingInfo =
            AudioInfoMapper.map(
                AudioInfoInput(
                    track = onlineTrack,
                    format = AudioFormatUi(),
                    pcm = null,
                    sourceKind = AudioSourceKindUi.OnlineStream,
                    qualityLabel = "极高 · 320K",
                    loading = true,
                ),
            )
        assertTrue(loadingInfo.loading)
        assertEquals("正在读取音频规格…", loadingInfo.fields.first { it.label == "音频规格" }.value)
        assertEquals("正在解析源格式", loadingInfo.signalPath[1].subtitle)
        assertEquals("等待解码输出", loadingInfo.signalPath[2].subtitle)

        val readyInfo =
            AudioInfoMapper.map(
                AudioInfoInput(
                    track = onlineTrack,
                    format = AudioFormatUi(48_000, 16, 320, "AAC", 2),
                    pcm = LegacyPcmFormat(48_000, 16, 2, false),
                    sourceKind = AudioSourceKindUi.OnlineStream,
                    qualityLabel = "极高 · 320K",
                    loading = false,
                ),
            )
        val fields = readyInfo.fields.associate { it.label to it.value }
        assertEquals("48 kHz · 16-bit · 320 kbps · AAC", fields["音频规格"])
        assertEquals("在线音源 · 极高 · 320K", readyInfo.signalPath[0].subtitle)
        assertEquals("播放器输入格式（ExoPlayer）", readyInfo.signalPath[1].detail)
        assertEquals("PCM · 48 kHz · 16-bit · 2 声道", readyInfo.signalPath[2].subtitle)
        assertEquals("系统默认输出设备", readyInfo.signalPath[4].subtitle)
    }
}
