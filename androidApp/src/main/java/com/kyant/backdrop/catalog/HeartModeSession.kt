package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.Song

/**
 * 心动模式的进行态数据：前瞻窗口、预取池、进入前的队列快照与喜欢歌单位置。
 *
 * 从 [MusicBridgeImpl] 内的 heartStream / heartPool / heartSavedQueue / heartSavedIndex
 * 抽出的纯状态容器（不碰状态栏与播放器）：
 * - [begin]：进入心动模式时保存当前队列与索引，清空前瞻窗口与喜欢歌单游标；
 * - [offer] / [poll] / [needsFill]：前瞻窗口的入队、出队与是否需要补充；
 * - [primeLiked] / [likedCursor] / [advanceLikedCursor]：按进入时歌曲定位红心老歌起点；
 * - [recordPlayedLiked]：只在歌曲真正开始播放时记录最后播过的喜欢歌曲；
 * - [finish]：退出心动模式时清空窗口与预取池，优先返回按最后播过的喜欢歌曲对齐的
 *   喜欢歌单队列，没有喜欢列表时回落进入前快照；
 * - [leaveForNewQueue]：从歌单开始新队列时，只清空窗口、快照与锚点（保留预取池）。
 */
internal class HeartModeSession {
    /** 心动模式预取的推荐曲，避免每切一首就发一次网络请求。 */
    val pool = ArrayDeque<Song>()

    private val stream = ArrayDeque<Song>()

    /** 心动模式进入前的队列快照，用于退出时兜底恢复。 */
    var savedQueue: List<Song>? = null
        private set
    var savedIndex: Int = 0
        private set

    /** 进入心动模式时正在播放的歌曲 id；用于定位喜欢歌单起点，不影响退出快照。 */
    var entrySongId: Long? = null
        private set

    /** 本次心动模式最后实际播放过的喜欢歌曲 id；退出时以此为正常队列索引。 */
    var lastPlayedLikedId: Long? = null
        private set

    private var likedCursor: Int? = null
    private var likedCursorInitialized: Boolean = false

    data class Restored(
        val queue: List<Song>,
        val index: Int,
    )

    fun begin(
        queue: List<Song>,
        index: Int,
        entrySongId: Long? = null,
    ) {
        savedQueue = queue
        savedIndex = index
        this.entrySongId = entrySongId
        lastPlayedLikedId = null
        resetLikedCursor()
        stream.clear()
    }

    /** 冷启动恢复播放快照时，还原进入心动模式前的队列快照与已记录的喜欢歌曲。 */
    fun restoreSnapshot(
        queue: List<Song>,
        index: Int,
        lastPlayedLikedId: Long? = null,
    ) {
        savedQueue = queue.takeIf { it.isNotEmpty() }
        savedIndex = index
        entrySongId = null
        this.lastPlayedLikedId = lastPlayedLikedId
        resetLikedCursor()
        stream.clear()
    }

    fun offer(song: Song) {
        stream.addLast(song)
    }

    fun poll(): Song? = stream.removeFirstOrNull()

    fun peekHead(): Song? = stream.firstOrNull()

    fun needsFill(target: Int): Boolean = stream.size < target

    fun streamContains(id: Long): Boolean = stream.any { it.id == id }

    fun streamTailId(): Long? = stream.lastOrNull()?.id

    /**
     * 喜欢列表可用后初始化游标，并把进入时正在播放的喜欢歌曲计入“最后播过”；
     * 冷启动没有进入歌曲时以最近播过的喜欢歌曲或当前歌曲定位。
     */
    fun primeLiked(
        liked: List<Song>,
        fallbackSongId: Long? = null,
    ) {
        if (liked.isEmpty()) return
        if (lastPlayedLikedId == null) {
            val entryCandidate = entrySongId ?: fallbackSongId
            if (entryCandidate != null && liked.any { it.id == entryCandidate }) {
                lastPlayedLikedId = entryCandidate
            }
        }
        if (!likedCursorInitialized) {
            val anchor = entrySongId ?: lastPlayedLikedId ?: fallbackSongId
            likedCursor = HeartModeAnchorPolicy.entryCursor(liked, anchor)
            likedCursorInitialized = true
        }
    }

    fun likedCursor(liked: List<Song>): Int {
        if (liked.isEmpty()) return 0
        primeLiked(liked)
        return (likedCursor ?: 0).coerceIn(0, liked.lastIndex)
    }

    fun advanceLikedCursor(
        liked: List<Song>,
        pickedIndex: Int,
    ) {
        if (liked.isEmpty()) {
            likedCursor = 0
            return
        }
        likedCursor = (pickedIndex + 1) % liked.size
        likedCursorInitialized = true
    }

    fun recordPlayedLiked(
        song: Song,
        liked: List<Song>,
    ) {
        if (liked.any { it.id == song.id }) {
            lastPlayedLikedId = song.id
        }
    }

    /**
     * 结束心动模式：喜欢列表可用时返回喜欢歌单队列，索引锚定到最后播过的喜欢歌曲；
     * 喜欢列表暂时不可用时回落进入前快照，避免队列丢失。
     */
    fun finish(
        liked: List<Song>,
        currentSongId: Long?,
    ): Restored? {
        val saved = savedQueue
        val result =
            when {
                liked.isNotEmpty() -> {
                    Restored(
                        queue = liked,
                        index = HeartModeAnchorPolicy.exitIndex(liked, currentSongId, lastPlayedLikedId),
                    )
                }

                !saved.isNullOrEmpty() -> {
                    Restored(
                        queue = saved,
                        index = HeartModeAnchorPolicy.savedIndex(saved, savedIndex),
                    )
                }

                else -> {
                    null
                }
            }
        stream.clear()
        pool.clear()
        savedQueue = null
        savedIndex = 0
        entrySongId = null
        lastPlayedLikedId = null
        resetLikedCursor()
        return result
    }

    fun leaveForNewQueue() {
        stream.clear()
        savedQueue = null
        savedIndex = 0
        entrySongId = null
        lastPlayedLikedId = null
        resetLikedCursor()
    }

    private fun resetLikedCursor() {
        likedCursor = null
        likedCursorInitialized = false
    }
}
