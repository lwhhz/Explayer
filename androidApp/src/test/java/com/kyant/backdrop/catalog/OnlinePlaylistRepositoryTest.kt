package com.kyant.backdrop.catalog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlinePlaylistRepositoryTest {
    private class Recorder {
        var loggedIn = true
        var createId: Long? = 11L
        var deleteOk = true
        var addOk = true
        var removeOk = true
        var reorderOk = true
        var subscribeOk = true
        var subscribed: Boolean? = false
        val createdNames = mutableListOf<String>()
        val deletedIds = mutableListOf<Long>()
        val added = mutableListOf<Pair<Long, Long>>()
        val batchAdded = mutableListOf<Pair<Long, List<Long>>>()
        var batchAddHandler: (Long, List<Long>) -> Boolean = { _, _ -> true }
        val removed = mutableListOf<Pair<Long, Long>>()
        val reordered = mutableListOf<Pair<Long, List<Long>>>()
        val subscribeCalls = mutableListOf<Pair<Long, Boolean>>()
        val invalidatedPlaylists = mutableListOf<Long>()
        var personalInvalidations = 0
        var subscribedLookups = mutableListOf<Long>()

        fun repository(): OnlinePlaylistRepository =
            OnlinePlaylistRepository(
                loggedIn = { loggedIn },
                createPlaylistInCloud = { name ->
                    createdNames += name
                    createId
                },
                deletePlaylistInCloud = { playlistId ->
                    deletedIds += playlistId
                    deleteOk
                },
                addSongInCloud = { playlistId, songId ->
                    added += playlistId to songId
                    addOk
                },
                addSongsInCloud = { playlistId, songIds ->
                    batchAdded += playlistId to songIds
                    batchAddHandler(playlistId, songIds)
                },
                removeSongInCloud = { playlistId, songId ->
                    removed += playlistId to songId
                    removeOk
                },
                reorderSongsInCloud = { playlistId, ids ->
                    reordered += playlistId to ids
                    reorderOk
                },
                setSubscribedInCloud = { playlistId, subscribe ->
                    subscribeCalls += playlistId to subscribe
                    subscribeOk
                },
                fetchSubscribed = { playlistId ->
                    subscribedLookups += playlistId
                    subscribed
                },
                invalidatePlaylist = { playlistId -> invalidatedPlaylists += playlistId },
                invalidatePersonalPlaylists = { personalInvalidations++ },
            )
    }

    @Test
    fun loggedOutOperationsAreRejectedWithoutCallingCloud() =
        runBlocking {
            val recorder = Recorder().apply { loggedIn = false }
            val repository = recorder.repository()

            assertNull(repository.create(" 云端歌单 "))
            assertFalse(repository.delete(11L))
            assertFalse(repository.addSong(11L, 101L))
            assertFalse(repository.removeSong(11L, 101L))
            assertFalse(repository.reorder(11L, listOf(101L, 102L)))
            assertFalse(repository.setSubscribed(11L, true))
            assertNull(repository.subscribed(11L))

            assertTrue(recorder.createdNames.isEmpty())
            assertTrue(recorder.deletedIds.isEmpty())
            assertTrue(recorder.added.isEmpty())
            assertTrue(recorder.removed.isEmpty())
            assertTrue(recorder.reordered.isEmpty())
            assertTrue(recorder.subscribeCalls.isEmpty())
            assertTrue(recorder.invalidatedPlaylists.isEmpty())
            assertEquals(0, recorder.personalInvalidations)
        }

    @Test
    fun createWithSongsRejectsLoggedOutBlankAndEmptyWithoutCallingCloud() =
        runBlocking {
            val recorder = Recorder().apply { loggedIn = false }
            val repository = recorder.repository()
            assertEquals(CreateWithSongsResult.NotLoggedIn, repository.createWithSongs("歌手", listOf(1L, 2L)))
            assertTrue(recorder.createdNames.isEmpty())
            assertTrue(recorder.batchAdded.isEmpty())

            recorder.loggedIn = true
            assertEquals(CreateWithSongsResult.Invalid, repository.createWithSongs("   ", listOf(1L)))
            assertEquals(CreateWithSongsResult.Invalid, repository.createWithSongs("歌手", listOf(0L, -2L)))
            assertTrue(recorder.createdNames.isEmpty())
            assertTrue(recorder.batchAdded.isEmpty())
        }

    @Test
    fun createWithSongsCreatesThenAddsDeduplicatedSongsAndInvalidates() =
        runBlocking {
            val recorder = Recorder()
            val repository = recorder.repository()

            val result = repository.createWithSongs(" 收藏歌手 ", listOf(3L, 0L, 3L, -1L, 4L))

            assertEquals(CreateWithSongsResult.Created(11L, requestedCount = 2, addedCount = 2), result)
            assertEquals(listOf("收藏歌手"), recorder.createdNames)
            assertEquals(listOf(11L to listOf(4L, 3L)), recorder.batchAdded)
            assertEquals(1, recorder.personalInvalidations)
            assertEquals(listOf(11L), recorder.invalidatedPlaylists)
        }

    @Test
    fun createWithSongsReturnsCreateFailedWhenCloudCreateFails() =
        runBlocking {
            val recorder = Recorder().apply { createId = null }
            val repository = recorder.repository()

            assertEquals(CreateWithSongsResult.CreateFailed, repository.createWithSongs("歌手", listOf(1L, 2L)))

            assertTrue(recorder.createdNames.isNotEmpty())
            assertTrue(recorder.batchAdded.isEmpty())
            assertEquals(0, recorder.personalInvalidations)
            assertTrue(recorder.invalidatedPlaylists.isEmpty())
        }

    @Test
    fun createWithSongsChunksLargeRequestsAndReportsPartialOrZeroAddedCount() =
        runBlocking {
            val recorder = Recorder()
            recorder.batchAddHandler = { _, chunk -> chunk.size == 50 }
            val repository = recorder.repository()
            val ids = (1L..150L).toList()

            val partial = repository.createWithSongs("歌手", ids)

            assertEquals(CreateWithSongsResult.Created(11L, requestedCount = 150, addedCount = 50), partial)
            assertEquals(listOf(100, 50), recorder.batchAdded.map { it.second.size })
            assertEquals(listOf(11L), recorder.invalidatedPlaylists)

            val failedRecorder = Recorder().apply { batchAddHandler = { _, _ -> false } }
            val failed = failedRecorder.repository().createWithSongs("歌手", listOf(1L, 2L))
            assertEquals(CreateWithSongsResult.Created(11L, requestedCount = 2, addedCount = 0), failed)
            assertEquals(listOf(11L), failedRecorder.invalidatedPlaylists)
        }

    @Test
    fun createTrimsNameInvalidatesPersonalListAndRejectsBlank() =
        runBlocking {
            val recorder = Recorder()
            val repository = recorder.repository()

            assertEquals(11L, repository.create(" 云端歌单 "))
            assertEquals(listOf("云端歌单"), recorder.createdNames)
            assertEquals(1, recorder.personalInvalidations)

            assertNull(repository.create("   "))
            assertEquals(listOf("云端歌单"), recorder.createdNames)
        }

    @Test
    fun addRemoveReorderInvalidatePlaylistCacheOnlyOnSuccess() =
        runBlocking {
            val recorder = Recorder()
            val repository = recorder.repository()

            assertTrue(repository.addSong(11L, 101L))
            assertEquals(listOf(11L to 101L), recorder.added)
            assertEquals(listOf(11L), recorder.invalidatedPlaylists)

            recorder.addOk = false
            assertFalse(repository.addSong(11L, 102L))
            assertEquals(1, recorder.invalidatedPlaylists.size)

            assertTrue(repository.removeSong(11L, 101L))
            assertEquals(listOf(11L to 101L), recorder.removed)
            assertEquals(2, recorder.invalidatedPlaylists.size)

            assertFalse(repository.reorder(11L, emptyList()))
            assertFalse(repository.reorder(11L, listOf(101L, 0L)))
            assertTrue(recorder.reordered.isEmpty())

            assertTrue(repository.reorder(11L, listOf(103L, 102L)))
            assertEquals(listOf(11L to listOf(103L, 102L)), recorder.reordered)
            assertEquals(3, recorder.invalidatedPlaylists.size)

            recorder.reorderOk = false
            assertFalse(repository.reorder(11L, listOf(102L, 103L)))
            assertEquals(3, recorder.invalidatedPlaylists.size)
        }

    @Test
    fun subscribeInvalidatesPlaylistAndPersonalListOnlyOnSuccess() =
        runBlocking {
            val recorder = Recorder()
            val repository = recorder.repository()

            assertTrue(repository.setSubscribed(77L, true))
            assertEquals(listOf(77L to true), recorder.subscribeCalls)
            assertEquals(listOf(77L), recorder.invalidatedPlaylists)
            assertEquals(1, recorder.personalInvalidations)

            recorder.subscribeOk = false
            assertFalse(repository.setSubscribed(77L, false))
            assertEquals(listOf(77L), recorder.invalidatedPlaylists)
            assertEquals(1, recorder.personalInvalidations)
        }

    @Test
    fun deleteRejectsInvalidIdsAndInvalidatesCachesOnlyOnSuccess() =
        runBlocking {
            val recorder = Recorder()
            val repository = recorder.repository()

            assertFalse(repository.delete(0L))
            assertTrue(recorder.deletedIds.isEmpty())

            assertTrue(repository.delete(11L))
            assertEquals(listOf(11L), recorder.deletedIds)
            assertEquals(listOf(11L), recorder.invalidatedPlaylists)
            assertEquals(1, recorder.personalInvalidations)

            recorder.deleteOk = false
            assertFalse(repository.delete(11L))
            assertEquals(listOf(11L, 11L), recorder.deletedIds)
            assertEquals(listOf(11L), recorder.invalidatedPlaylists)
            assertEquals(1, recorder.personalInvalidations)
        }

    @Test
    fun subscribedLookupSkipsInvalidIdAndReturnsCloudValue() =
        runBlocking {
            val recorder = Recorder().apply { subscribed = true }
            val repository = recorder.repository()

            assertEquals(true, repository.subscribed(77L))
            assertNull(repository.subscribed(0L))
            assertEquals(listOf(77L), recorder.subscribedLookups)
        }
}
