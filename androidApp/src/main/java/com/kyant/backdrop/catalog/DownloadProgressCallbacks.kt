package com.kyant.backdrop.catalog

/**
 * 下载传输层向调用方上报进度的回调集合。
 * 与界面模型解耦；宿主把这组回调映射到可观察的下载任务端口。
 */
internal data class DownloadProgressCallbacks(
    val onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    val onFinalizing: () -> Unit = {},
)
