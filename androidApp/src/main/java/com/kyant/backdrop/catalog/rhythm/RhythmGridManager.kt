package com.kyant.backdrop.catalog.rhythm

import android.content.Context
import android.net.Uri
import android.util.Log
import com.asmusic.expressive.ui.audio.RhythmGrid
import com.kyant.backdrop.catalog.CachedAudioExport
import com.kyant.backdrop.catalog.MusicPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 预分析请求：本地 / 已下载文件用 URI + 文件指纹，播放缓存用完整缓存条目的导出描述。 */
internal data class RhythmGridRequest(
    val songId: Long,
    val cacheUri: String,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val durationMs: Long,
    val fileUri: Uri? = null,
    val cacheExport: CachedAudioExport? = null,
    val label: String = "",
)

/** 当前曲目可用的离线网格；[key] 对应磁盘缓存键，[songId] 防止切歌瞬间误用上一首。 */
internal data class ActiveRhythmGrid(
    val key: String,
    val songId: Long,
    val grid: RhythmGrid,
)

/**
 * 离线节拍预分析管理器（应用级，由 MusicRuntime 持有）：
 * 1. [prepare] 在切歌 / 音频信息刷新时调用，按当前曲目计算缓存键并取消上一首未完成的分析；
 * 2. 后台 IO 依次查内存 → 查磁盘 → 解码 + Essentia 分析 → 校验并落盘；同一时刻只跑一个分析任务；
 * 3. UI 线程在音频帧采样里读取 [active]：有网格就用离线拍点，无网格 / 分析失败则实时节拍钟回退。
 *
 * 所有失败（无原生库、曲目过长、解码失败、分析超时 / 异常）只记 `ASMusicRhythm` 日志并保持
 * [active] 为空，不阻塞播放，不影响实时分析链路。
 */
internal class RhythmGridManager(
    context: Context,
    private val player: MusicPlayer?,
    private val store: RhythmGridStore = RhythmGridStore(File(context.filesDir, RhythmGridStore.ROOT_DIR_NAME)),
    private val analyzerFactory: () -> OfflineRhythmAnalyzer = { OfflineRhythmAnalyzer(context) },
) {
    private val appContext = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val lock = Any()

    private val analysisMutex = Mutex()

    private val memoryCache = ConcurrentHashMap<String, RhythmGrid>()

    private val analyzer: OfflineRhythmAnalyzer? by lazy {
        if (EssentiaRhythmBridge.isAvailable) analyzerFactory() else null
    }

    private val tempDir = File(appContext.cacheDir, "rhythm_tmp")

    @Volatile
    private var requestedKey: String? = null

    @Volatile
    private var activeGrid: ActiveRhythmGrid? = null

    private var currentJob: Job? = null

    /** UI 线程读取：当前曲目已就绪的离线网格；无网格或未就绪返回 null（回退实时节拍钟）。 */
    val active: ActiveRhythmGrid?
        get() = activeGrid

    init {
        scope.launch {
            runCatching { store.prune() }
            if (!EssentiaRhythmBridge.isAvailable) {
                Log.d(TAG, "offline fallback: libessentia_rhythm unavailable")
            }
        }
    }

    /** 切歌 / 音频信息刷新时调用；相同缓存键直接忽略，不重复排队。 */
    fun prepare(request: RhythmGridRequest?) {
        synchronized(lock) {
            if (request == null) {
                requestedKey = null
                activeGrid = null
                currentJob?.cancel()
                currentJob = null
                return
            }
            val key = store.keyFor(request.cacheUri, request.sizeBytes, request.modifiedMs)
            if (key == requestedKey) return
            requestedKey = key
            activeGrid = null
            currentJob?.cancel()
            val memoryHit = memoryCache[key]
            if (memoryHit != null) {
                activeGrid = ActiveRhythmGrid(key, request.songId, memoryHit)
                Log.d(
                    TAG,
                    "offline grid ready song=${request.songId} source=memory bpm=${memoryHit.bpm} " +
                        "beats=${memoryHit.beatTimesMs.size} confidence=${memoryHit.confidence} costMs=0",
                )
                currentJob = null
                return
            }
            currentJob = scope.launch { loadOrAnalyze(key, request) }
        }
    }

    private suspend fun loadOrAnalyze(
        key: String,
        request: RhythmGridRequest,
    ) {
        val startNs = System.nanoTime()
        val cached = runCatching { store.read(key) }.getOrNull()
        if (cached != null) {
            memoryCache[key] = cached
            publishIfCurrent(key, request.songId, cached, source = "disk", startNs = startNs)
            return
        }
        val grid =
            analysisMutex.withLock {
                if (!isActiveRequest(key)) return@withLock null
                Log.d(
                    TAG,
                    "offline analyze start song=${request.songId} kind=${if (request.cacheExport != null) "cache" else "file"} " +
                        "durationMs=${request.durationMs}",
                )
                analyzeNow(key, request)
            } ?: return
        if (!isActiveRequest(key)) return
        runCatching { store.write(key, grid) }
        remember(key, grid)
        publishIfCurrent(key, request.songId, grid, source = "essentia", startNs = startNs)
    }

    private suspend fun analyzeNow(
        key: String,
        request: RhythmGridRequest,
    ): RhythmGrid? {
        val currentAnalyzer =
            analyzer ?: run {
                Log.d(TAG, "offline fallback song=${request.songId} reason=library_unavailable")
                return null
            }
        return try {
            if (!isActiveRequest(key)) return null
            if (request.cacheExport != null) {
                val tempFile = File(tempDir, "rhythm_${key.take(16)}.audio")
                try {
                    if (!tempDir.exists()) tempDir.mkdirs()
                    val copied = player?.copyCachedAudio(request.cacheExport, tempFile) ?: false
                    if (!copied) throw RhythmDecodeException("cache export failed")
                    if (!isActiveRequest(key)) return null
                    currentAnalyzer.analyzeFile(tempFile, request.durationMs) { !isActiveRequest(key) }
                } finally {
                    runCatching { tempFile.delete() }
                }
            } else {
                val uri = request.fileUri ?: throw RhythmDecodeException("missing audio uri")
                currentAnalyzer.analyzeUri(uri, request.durationMs) { !isActiveRequest(key) }
            }
        } catch (cancelled: RhythmAnalysisCancelledException) {
            Log.d(TAG, "offline cancelled song=${request.songId}")
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.d(
                TAG,
                "offline fallback song=${request.songId} reason=${error.javaClass.simpleName}:${error.message}",
            )
            null
        }
    }

    private fun publishIfCurrent(
        key: String,
        songId: Long,
        grid: RhythmGrid,
        source: String,
        startNs: Long,
    ) {
        synchronized(lock) {
            if (requestedKey != key) return
            activeGrid = ActiveRhythmGrid(key, songId, grid)
        }
        val costMs = (System.nanoTime() - startNs) / 1_000_000L
        Log.d(
            TAG,
            "offline grid ready song=$songId source=$source bpm=${grid.bpm} beats=${grid.beatTimesMs.size} " +
                "confidence=${grid.confidence} durationMs=${grid.durationMs} costMs=$costMs",
        )
    }

    private fun remember(
        key: String,
        grid: RhythmGrid,
    ) {
        if (memoryCache.size >= MAX_MEMORY_GRIDS && !memoryCache.containsKey(key)) {
            memoryCache.keys.firstOrNull()?.let(memoryCache::remove)
        }
        memoryCache[key] = grid
    }

    private fun isActiveRequest(key: String): Boolean = requestedKey == key && scope.isActive

    /** 释放管理器：取消分析任务并清空内存缓存（不删除已落盘网格）。 */
    fun release() {
        synchronized(lock) {
            requestedKey = null
            activeGrid = null
            currentJob?.cancel()
            currentJob = null
            memoryCache.clear()
        }
        scope.cancel()
    }

    private companion object {
        const val TAG = "ASMusicRhythm"

        const val MAX_MEMORY_GRIDS = 32
    }
}
