package com.asmusic.expressive.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.asmusic.expressive.ui.port.FakeMusicState
import com.asmusic.expressive.ui.port.LibraryPort
import com.asmusic.expressive.ui.port.fakePorts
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
class LocalFolderRobolectricTest {
    @get:Rule
    val rule = createComposeRule()

    private fun waitForText(text: String) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.mainClock.advanceTimeBy(64)
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForDescription(description: String) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.mainClock.advanceTimeBy(64)
            rule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun clickText(text: String) {
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.autoAdvance = false
    }

    private fun clickDescription(description: String) {
        rule.mainClock.autoAdvance = true
        rule.onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.autoAdvance = false
    }

    private fun permissionPorts(seed: FakeMusicState = FakeMusicState()) =
        fakePorts(seed).let { base ->
            base.copy(
                library =
                    object : LibraryPort by base.library {
                        override fun hasLocalPermission(): Boolean = true
                    },
            )
        }

    @Test
    fun localLibraryTogglesBetweenFolderViewAndAllSongsView() {
        val seed = FakeMusicState()
        val ports = permissionPorts(seed)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ExpressiveApp(
                ports = ports,
                systemMotionReduced = true,
            )
        }
        waitForText("每日精选")
        clickText("音乐库")
        waitForText("我的歌单")
        clickText("本地")

        waitForDescription("打开文件夹 音乐")
        waitForDescription("文件夹视图")
        waitForDescription("所有歌曲视图")
        val foldToggle = rule.onNodeWithContentDescription("文件夹视图").fetchSemanticsNode()
        val allToggle = rule.onNodeWithContentDescription("所有歌曲视图").fetchSemanticsNode()
        val playAll = rule.onNodeWithText("播放全部").fetchSemanticsNode()
        assertTrue("视图切换应位于播放全部左侧", foldToggle.boundsInRoot.right <= playAll.boundsInRoot.left)
        assertTrue("视图切换应位于播放全部左侧", allToggle.boundsInRoot.right <= playAll.boundsInRoot.left)

        clickDescription("所有歌曲视图")
        waitForText("夜航信号")
        waitForText("慢速环线")
        waitForText("雨停之前")
        waitForText("清晨五号站")
        assertTrue(
            "所有歌曲视图不应再显示文件夹入口",
            rule.onAllNodesWithContentDescription("打开文件夹 音乐").fetchSemanticsNodes().isEmpty(),
        )

        clickText("夜航信号")
        rule.runOnIdle { assertEquals(4, seed.session.value.queue.size) }

        clickDescription("文件夹视图")
        waitForDescription("打开文件夹 音乐")
        waitForText("清晨五号站")
        assertTrue(
            "切回文件夹视图后应恢复入口根页目录树",
            rule.onAllNodesWithText("雨停之前").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun localFolderPageAllSongsViewShowsRecursiveTracksAndKeepsBreadcrumbs() {
        val ports = permissionPorts()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ExpressiveApp(
                ports = ports,
                systemMotionReduced = true,
            )
        }
        waitForText("每日精选")
        clickText("音乐库")
        waitForText("我的歌单")
        clickText("本地")
        waitForDescription("打开文件夹 音乐")
        clickDescription("打开文件夹 音乐")

        waitForDescription("打开文件夹 夜航")
        waitForDescription("所有歌曲视图")
        clickDescription("所有歌曲视图")
        waitForText("夜航信号")
        waitForText("慢速环线")
        waitForText("雨停之前")
        assertTrue(
            "目录页所有歌曲视图应隐藏子文件夹列表",
            rule.onAllNodesWithContentDescription("打开文件夹 夜航").fetchSemanticsNodes().isEmpty(),
        )
        waitForText("内部存储")

        clickDescription("文件夹视图")
        waitForDescription("打开文件夹 夜航")
    }

    @Test
    fun localLibraryBrowsesFoldersAndBreadcrumbReturnsToRoot() {
        val ports = permissionPorts()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ExpressiveApp(
                ports = ports,
                systemMotionReduced = true,
            )
        }
        waitForText("每日精选")
        clickText("音乐库")
        waitForText("我的歌单")
        clickText("本地")

        waitForDescription("打开文件夹 音乐")
        assertTrue(
            "本地入口不应直接平铺歌曲",
            rule.onAllNodesWithText("夜航信号").fetchSemanticsNodes().isEmpty(),
        )

        clickDescription("打开文件夹 音乐")
        waitForDescription("打开文件夹 夜航")
        waitForDescription("打开文件夹 城市切片")
        clickDescription("打开文件夹 夜航")
        waitForText("夜航信号")

        clickText("内部存储")
        waitForDescription("打开文件夹 音乐")
        assertTrue(
            "返回入口根页后不应继续显示上一级歌曲",
            rule.onAllNodesWithText("夜航信号").fetchSemanticsNodes().isEmpty(),
        )
    }
}
