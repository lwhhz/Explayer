package com.asmusic.expressive.ui.port

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 进行中下载任务所处的可见阶段；只描述状态，不承载任何平台或来源分支。 */
enum class DownloadTaskStatusUi(
    val label: String,
) {
    Queued("排队中"),
    Resolving("正在解析音源"),
    Downloading("正在下载"),
    Finalizing("正在保存文件"),
    SavingLyrics("正在保存歌词"),
}

/**
 * 下载任务的不可变界面描述。单独于 [TrackUi] 存在，避免共享歌曲行承担下载专用开关。
 */
@Immutable
data class DownloadTaskUi(
    val id: String,
    val title: String,
    val coverUrl: String? = null,
    val status: DownloadTaskStatusUi = DownloadTaskStatusUi.Queued,
    val downloadedBytes: Long = 0L,
    /** 总字节数；音源未提供可验证的 Content-Length 时为 null（界面使用不定进度，不伪造百分比）。 */
    val totalBytes: Long? = null,
    val speedBytesPerSecond: Long = 0L,
    /** 仅记录宿主侧失败信息；失败展示仍由现有 Snackbar / 汇总提示承担。 */
    val failureMessage: String? = null,
) {
    /** 可确定的总量进度（0f..1f）；总量未知时为 null。 */
    val fraction: Float?
        get() =
            totalBytes?.takeIf { it > 0L }?.let { total ->
                (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
}

/** 可观察的进行中下载任务端口；宿主连接传输层状态，界面只收集不可变描述并渲染。 */
interface DownloadTasksPort {
    val tasks: StateFlow<List<DownloadTaskUi>>

    companion object {
        val Empty: DownloadTasksPort =
            object : DownloadTasksPort {
                override val tasks: StateFlow<List<DownloadTaskUi>> = MutableStateFlow(emptyList())
            }
    }
}
