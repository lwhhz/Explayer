package com.asmusic.expressive.ui.components

import com.asmusic.expressive.ui.port.CommentUi

/** 评论排序：推荐与最热共用同一评论源，因此只保留「最热」与「最新」。 */
internal enum class CommentSortUi(
    val label: String,
) {
    Hottest("最热"),
    Latest("最新"),
}

/** 评论区排序的纯逻辑，便于单测覆盖切换排序后的顺序与去重。 */
internal object CommentListPolicy {
    fun visible(
        sort: CommentSortUi,
        hot: List<CommentUi>,
        latest: List<CommentUi>,
    ): List<CommentUi> =
        when (sort) {
            CommentSortUi.Hottest -> {
                (hot + latest)
                    .distinctBy { it.id }
                    .sortedWith(compareByDescending<CommentUi> { it.liked }.thenByDescending { it.timeMs })
            }

            CommentSortUi.Latest -> {
                latest
                    .distinctBy { it.id }
                    .sortedWith(compareByDescending<CommentUi> { it.timeMs }.thenByDescending { it.liked })
            }
        }
}
