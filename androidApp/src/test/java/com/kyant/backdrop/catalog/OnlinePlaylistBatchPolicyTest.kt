package com.kyant.backdrop.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlinePlaylistBatchPolicyTest {
    @Test
    fun sanitizeFiltersNonPositiveAndDeduplicatesPreservingOrder() {
        assertEquals(
            listOf(30L, 10L, 20L),
            OnlinePlaylistBatchPolicy.sanitize(listOf(30L, 0L, 10L, -5L, 30L, 20L, 10L)),
        )
        assertEquals(emptyList<Long>(), OnlinePlaylistBatchPolicy.sanitize(listOf(0L, -1L)))
    }

    @Test
    fun cloudAddOrderReversesSanitizedIdsSoCloudOrderMatchesCaller() {
        assertEquals(
            listOf(20L, 10L, 30L),
            OnlinePlaylistBatchPolicy.cloudAddOrder(listOf(30L, 0L, 10L, 30L, 20L)),
        )
        assertEquals(emptyList<Long>(), OnlinePlaylistBatchPolicy.cloudAddOrder(listOf(0L, -1L)))
    }

    @Test
    fun chunksSplitsSanitizedIdsByBatchSizeAndKeepsTail() {
        val ids = (1L..205L).map { if (it % 2L == 0L) 0L else it }

        val chunks = OnlinePlaylistBatchPolicy.chunks(ids, batchSize = 50)

        assertEquals(3, chunks.size)
        assertEquals(50, chunks[0].size)
        assertEquals(50, chunks[1].size)
        assertEquals(3, chunks[2].size)
        assertEquals(ids.filter { it > 0L }.distinct(), chunks.flatten())
    }

    @Test
    fun chunksCoercesNonPositiveBatchSizeAndReturnsEmptyForNoValidIds() {
        assertEquals(
            listOf(listOf(1L), listOf(2L), listOf(3L)),
            OnlinePlaylistBatchPolicy.chunks(listOf(1L, 2L, 3L), batchSize = 0),
        )
        assertEquals(emptyList<List<Long>>(), OnlinePlaylistBatchPolicy.chunks(listOf(0L, -1L)))
    }
}
