package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartModeSessionTest {
    private fun song(id: Long) = Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 200_000L)

    private val liked = listOf(song(10), song(20), song(30), song(40))

    @Test
    fun entryCursorStartsAfterEntryLikedSongAndWraps() {
        assertEquals(2, HeartModeAnchorPolicy.entryCursor(liked, entrySongId = 20))
        assertEquals(0, HeartModeAnchorPolicy.entryCursor(liked, entrySongId = 40))
        assertEquals(0, HeartModeAnchorPolicy.entryCursor(liked, entrySongId = 999))
        assertEquals(0, HeartModeAnchorPolicy.entryCursor(emptyList(), entrySongId = 20))
    }

    @Test
    fun primeLikedRecordsEntrySongAndLocatesNextOldSong() {
        val session = HeartModeSession()
        session.begin(queue = liked, index = 1, entrySongId = 20)

        session.primeLiked(liked)

        assertEquals(20L, session.lastPlayedLikedId)
        assertEquals(2, session.likedCursor(liked))
    }

    @Test
    fun nextLikedCursorAdvancesAndWrapsAfterPick() {
        val session = HeartModeSession()
        session.begin(queue = liked, index = 1, entrySongId = 20)
        session.primeLiked(liked)
        val picked = session.likedCursor(liked)
        assertEquals(2, picked)

        session.advanceLikedCursor(liked, picked)

        assertEquals(3, session.likedCursor(liked))
        session.advanceLikedCursor(liked, pickedIndex = 3)
        assertEquals(0, session.likedCursor(liked))
    }

    @Test
    fun exitAnchorsQueueToLastPlayedLikedNotEntryStart() {
        val session = HeartModeSession()
        session.begin(queue = listOf(song(77), song(88)), index = 0, entrySongId = 20)
        session.primeLiked(liked)
        session.recordPlayedLiked(song(40), liked)

        val restored = session.finish(liked, currentSongId = 999)!!

        assertEquals(liked, restored.queue)
        assertEquals(3, restored.index)
        assertNull(session.lastPlayedLikedId)
    }

    @Test
    fun exitAnchorsToCurrentLikedSongWhenNoPlayedRecordExists() {
        val session = HeartModeSession()
        session.begin(queue = listOf(song(77)), index = 0, entrySongId = null)

        val restored = session.finish(liked, currentSongId = 30)!!

        assertEquals(liked, restored.queue)
        assertEquals(2, restored.index)
    }

    @Test
    fun exitFallsBackToLikedStartThenSavedSnapshot() {
        val session = HeartModeSession()
        session.begin(queue = listOf(song(10), song(20)), index = 1, entrySongId = null)
        val start = session.finish(liked, currentSongId = 999)!!
        assertEquals(0, start.index)

        val savedSession = HeartModeSession()
        savedSession.begin(queue = listOf(song(10), song(20)), index = 1, entrySongId = 20)
        val saved = savedSession.finish(emptyList(), currentSongId = 999)!!
        assertEquals(listOf(10L, 20L), saved.queue.map { it.id })
        assertEquals(1, saved.index)
    }

    @Test
    fun restoredSnapshotKeepsLastPlayedLikedForExit() {
        val session = HeartModeSession()
        session.restoreSnapshot(queue = liked, index = 1, lastPlayedLikedId = 30)

        val restored = session.finish(liked, currentSongId = 999)!!

        assertEquals(liked, restored.queue)
        assertEquals(2, restored.index)
    }

    @Test
    fun leaveForNewQueueClearsAnchorAndSnapshot() {
        val session = HeartModeSession()
        session.begin(queue = liked, index = 2, entrySongId = 20)
        session.primeLiked(liked)
        session.recordPlayedLiked(song(30), liked)

        session.leaveForNewQueue()

        assertNull(session.savedQueue)
        assertNull(session.entrySongId)
        assertNull(session.lastPlayedLikedId)
        assertNull(session.finish(emptyList(), currentSongId = 30))
    }

    @Test
    fun snapshotCodecRoundTripsHeartLastPlayedLikedId() {
        val current = song(999)
        val snapshot =
            PlaybackSnapshot(
                currentSong = current,
                queue = listOf(current),
                queueIndex = 0,
                playMode = PlayMode.LoopAll,
                positionMs = 12_000L,
                source =
                    PlaybackSourceContext(
                        heartMode = true,
                        heartSavedQueue = liked,
                        heartSavedIndex = 1,
                        heartLastPlayedLikedId = 30L,
                    ),
            )

        val decoded = PlaybackSnapshotCodec.decode(PlaybackSnapshotCodec.encode(snapshot))!!

        assertTrue(decoded.source.heartMode)
        assertEquals(listOf(10L, 20L, 30L, 40L), decoded.source.heartSavedQueue.map { it.id })
        assertEquals(1, decoded.source.heartSavedIndex)
        assertEquals(30L, decoded.source.heartLastPlayedLikedId)
    }
}
