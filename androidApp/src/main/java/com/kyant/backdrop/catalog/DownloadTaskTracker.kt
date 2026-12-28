package com.kyant.backdrop.catalog

import android.os.SystemClock
import com.asmusic.expressive.ui.port.DownloadTaskStatusUi
import com.asmusic.expressive.ui.port.DownloadTaskUi
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 宿主侧的进行中下载任务跟踪器：把 [SongDownloader] 的排队、解析、传输与收尾阶段
 * 以及 [SharedMusic] 的字节进度归约为不可变 [DownloadTaskUi] 列表。
 *
 * 所有修改都在同一把锁内完成；失败 / 完成 / 取消都必须调用 [complete] 收口，避免残留假任务。
 */
internal class DownloadTaskTracker(
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val lock = Any()

    private data class SpeedSample(
        val atMs: Long,
        val bytes: Long,
    )

    private class Record(
        var task: DownloadTaskUi,
        var downloadStartedAtMs: Long? = null,
        val samples: ArrayDeque<SpeedSample> = ArrayDeque(),
    )

    private val records = LinkedHashMap<String, Record>()

    private val _tasks = MutableStateFlow<List<DownloadTaskUi>>(emptyList())
    val tasks: StateFlow<List<DownloadTaskUi>> = _tasks.asStateFlow()

    fun enqueue(
        id: String,
        song: Song,
    ) {
        synchronized(lock) {
            if (records.containsKey(id)) return
            records[id] =
                Record(
                    DownloadTaskUi(
                        id = id,
                        title = song.name.trim().ifBlank { "未知曲目" },
                        coverUrl = song.coverUrl?.trim()?.takeIf { it.isNotEmpty() },
                        status = DownloadTaskStatusUi.Queued,
                    ),
                )
            publishLocked()
        }
    }

    fun stage(
        id: String,
        status: DownloadTaskStatusUi,
    ) {
        synchronized(lock) {
            val record = records[id] ?: return
            val now = clock()
            record.task =
                when (status) {
                    DownloadTaskStatusUi.Queued,
                    DownloadTaskStatusUi.Resolving,
                    -> {
                        record.task.copy(
                            status = status,
                            downloadedBytes = 0L,
                            totalBytes = null,
                            speedBytesPerSecond = 0L,
                        )
                    }

                    DownloadTaskStatusUi.Downloading -> {
                        record.downloadStartedAtMs = now
                        record.samples.clear()
                        record.samples.addLast(SpeedSample(now, 0L))
                        record.task.copy(
                            status = status,
                            downloadedBytes = 0L,
                            totalBytes = null,
                            speedBytesPerSecond = 0L,
                        )
                    }

                    DownloadTaskStatusUi.Finalizing,
                    DownloadTaskStatusUi.SavingLyrics,
                    -> {
                        record.task.copy(
                            status = status,
                            speedBytesPerSecond = 0L,
                        )
                    }
                }
            publishLocked()
        }
    }

    fun progress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long?,
    ) {
        synchronized(lock) {
            val record = records[id] ?: return
            if (record.task.status == DownloadTaskStatusUi.Finalizing ||
                record.task.status == DownloadTaskStatusUi.SavingLyrics
            ) {
                return
            }
            val now = clock()
            val total = totalBytes?.takeIf { it > 0L }
            val bytes =
                downloadedBytes.coerceAtLeast(0L).let { value ->
                    if (total != null) value.coerceAtMost(total) else value
                }
            var startedAt = record.downloadStartedAtMs
            if (startedAt == null) {
                startedAt = now
                record.downloadStartedAtMs = now
                record.samples.clear()
                record.samples.addLast(SpeedSample(now, 0L))
            }
            if (record.samples.isEmpty()) record.samples.addLast(SpeedSample(startedAt, 0L))
            record.samples.addLast(SpeedSample(now, bytes))
            while (record.samples.size > 2 && now - record.samples.first().atMs > SPEED_WINDOW_MS) {
                record.samples.removeFirst()
            }
            val oldest = record.samples.first()
            val elapsed = now - oldest.atMs
            val instant =
                if (elapsed >= MIN_SPEED_SAMPLE_MS) {
                    (bytes - oldest.bytes).coerceAtLeast(0L) * 1000L / elapsed
                } else {
                    record.task.speedBytesPerSecond
                }
            val previous = record.task.speedBytesPerSecond
            val smoothed =
                if (previous <= 0L) {
                    instant
                } else {
                    (previous * SPEED_SMOOTHING_KEEP + instant * (1f - SPEED_SMOOTHING_KEEP)).toLong()
                }
            record.task =
                record.task.copy(
                    status = DownloadTaskStatusUi.Downloading,
                    downloadedBytes = bytes,
                    totalBytes = total ?: record.task.totalBytes,
                    speedBytesPerSecond = smoothed.coerceAtLeast(0L),
                )
            publishLocked()
        }
    }

    fun complete(id: String) {
        synchronized(lock) {
            if (records.remove(id) != null) publishLocked()
        }
    }

    private fun publishLocked() {
        _tasks.value = records.values.map { it.task }
    }

    private companion object {
        const val SPEED_WINDOW_MS = 2_500L
        const val MIN_SPEED_SAMPLE_MS = 80L
        const val SPEED_SMOOTHING_KEEP = 0.55f
    }
}
