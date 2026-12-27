package com.asmusic.expressive.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppRoute
import com.asmusic.expressive.ui.buildExpressiveRegistries
import com.asmusic.expressive.ui.design.LocalArtwork
import com.asmusic.expressive.ui.port.AccountUi
import com.asmusic.expressive.ui.port.ArtistUi
import com.asmusic.expressive.ui.port.CatalogPort
import com.asmusic.expressive.ui.port.DetailUi
import com.asmusic.expressive.ui.port.FakeMusicState
import com.asmusic.expressive.ui.port.PlaylistUi
import com.asmusic.expressive.ui.port.TrackUi
import com.asmusic.expressive.ui.port.UiPreferences
import com.asmusic.expressive.ui.port.fakePorts
import com.asmusic.expressive.ui.registry.ArtistActionSpec
import com.asmusic.expressive.ui.registry.ArtistActionTarget
import com.asmusic.expressive.ui.registry.ExpressiveRegistries
import com.asmusic.expressive.ui.registry.LocalExpressiveRegistries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-560dpi")
class ArtistPlaylistCollectionRobolectricTest {
    @get:Rule
    val rule = createComposeRule()

    private fun neteaseTracks(seed: FakeMusicState): List<TrackUi> =
        seed.tracks.mapIndexed { index, track ->
            track.copy(
                key = "wy:${200 + index}",
                platformId = "wy",
                platformLabel = "网易云音乐",
            )
        }

    private fun portsWithArtist(
        seed: FakeMusicState,
        tracks: List<TrackUi>,
        description: String = "歌手简介",
    ) = fakePorts(seed).let { base ->
        base.copy(
            catalog =
                object : CatalogPort by base.catalog {
                    override suspend fun artistDetail(artist: ArtistUi): DetailUi =
                        DetailUi(
                            title = artist.name,
                            subtitle = "歌手",
                            description = description,
                            tracks = tracks,
                        )

                    override suspend fun artistAlbums(artist: ArtistUi): List<PlaylistUi> = emptyList()
                },
        )
    }

    private fun mountArtist(
        seed: FakeMusicState,
        ports: com.asmusic.expressive.ui.port.MusicPorts,
        artist: ArtistUi,
        configureRegistries: (AppController, ExpressiveRegistries) -> Unit = { _, _ -> },
    ): AppController {
        val controller =
            AppController(
                ports = ports,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            )
        val registries = buildExpressiveRegistries(controller).also { configureRegistries(controller, it) }
        rule.setContent {
            val state by controller.state.collectAsState()
            CompositionLocalProvider(
                LocalExpressiveRegistries provides registries,
                LocalArtwork provides ports.artwork,
            ) {
                com.asmusic.expressive.ui.design.ExpressiveTheme(
                    preferences = UiPreferences(),
                    systemMotionReduced = true,
                ) {
                    ArtistDetailScreen(AppRoute.ArtistDetail(artist), controller, state)
                }
            }
        }
        return controller
    }

    private fun waitForText(text: String) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.mainClock.advanceTimeBy(64)
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForContentDescription(description: String) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.mainClock.advanceTimeBy(64)
            rule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun seedWithNeteaseLogin(loggedIn: Boolean = true): FakeMusicState {
        val seed = FakeMusicState()
        seed.session.value =
            seed.session.value.copy(
                loggedIn = loggedIn,
                accounts = listOf(AccountUi(platformId = "wy", label = "网易云音乐", loggedIn = loggedIn)),
            )
        return seed
    }

    @Test
    fun artistPageCollectPlaylistActionCreatesNeteasePlaylistAndRefreshes() {
        val seed = seedWithNeteaseLogin()
        val tracks = neteaseTracks(seed)
        val controller =
            mountArtist(
                seed = seed,
                ports = portsWithArtist(seed, tracks),
                artist = ArtistUi(id = 700L, name = "林间电台"),
            )

        waitForText("歌手简介")
        waitForContentDescription("歌手操作")
        rule.onNodeWithContentDescription("歌手操作").performClick()
        waitForText("收藏歌单")
        rule.onNodeWithText("收藏歌单").performClick()
        rule.waitForIdle()

        val created = seed.onlinePlaylists.lastOrNull()
        assertEquals("林间电台", created?.name)
        assertEquals(tracks.map { it.key }, created?.tracks?.map { it.key })
        assertEquals("已收藏歌单《林间电台》，收录 ${tracks.size} 首歌曲", controller.state.value.message)
    }

    @Test
    fun fakeArtistContributionAppearsInSharedMenuAndDispatchesHandler() {
        val seed = seedWithNeteaseLogin()
        val tracks = neteaseTracks(seed)
        val invoked = mutableListOf<ArtistActionTarget>()
        val controller =
            mountArtist(
                seed = seed,
                ports = portsWithArtist(seed, tracks),
                artist = ArtistUi(id = 700L, name = "林间电台"),
            ) { _, registries ->
                registries.artistActions.register {
                    listOf(ArtistActionSpec(id = "fake-artist-action", label = "假歌手动作", priority = 99))
                }
                registries.artistActions.registerHandler("fake-artist-action") { target -> invoked += target }
            }

        waitForText("歌手简介")
        waitForContentDescription("歌手操作")
        rule.onNodeWithContentDescription("歌手操作").performClick()
        waitForText("收藏歌单")
        waitForText("假歌手动作")
        rule.onNodeWithText("假歌手动作").performClick()
        rule.waitForIdle()

        assertEquals(1, invoked.size)
        assertEquals("林间电台", invoked.single().artist.name)
        assertEquals(tracks, invoked.single().tracks)
        assertTrue(seed.onlinePlaylists.isEmpty())
        assertEquals(null, controller.state.value.message)
    }

    @Test
    fun artistMenuIsHiddenWhenLoggedOut() {
        val seed = seedWithNeteaseLogin(loggedIn = false)
        mountArtist(
            seed = seed,
            ports = portsWithArtist(seed, neteaseTracks(seed), description = "未登录简介"),
            artist = ArtistUi(id = 701L, name = "未登录歌手"),
        )
        waitForText("未登录简介")
        assertTrue(rule.onAllNodesWithContentDescription("歌手操作").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun artistMenuIsHiddenForOtherPlatformArtist() {
        val seed = seedWithNeteaseLogin()
        mountArtist(
            seed = seed,
            ports = portsWithArtist(seed, neteaseTracks(seed), description = "其他平台简介"),
            artist = ArtistUi(id = 702L, name = "其他平台歌手", platformId = "tx", platformLabel = "QQ 音乐"),
        )
        waitForText("其他平台简介")
        assertTrue(rule.onAllNodesWithContentDescription("歌手操作").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun artistMenuIsHiddenWhenThereAreNoCollectableTracks() {
        val seed = seedWithNeteaseLogin()
        mountArtist(
            seed = seed,
            ports = portsWithArtist(seed, emptyList(), description = "空曲目简介"),
            artist = ArtistUi(id = 703L, name = "空曲目歌手"),
        )
        waitForText("空曲目简介")
        assertTrue(rule.onAllNodesWithContentDescription("歌手操作").fetchSemanticsNodes().isEmpty())
    }
}
