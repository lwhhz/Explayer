package com.asmusic.expressive.ui.local

import com.asmusic.expressive.ui.port.TrackUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalPlaylistTrackNumberSortTest {
    @Test
    fun sortsTaggedTracksByTagNumberAndKeepsUntaggedTracksAfterwardsInOriginalOrder() {
        val tracks =
            listOf(
                track("untagged-1"),
                track("three-a", tagTrackNo = 3),
                track("untagged-2"),
                track("one", tagTrackNo = 1),
                track("three-b", tagTrackNo = 3),
                track("two", tagTrackNo = 2),
            )

        assertEquals(
            listOf("one", "two", "three-a", "three-b", "untagged-1", "untagged-2"),
            LocalPlaylistTrackNumberSort.orderedTrackKeys(tracks),
        )
    }

    @Test
    fun ignoresFallbackTrackNoWhenTagHasNoTrackNumber() {
        val tracks =
            listOf(
                track("three-from-file", trackNo = 3),
                track("first-from-file", trackNo = 1),
                track("two-from-file", trackNo = 2),
            )

        assertNull(LocalPlaylistTrackNumberSort.orderedTrackKeys(tracks))
    }

    @Test
    fun returnsNullForEmptyPlaylist() {
        assertNull(LocalPlaylistTrackNumberSort.orderedTrackKeys(emptyList()))
    }

    private fun track(
        key: String,
        trackNo: Int = 0,
        tagTrackNo: Int = 0,
    ): TrackUi =
        TrackUi(
            key = key,
            title = key,
            artist = "未知艺人",
            trackNo = trackNo,
            tagTrackNo = tagTrackNo,
        )
}
