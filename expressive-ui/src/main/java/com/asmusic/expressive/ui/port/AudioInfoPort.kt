package com.asmusic.expressive.ui.port

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 当前播放音频的来源分类，用于歌曲标签页与 Signal Path 首节点展示。 */
enum class AudioSourceKindUi(
    val label: String,
) {
    LocalFile("本地文件"),
    DownloadedFile("已下载文件"),
    PlaybackCache("播放缓存"),
    OnlineStream("在线音源"),
}

enum class SignalPathStageKindUi {
    Source,
    Encoding,
    Decode,
    Processing,
    Output,
}

data class AudioFormatUi(
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val codec: String = "",
    val channels: Int = 0,
) {
    val hasAnyValue: Boolean
        get() = sampleRateHz > 0 || bitDepth > 0 || bitrateKbps > 0 || codec.isNotBlank() || channels > 0
}

data class AudioDetailFieldUi(
    val label: String,
    val value: String,
)

data class SignalPathStageUi(
    val id: String,
    val title: String,
    val subtitle: String,
    val detail: String,
    val kind: SignalPathStageKindUi,
)

/** 播放页音频规格标签与“歌曲标签 / Signal Path”弹窗的只读展示数据。 */
data class PlayerAudioInfoUi(
    val trackKey: String = "",
    val format: AudioFormatUi = AudioFormatUi(),
    val fields: List<AudioDetailFieldUi> = emptyList(),
    val signalPath: List<SignalPathStageUi> = emptyList(),
    val loading: Boolean = false,
    val isPlaying: Boolean = false,
    val sourceKind: AudioSourceKindUi? = null,
)

interface AudioInfoPort {
    val info: StateFlow<PlayerAudioInfoUi>
}

object EmptyAudioInfoPort : AudioInfoPort {
    override val info: StateFlow<PlayerAudioInfoUi> = MutableStateFlow(PlayerAudioInfoUi())
}
