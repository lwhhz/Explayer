package com.kyant.backdrop.catalog

import com.asmusic.expressive.ui.port.DownloadTaskStatusUi
import com.kyant.backdrop.catalog.appstore.music.Song
import com.kyant.backdrop.catalog.appstore.music.platformKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

/**
 * 批量下载编排。
 *
 * 从 [MusicBridgeImpl.downloadSongs] 抽出：
 * - 过滤本地歌曲并按 platformKey 去重（[DownloadPolicy.batch]）；空批提示「所选歌曲已在本机」；
 * - Android 9 及以下需要存储权限：未授权时先申请，拒绝 / 无法申请分别提示；
 * - 已在下载队列里的歌曲跳过；全部重复时提示「所选歌曲已在下载队列中」；
 * - 排队后异步串行执行（内部 Mutex 保证多批不并发）：已存在则跳过，取不到 URL 记为失败，
 *   单首异常只记录不中断，取消异常照常向上传播；每个成功 / 跳过的歌曲写回已下载标记；
 * - 结束后按 [DownloadPolicy.summary] 提示统计，并无论成败都把本批移出下载队列。
 *
 * 权限、队列集合、本地存储、取流、下载、状态写回、提示与异步执行都通过构造参数注入。
 */
internal class SongDownloader(
    private val legacyStorageDenied: () -> Boolean,
    private val requestLegacyStoragePermission: (onResult: (Boolean?) -> Unit) -> Unit,
    private val tryEnqueue: (String) -> Boolean,
    private val dequeue: (String) -> Unit,
    private val isAlreadyStored: suspend (Song, String?) -> Boolean,
    private val resolveUrl: suspend (Song, String?) -> String?,
    private val download: suspend (Song, String, String?, DownloadProgressCallbacks) -> Unit,
    private val markDownloaded: (Song) -> Unit,
    /** 下载完成后的歌词持久化步骤，受控等待；失败只影响歌词，不影响下载结果。 */
    private val prefetchLyrics: suspend (Song) -> Unit = {},
    private val tracker: DownloadTaskTracker = DownloadTaskTracker(),
    private val notify: (String) -> Unit,
    private val runAsync: (suspend () -> Unit) -> Unit,
    private val reportFailure: (Throwable) -> Unit,
) {
    private val mutex = Mutex()

    fun enqueue(
        songs: List<Song>,
        qualityLevel: String? = null,
    ) {
        val batch = DownloadPolicy.batch(songs)
        if (batch.isEmpty()) {
            notify("所选歌曲已在本机")
            return
        }
        if (legacyStorageDenied()) {
            requestLegacyStoragePermission { granted ->
                when (granted) {
                    true -> enqueue(batch, qualityLevel)
                    false -> notify("请允许存储权限后再下载")
                    null -> notify("请在应用内开启存储权限后再下载")
                }
            }
            return
        }
        val added = batch.filter { tryEnqueue(DownloadPolicy.queueKey(it, qualityLevel)) }
        if (added.isEmpty()) {
            notify("所选歌曲已在下载队列中")
            return
        }
        added.forEach { song -> tracker.enqueue(DownloadPolicy.queueKey(song, qualityLevel), song) }
        notify("已排队下载 " + added.size + " 首")
        runAsync { runBatch(added, qualityLevel) }
    }

    private suspend fun preloadLyricsSafely(song: Song) {
        try {
            prefetchLyrics(song)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 歌词预取失败不影响已完成的下载，播放时仍会按需重试。
        }
    }

    private suspend fun runBatch(
        added: List<Song>,
        qualityLevel: String?,
    ) {
        var saved = 0
        var skipped = 0
        var failed = 0
        try {
            mutex.lock()
            try {
                for (song in added) {
                    val taskId = DownloadPolicy.queueKey(song, qualityLevel)
                    try {
                        if (isAlreadyStored(song, qualityLevel)) {
                            tracker.complete(taskId)
                            skipped++
                            markDownloaded(song)
                        } else {
                            tracker.stage(taskId, DownloadTaskStatusUi.Resolving)
                            val url = resolveUrl(song, qualityLevel)
                            if (url == null) {
                                tracker.complete(taskId)
                                failed++
                                continue
                            }
                            // 连接建立与封面预取期间仍属于解析阶段；首个字节进度回调会切入“下载中”。
                            val callbacks =
                                DownloadProgressCallbacks(
                                    onProgress = { downloaded, total ->
                                        tracker.progress(taskId, downloaded, total)
                                    },
                                    onFinalizing = { tracker.stage(taskId, DownloadTaskStatusUi.Finalizing) },
                                )
                            download(song, url, qualityLevel, callbacks)
                            markDownloaded(song)
                            saved++
                            tracker.stage(taskId, DownloadTaskStatusUi.SavingLyrics)
                            preloadLyricsSafely(song)
                            tracker.complete(taskId)
                        }
                    } catch (cancelled: CancellationException) {
                        tracker.complete(taskId)
                        throw cancelled
                    } catch (error: Exception) {
                        tracker.complete(taskId)
                        failed++
                        reportFailure(error)
                    }
                }
            } finally {
                mutex.unlock()
            }
            notify(DownloadPolicy.summary(saved, skipped, failed))
        } finally {
            added.forEach { song ->
                val key = DownloadPolicy.queueKey(song, qualityLevel)
                tracker.complete(key)
                dequeue(key)
            }
        }
    }
}
