package com.asmusic.expressive.ui

import com.asmusic.expressive.ui.port.FakeMusicState
import com.asmusic.expressive.ui.port.fakePorts
import com.asmusic.expressive.ui.screens.toPlaylistActionTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPlaylistActionsTest {
    @Test
    fun localPlaylistExposesSortByTrackNumberAndInvokesController() {
        val seed = FakeMusicState()
        val controller = AppController(fakePorts(seed), CoroutineScope(Dispatchers.Unconfined))
        val registries = buildExpressiveRegistries(controller)
        val local = seed.localPlaylists.single()
        local.tracks.clear()
        local.tracks +=
            listOf(
                seed.tracks[0].copy(key = "local:three", tagTrackNo = 3),
                seed.tracks[1].copy(key = "local:none", tagTrackNo = 0),
                seed.tracks[2].copy(key = "local:one", tagTrackNo = 1),
            )
        val target = local.toUi().toPlaylistActionTarget()

        val action = registries.playlistActions.actionsFor(target).firstOrNull { it.id == "sort-by-track-number" }
        assertNotNull(action)
        assertEquals("按曲目号排序", action?.label)
        assertEquals("按歌曲标签里的曲目号自动排序", action?.contentDescription)

        assertTrue(registries.playlistActions.perform("sort-by-track-number", target))
        assertEquals(listOf("local:one", "local:three", "local:none"), local.tracks.map { it.key })
        assertEquals("已按曲目号排序", controller.state.value.message)
    }
}
