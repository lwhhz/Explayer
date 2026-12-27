package com.asmusic.expressive.ui.local

import com.asmusic.expressive.ui.port.TrackUi

/**
 * 本地歌单按音频标签曲目号排序：
 * - 只使用文件内嵌标签提供的曲目号 [TrackUi.tagTrackNo]（大于 0），不使用文件名等回退曲目号；
 * - 有标签曲目号的歌曲按曲目号升序排在前面，相同曲目号保持原相对顺序；
 * - 没有标签曲目号的歌曲排在后面并保持原相对顺序；
 * - 整张歌单都没有可用的标签曲目号时返回 null，由调用方提示且不改动顺序。
 */
internal object LocalPlaylistTrackNumberSort {
    fun orderedTrackKeys(tracks: List<TrackUi>): List<String>? {
        if (tracks.none { it.tagTrackNo > 0 }) return null
        return tracks
            .withIndex()
            .sortedWith(
                compareBy(
                    { if (it.value.tagTrackNo > 0) 0 else 1 },
                    { if (it.value.tagTrackNo > 0) it.value.tagTrackNo else Int.MAX_VALUE },
                    { it.index },
                ),
            ).map { it.value.key }
    }
}
