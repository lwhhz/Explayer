package com.kyant.backdrop.catalog.expressive

import com.asmusic.expressive.ui.audio.AudioFormatFormatter
import com.asmusic.expressive.ui.port.AudioDetailFieldUi
import com.asmusic.expressive.ui.port.AudioFormatUi
import com.asmusic.expressive.ui.port.AudioSourceKindUi
import com.asmusic.expressive.ui.port.PlayerAudioInfoUi
import com.asmusic.expressive.ui.port.SignalPathStageKindUi
import com.asmusic.expressive.ui.port.SignalPathStageUi
import com.asmusic.expressive.ui.port.TrackUi
import com.kyant.backdrop.catalog.LegacyPcmFormat
import com.kyant.backdrop.catalog.tags.LocalTagData
import java.util.Locale

/** 播放页歌曲标签与 Signal Path 的纯映射输入，方便脱离 Android 运行时单测。 */
internal data class AudioInfoInput(
    val track: TrackUi,
    val format: AudioFormatUi,
    val localTag: LocalTagData? = null,
    val pcm: LegacyPcmFormat? = null,
    val sourceKind: AudioSourceKindUi = AudioSourceKindUi.OnlineStream,
    val qualityLabel: String? = null,
    val outputDeviceLabel: String? = null,
    val fileLocation: String? = null,
    val fileSizeBytes: Long = 0L,
    val loading: Boolean = false,
    val isPlaying: Boolean = false,
)

internal object AudioInfoMapper {
    fun map(input: AudioInfoInput): PlayerAudioInfoUi {
        val format = input.format
        val fields = buildFields(input)
        return PlayerAudioInfoUi(
            trackKey = input.track.key,
            format = format,
            fields = fields,
            signalPath = buildSignalPath(input),
            loading = input.loading,
            isPlaying = input.isPlaying,
            sourceKind = input.sourceKind,
        )
    }

    private fun buildFields(input: AudioInfoInput): List<AudioDetailFieldUi> {
        val track = input.track
        val tag = input.localTag
        val format = input.format
        val fields = ArrayList<AudioDetailFieldUi>()

        fun add(
            label: String,
            value: String?,
        ) {
            val clean = value?.trim().orEmpty()
            if (clean.isNotEmpty()) fields += AudioDetailFieldUi(label, clean)
        }

        add("标题", track.title)
        add("歌手", track.artist)
        add("专辑", track.album)
        add("专辑艺术家", tag?.albumArtist ?: track.albumArtist)
        val trackNo = tag?.trackNumber?.takeIf { it > 0 } ?: track.trackNo
        val trackTotal = tag?.trackTotal?.takeIf { it > 0 } ?: track.trackTotal
        if (trackNo > 0) {
            add("曲目", if (trackTotal > 0) "$trackNo / $trackTotal" else "$trackNo")
        }
        val discNo = tag?.discNumber?.takeIf { it > 0 } ?: track.discNo
        val discTotal = tag?.discTotal?.takeIf { it > 0 } ?: track.discTotal
        if (discNo > 0) {
            add("碟号", if (discTotal > 0) "$discNo / $discTotal" else "$discNo")
        }
        val year = tag?.year?.takeIf { it > 0 } ?: track.year
        if (year > 0) add("年份", "$year")
        add("流派", tag?.genre)
        add("作曲", tag?.composer ?: track.composer)
        add("作词", tag?.lyricist ?: track.lyricist)
        add("评论", tag?.comment)
        add("ISRC", tag?.isrc)
        val bpm = tag?.bpm?.takeIf { it > 0 } ?: 0
        if (bpm > 0) add("BPM", "$bpm")
        if (track.durationMs > 0L) add("时长", formatDuration(track.durationMs))
        add(
            "音频规格",
            when {
                format.hasAnyValue -> AudioFormatFormatter.compact(format)
                input.loading -> "正在读取音频规格…"
                else -> AudioFormatFormatter.UNKNOWN
            },
        )
        add("声道", AudioFormatFormatter.channels(format.channels))
        if (input.sourceKind == AudioSourceKindUi.LocalFile || input.sourceKind == AudioSourceKindUi.DownloadedFile) {
            add("内嵌封面", if (tag?.hasArtwork == true || track.hasEmbeddedArtwork) "有" else "无")
            add("内嵌歌词", if (tag?.hasLyrics == true || track.hasEmbeddedLyrics) "有" else "无")
        }
        if (input.fileSizeBytes > 0L) add("文件大小", formatSize(input.fileSizeBytes))
        add("文件位置", input.fileLocation)
        val platform = track.sourceLabel.ifBlank { track.platformLabel }.trim()
        val genericLocal = platform.isBlank() || platform == "本地" || platform == "本地歌曲"
        val origin =
            when {
                input.sourceKind == AudioSourceKindUi.LocalFile || input.sourceKind == AudioSourceKindUi.DownloadedFile -> {
                    if (genericLocal) input.sourceKind.label else platform
                }

                else -> {
                    platform.ifBlank { input.sourceKind.label }
                }
            }
        add("平台来源", origin)
        add("音质", input.qualityLabel)
        return fields
    }

    private fun buildSignalPath(input: AudioInfoInput): List<SignalPathStageUi> {
        val format = input.format
        val track = input.track
        val sourceLabel =
            listOfNotNull(
                input.sourceKind.label,
                input.qualityLabel?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
        val sourceDetail =
            input.fileLocation?.trim()?.takeIf { it.isNotEmpty() }
                ?: "${track.title} · ${track.artist}"
        val encodingSubtitle =
            when {
                format.hasAnyValue -> AudioFormatFormatter.compact(format)
                input.loading -> "正在解析源格式"
                else -> AudioFormatFormatter.UNKNOWN
            }
        val encodingDetail =
            when {
                input.localTag != null -> "本地标签（TagLib）"
                format.hasAnyValue -> "播放器输入格式（ExoPlayer）"
                else -> "等待播放器解析源格式"
            }
        val pcm = input.pcm
        val decodeSubtitle =
            if (pcm != null) {
                val kind = if (pcm.isFloat) "PCM（浮点）" else "PCM"
                "$kind · ${AudioFormatFormatter.sampleRate(pcm.sampleRateHz)} · " +
                    "${AudioFormatFormatter.bitDepth(pcm.bitDepth)} · ${pcm.channelCount} 声道"
            } else if (input.loading) {
                "等待解码输出"
            } else {
                "PCM（等待播放器输出）"
            }
        return listOf(
            SignalPathStageUi(
                id = "source",
                title = "音源",
                subtitle = sourceLabel,
                detail = sourceDetail,
                kind = SignalPathStageKindUi.Source,
            ),
            SignalPathStageUi(
                id = "encoding",
                title = "编码与封装",
                subtitle = encodingSubtitle,
                detail = encodingDetail,
                kind = SignalPathStageKindUi.Encoding,
            ),
            SignalPathStageUi(
                id = "decode",
                title = "解码输出",
                subtitle = decodeSubtitle,
                detail = "MediaCodec / ExoPlayer 解码",
                kind = SignalPathStageKindUi.Decode,
            ),
            SignalPathStageUi(
                id = "processing",
                title = "音频处理",
                subtitle = "只读直通分析",
                detail = "不改变采样；仅用于律动视觉分析",
                kind = SignalPathStageKindUi.Processing,
            ),
            SignalPathStageUi(
                id = "output",
                title = "输出",
                subtitle = input.outputDeviceLabel?.trim()?.takeIf { it.isNotEmpty() } ?: "系统默认输出设备",
                detail = "AudioTrack · 系统音频输出",
                kind = SignalPathStageKindUi.Output,
            ),
        )
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000L
        return String.format(Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    private fun formatSize(bytes: Long): String =
        when {
            bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
}
