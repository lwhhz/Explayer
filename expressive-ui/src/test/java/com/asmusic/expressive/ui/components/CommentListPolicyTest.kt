package com.asmusic.expressive.ui.components

import com.asmusic.expressive.ui.port.CommentUi
import org.junit.Assert.assertEquals
import org.junit.Test

class CommentListPolicyTest {
    private fun comment(
        id: Long,
        liked: Int,
        timeMs: Long,
    ) = CommentUi(
        id = id,
        userId = id,
        user = "听众 $id",
        content = "评论 $id",
        liked = liked,
        time = "",
        timeMs = timeMs,
    )

    @Test
    fun sortOptionsOnlyKeepHottestAndLatest() {
        assertEquals(listOf("最热", "最新"), CommentSortUi.entries.map { it.label })
    }

    @Test
    fun hottestMergesHotAndLatestWithoutDuplicatesAndSortsByLikes() {
        val hot = listOf(comment(1, liked = 20, timeMs = 10), comment(2, liked = 8, timeMs = 30))
        val latest = listOf(comment(2, liked = 8, timeMs = 30), comment(3, liked = 45, timeMs = 20))

        val visible = CommentListPolicy.visible(CommentSortUi.Hottest, hot, latest)

        assertEquals(listOf(3L, 1L, 2L), visible.map { it.id })
    }

    @Test
    fun latestSortsByPublishedTimeInsteadOfLikes() {
        val hot = listOf(comment(1, liked = 90, timeMs = 10))
        val latest = listOf(comment(1, liked = 90, timeMs = 10), comment(3, liked = 2, timeMs = 30), comment(2, liked = 10, timeMs = 20))

        val visible = CommentListPolicy.visible(CommentSortUi.Latest, hot, latest)

        assertEquals(listOf(3L, 2L, 1L), visible.map { it.id })
    }

    @Test
    fun switchingBackToHottestDoesNotKeepLatestOrder() {
        val hot = listOf(comment(1, liked = 20, timeMs = 10))
        val latest = listOf(comment(1, liked = 20, timeMs = 10), comment(2, liked = 3, timeMs = 30))

        val latestOrder = CommentListPolicy.visible(CommentSortUi.Latest, hot, latest).map { it.id }
        val hottestOrder = CommentListPolicy.visible(CommentSortUi.Hottest, hot, latest).map { it.id }

        assertEquals(listOf(2L, 1L), latestOrder)
        assertEquals(listOf(1L, 2L), hottestOrder)
    }
}
