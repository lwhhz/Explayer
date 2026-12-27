package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.Song

/**
 * 心动模式在「我喜欢的音乐」中的位置策略（纯逻辑，便于单测）：
 * - 进入时若正在播放喜欢歌单里的第 N 首，红心老歌从其后一首开始循环；
 *   不在喜欢歌单中则从第 0 首开始；
 * - 退出时以本次心动模式最后实际播放过的喜欢歌曲为队列索引，让后续正常播放从它之后继续；
 *   没有播放记录时再回落到当前歌曲（若它在喜欢歌单中），最后才回到第 0 首。
 */
internal object HeartModeAnchorPolicy {
    fun entryCursor(
        liked: List<Song>,
        entrySongId: Long?,
    ): Int {
        if (liked.isEmpty()) return 0
        val index = liked.indexOfFirst { it.id == entrySongId }
        return if (index >= 0) (index + 1) % liked.size else 0
    }

    fun exitIndex(
        liked: List<Song>,
        currentSongId: Long?,
        lastPlayedLikedId: Long?,
    ): Int {
        if (liked.isEmpty()) return 0
        liked.indexOfFirst { it.id == lastPlayedLikedId }.takeIf { it >= 0 }?.let { return it }
        liked.indexOfFirst { it.id == currentSongId }.takeIf { it >= 0 }?.let { return it }
        return 0
    }

    fun savedIndex(
        saved: List<Song>,
        savedIndex: Int,
    ): Int {
        if (saved.isEmpty()) return 0
        return savedIndex.coerceIn(0, saved.lastIndex)
    }
}
