package com.asmusic.expressive.ui

import com.asmusic.expressive.ui.port.FakeMusicState
import com.asmusic.expressive.ui.port.LibraryPort
import com.asmusic.expressive.ui.port.OnlinePlaylistDeleteResultUi
import com.asmusic.expressive.ui.port.TrackUi
import com.asmusic.expressive.ui.port.fakePorts
import com.asmusic.expressive.ui.registry.PlaylistCapabilityIds
import com.asmusic.expressive.ui.screens.toPlaylistActionTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlinePlaylistDeleteUndoTest {
    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private fun neteaseTracks(seed: FakeMusicState): List<TrackUi> =
        seed.tracks.mapIndexed { index, track ->
            track.copy(
                key = "wy:${100 + index}",
                platformId = "wy",
                platformLabel = "网易云音乐",
            )
        }

    @Test
    fun deleteOwnedOnlinePlaylistReturnsUndoAndRestoresSnapshotOrder() {
        val seed = FakeMusicState()
        val tracks = neteaseTracks(seed)
        val playlist = seed.addOnlinePlaylist("我的在线歌单", tracks = tracks)
        val controller = AppController(fakePorts(seed), newScope())
        controller.push(AppRoute.PlaylistDetail(playlist.toUi()))

        controller.deleteOnlinePlaylist(playlist.id, playlist.name)

        assertTrue(seed.onlinePlaylists.isEmpty())
        assertEquals(listOf(playlist.id), seed.onlineDeleteCalls)
        val state = controller.state.value
        assertTrue(state.backStack.isEmpty())
        assertEquals("已删除歌单《我的在线歌单》", state.message)
        val undo = requireNotNull(state.messageAction)
        assertEquals("撤销", undo.label)

        undo.onAction()

        val restored = seed.onlinePlaylists.single()
        assertEquals("我的在线歌单", restored.name)
        assertEquals(tracks.map { it.key }, restored.tracks.map { it.key })
        val restoreCall = seed.onlineRestoreCalls.single()
        assertEquals(tracks.map { it.key }, restoreCall.tracks.map { it.key })
        assertEquals("已恢复歌单《我的在线歌单》，共 ${tracks.size} 首歌曲", controller.state.value.message)
        assertNull(controller.state.value.messageAction)
    }

    @Test
    fun undoingEmptyPlaylistRecreatesItWithoutTracks() {
        val seed = FakeMusicState()
        val playlist = seed.addOnlinePlaylist("空歌单", tracks = emptyList())
        val controller = AppController(fakePorts(seed), newScope())

        controller.deleteOnlinePlaylist(playlist.id, playlist.name)
        val undo = requireNotNull(controller.state.value.messageAction)
        undo.onAction()

        val restored = seed.onlinePlaylists.single()
        assertEquals("空歌单", restored.name)
        assertTrue(restored.tracks.isEmpty())
        assertEquals("已恢复歌单《空歌单》", controller.state.value.message)
    }

    @Test
    fun deleteFailureAndReadFailureKeepPlaylistAndDoNotOfferUndo() {
        val seed = FakeMusicState()
        val tracks = neteaseTracks(seed)
        val playlist = seed.addOnlinePlaylist("我的在线歌单", tracks = tracks)
        val base = fakePorts(seed)

        seed.onlineWriteSucceeds = false
        val failedController = AppController(base, newScope())
        failedController.deleteOnlinePlaylist(playlist.id, playlist.name)
        assertEquals(1, seed.onlinePlaylists.size)
        assertEquals("删除歌单失败，请检查网络或登录状态后重试", failedController.state.value.message)
        assertNull(failedController.state.value.messageAction)

        val readFailedPorts =
            base.copy(
                library =
                    object : LibraryPort by base.library {
                        override suspend fun deleteOnlinePlaylist(
                            playlistId: Long,
                            title: String,
                        ): OnlinePlaylistDeleteResultUi = OnlinePlaylistDeleteResultUi.ReadFailed
                    },
            )
        val readFailedController = AppController(readFailedPorts, newScope())
        readFailedController.deleteOnlinePlaylist(playlist.id, playlist.name)
        assertEquals(1, seed.onlinePlaylists.size)
        assertEquals("读取歌单歌曲失败，歌单未删除，请稍后重试", readFailedController.state.value.message)
        assertNull(readFailedController.state.value.messageAction)

        seed.session.value = seed.session.value.copy(loggedIn = false)
        seed.onlineWriteSucceeds = true
        val loggedOutController = AppController(base, newScope())
        loggedOutController.deleteOnlinePlaylist(playlist.id, playlist.name)
        assertEquals(1, seed.onlinePlaylists.size)
        assertEquals("请先登录网易云音乐账号后再删除歌单", loggedOutController.state.value.message)
    }

    @Test
    fun deleteActionIsContributedOnlyWhenTargetDeclaresDeleteCapability() {
        val seed = FakeMusicState()
        val controller = AppController(fakePorts(seed), newScope())
        val registries = buildExpressiveRegistries(controller)
        val playlist = seed.addOnlinePlaylist("我的在线歌单", owned = true)
        val target = playlist.toUi().toPlaylistActionTarget()

        val action = registries.playlistActions.actionsFor(target).firstOrNull { it.id == "playlist-delete" }
        assertNotNull(action)
        assertEquals("删除歌单", action?.label)
        assertTrue(action?.destructive == true)
        assertNotNull(action?.confirmationMessage)

        val editableOnly = target.copy(capabilities = setOf(PlaylistCapabilityIds.EDIT_TRACKS))
        assertTrue(registries.playlistActions.actionsFor(editableOnly).none { it.id == "playlist-delete" })
        val likedOnly = target.copy(capabilities = setOf(PlaylistCapabilityIds.EDIT_TRACKS))
        assertTrue(registries.playlistActions.actionsFor(likedOnly).none { it.id == "playlist-delete" })
    }

    @Test
    fun consumeAndNavigationClearPendingUndoAction() {
        val seed = FakeMusicState()
        val playlist = seed.addOnlinePlaylist("我的在线歌单", tracks = neteaseTracks(seed))
        val controller = AppController(fakePorts(seed), newScope())

        controller.deleteOnlinePlaylist(playlist.id, playlist.name)
        assertNotNull(controller.state.value.messageAction)
        controller.consumeMessage()
        assertNull(controller.state.value.message)
        assertNull(controller.state.value.messageAction)

        val second = seed.addOnlinePlaylist("第二张歌单")
        controller.deleteOnlinePlaylist(second.id, second.name)
        assertNotNull(controller.state.value.messageAction)
        controller.selectTab(AppTab.Library)
        assertNull(controller.state.value.message)
        assertNull(controller.state.value.messageAction)
    }
}
