package com.asmusic.expressive.ui

import com.asmusic.expressive.ui.port.ArtistUi
import com.asmusic.expressive.ui.port.FakeMusicState
import com.asmusic.expressive.ui.port.LibraryPort
import com.asmusic.expressive.ui.port.OnlinePlaylistWithTracksResultUi
import com.asmusic.expressive.ui.port.TrackUi
import com.asmusic.expressive.ui.port.fakePorts
import com.asmusic.expressive.ui.registry.ArtistActionTarget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistPlaylistCollectionTest {
    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private fun neteaseTracks(seed: FakeMusicState): List<TrackUi> =
        seed.tracks.mapIndexed { index, track ->
            track.copy(
                key = "wy:${100 + index}",
                platformId = "wy",
                platformLabel = "网易云音乐",
            )
        }

    private fun target(
        name: String = "林间电台",
        tracks: List<TrackUi> = emptyList(),
        loggedIn: Boolean = true,
    ) = ArtistActionTarget(
        artist = ArtistUi(id = 7L, name = name),
        tracks = tracks,
        loggedInPlatformIds = if (loggedIn) setOf("wy") else emptySet(),
    )

    @Test
    fun collectArtistPlaylistCreatesNamedPlaylistAndReportsCollectedCount() {
        val seed = FakeMusicState()
        val tracks = neteaseTracks(seed)
        val controller = AppController(fakePorts(seed), newScope())

        controller.collectArtistPlaylist(target(tracks = tracks))

        val playlist = seed.onlinePlaylists.lastOrNull()
        assertNotNull(playlist)
        assertEquals("林间电台", playlist?.name)
        assertEquals(tracks.map { it.key }, playlist?.tracks?.map { it.key })
        assertEquals(listOf("林间电台" to tracks.map { it.key }), seed.onlineCreateWithTracksCalls)
        assertEquals(
            "已收藏歌单《林间电台》，收录 ${tracks.size} 首歌曲",
            controller.state.value.message,
        )
    }

    @Test
    fun duplicateInFlightCollectionForSameArtistCreatesOnlyOnce() {
        val seed = FakeMusicState()
        val tracks = neteaseTracks(seed)
        val base = fakePorts(seed)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val gatedLibrary =
            object : LibraryPort by base.library {
                override suspend fun createOnlinePlaylistWithTracks(
                    name: String,
                    tracks: List<TrackUi>,
                ): OnlinePlaylistWithTracksResultUi {
                    calls++
                    gate.await()
                    return base.library.createOnlinePlaylistWithTracks(name, tracks)
                }
            }
        val controller = AppController(base.copy(library = gatedLibrary), newScope())
        val actionTarget = target(tracks = tracks)

        controller.collectArtistPlaylist(actionTarget)
        controller.collectArtistPlaylist(actionTarget)
        assertEquals(1, calls)

        gate.complete(Unit)
        assertEquals(1, calls)
        assertEquals(1, seed.onlinePlaylists.count { it.name == "林间电台" })
        assertEquals("已收藏歌单《林间电台》，收录 ${tracks.size} 首歌曲", controller.state.value.message)
    }

    @Test
    fun collectArtistPlaylistShowsActionableMessagesForNoTracksFailuresAndPartialAdd() {
        val noTracksSeed = FakeMusicState()
        val noTracksController = AppController(fakePorts(noTracksSeed), newScope())
        noTracksController.collectArtistPlaylist(target(tracks = emptyList()))
        assertEquals("这位歌手暂无可收藏的网易云歌曲", noTracksController.state.value.message)
        assertTrue(noTracksSeed.onlinePlaylists.isEmpty())

        val loggedOutSeed = FakeMusicState()
        loggedOutSeed.session.value = loggedOutSeed.session.value.copy(loggedIn = false)
        val loggedOutController = AppController(fakePorts(loggedOutSeed), newScope())
        loggedOutController.collectArtistPlaylist(target(tracks = neteaseTracks(loggedOutSeed)))
        assertEquals("请先登录网易云音乐账号后再收藏歌单", loggedOutController.state.value.message)

        val createFailedSeed = FakeMusicState().apply { onlineWriteSucceeds = false }
        val createFailedController = AppController(fakePorts(createFailedSeed), newScope())
        createFailedController.collectArtistPlaylist(target(tracks = neteaseTracks(createFailedSeed)))
        assertEquals("创建网易云歌单失败，请检查网络或稍后重试", createFailedController.state.value.message)

        val addFailedSeed = FakeMusicState().apply { onlineBatchAddFails = true }
        val addFailedController = AppController(fakePorts(addFailedSeed), newScope())
        addFailedController.collectArtistPlaylist(target(tracks = neteaseTracks(addFailedSeed)))
        assertEquals(
            "已创建歌单《林间电台》，但歌曲添加失败，请检查网络后重试",
            addFailedController.state.value.message,
        )
        assertEquals(1, addFailedSeed.onlinePlaylists.size)
    }
}
