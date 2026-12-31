package com.asmusic.expressive.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.asmusic.expressive.ui.components.expressiveSegmentShape
import com.asmusic.expressive.ui.miniPlayerControlGap
import com.asmusic.expressive.ui.port.AudioEnergyFrame
import com.asmusic.expressive.ui.port.CoverColorModeUi
import com.asmusic.expressive.ui.port.MotionModeUi
import com.asmusic.expressive.ui.port.ThemeModeUi
import com.asmusic.expressive.ui.port.UiPreferences
import com.asmusic.expressive.ui.screens.appearanceSettingsSummary
import com.asmusic.expressive.ui.screens.lyricsSettingsSummary
import com.asmusic.expressive.ui.screens.motionSettingsSummary
import com.asmusic.expressive.ui.screens.playbackSettingsSummary
import com.asmusic.expressive.ui.screens.playerCoverVisualScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.random.Random

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MusicPulseAndSheetTest {
    @Test
    fun onsetSequenceOnlyDrivesAccentEnvelopeWithoutSpawningRipples() {
        val state = MusicPulseState()
        state.activate()
        // Steady bed with no new onset sequence: never spawns decorative ripples.
        repeat(40) { state.advance(1f / 30f, AudioEnergyFrame(level = 0.45f, bass = 0.4f, mid = 0.5f, treble = 0.35f)) }
        assertEquals(0, state.ripples.size)
        assertEquals(0f, state.onset, 0.02f)

        // First peak-picked onset from the analyzer: only raises the small accent envelope now;
        // ripples belong to the beat clock so arbitrary onsets cannot clutter the rhythm.
        state.advance(
            1f / 30f,
            AudioEnergyFrame(level = 0.7f, bass = 0.9f, mid = 0.5f, onset = 0.62f, onsetBand = 0, onsetSeq = 1),
        )
        assertEquals(0, state.ripples.size)
        assertEquals(0.62f, state.onset, 0.0001f)

        // Repeated frames carrying the same sequence number are the persisted onset, not new hits.
        repeat(4) {
            state.advance(
                1f / 30f,
                AudioEnergyFrame(level = 0.6f, bass = 0.5f, mid = 0.55f, onset = 0.62f, onsetBand = 0, onsetSeq = 1),
            )
        }
        assertTrue("onset accent should decay without a new hit", state.onset < 0.5f)
        assertEquals(0, state.ripples.size)

        // A new onset raises the accent again without spawning a ring.
        state.advance(
            0.05f,
            AudioEnergyFrame(level = 0.72f, bass = 0.35f, mid = 0.9f, treble = 0.8f, onset = 0.9f, onsetBand = 1, onsetSeq = 2),
        )
        assertEquals(0, state.ripples.size)
        assertEquals(0.9f, state.onset, 0.0001f)

        // The analyzer resets its sequence on seek with a zero onset strength: realign only.
        state.advance(1f / 30f, AudioEnergyFrame(onsetSeq = 0))
        assertEquals(0, state.ripples.size)

        state.deactivate()
        assertFalse(state.active)
        assertEquals(0f, state.onset, 0.0001f)
    }

    @Test
    fun steadyFullScaleEnergyWithoutNewBeatNeverSpawnsRipples() {
        val state = MusicPulseState()
        state.activate()
        // The old fixed-dB saturation case: every band pinned at 1.0 for 3 s must stay still
        // because neither a new onset nor a new beat arrived (this is what "no feedback" looked like).
        repeat(90) {
            state.advance(
                1f / 30f,
                AudioEnergyFrame(level = 1f, bass = 1f, mid = 1f, treble = 1f, onsetSeq = 0, beatSeq = 0),
            )
        }
        assertEquals(0, state.ripples.size)
        assertTrue(state.energy > 0.9f)

        // A fresh beat at moderate strength spawns exactly one short ring with the analyzer strength.
        state.advance(
            1f / 30f,
            AudioEnergyFrame(level = 0.8f, bass = 0.6f, mid = 0.7f, beatStrength = 0.35f, beatSeq = 1, onsetBand = 2),
        )
        assertEquals(1, state.ripples.size)
        assertEquals(2, state.ripples.last().band)
        assertEquals(0.35f, state.ripples.last().strength, 0.0001f)
        assertTrue(state.ripples.last().lifetime in 0.3f..0.5f)
    }

    @Test
    fun activatingWithExistingFrameDoesNotReplayStaleBeatOrOnset() {
        val state = MusicPulseState()
        state.activate(AudioEnergyFrame(onset = 0.9f, onsetBand = 1, onsetSeq = 5, beatSeq = 7, beatStrength = 0.8f))
        state.advance(
            1f / 30f,
            AudioEnergyFrame(onset = 0.9f, onsetBand = 1, onsetSeq = 5, beatSeq = 7, beatStrength = 0.8f),
        )
        assertEquals(0, state.ripples.size)
        assertEquals(0f, state.beatPulse, 0.0001f)
        state.advance(
            1f / 30f,
            AudioEnergyFrame(onset = 0.5f, onsetBand = 1, onsetSeq = 6, beatSeq = 8, beatStrength = 0.55f),
        )
        assertEquals(1, state.ripples.size)
        assertEquals(0.55f, state.ripples.last().strength, 0.0001f)
        assertEquals(1f, state.beatPulse, 0.0001f)
    }

    @Test
    fun audioEnergySmoothsAndDecaysToZeroWhenPaused() {
        val state = MusicPulseState()
        state.activate()
        state.advance(1f / 30f, AudioEnergyFrame(level = 0.9f, bass = 0.8f, mid = 0.5f, treble = 0.6f))
        state.advance(1f / 30f, AudioEnergyFrame(level = 0.9f, bass = 0.8f, mid = 0.5f, treble = 0.6f))
        val heldEnergy = state.energy
        val heldBass = state.bass
        assertTrue(heldEnergy > 0f)
        assertTrue(heldBass > 0f)
        repeat(3) { state.advance(1f / 30f, AudioEnergyFrame()) }
        assertTrue("silence should lower energy", state.energy < heldEnergy)
        state.deactivate()
        assertEquals(0f, state.bass, 0.0001f)
    }

    @Test
    fun envelopeAttacksFastAndReleasesSlow() {
        val state = MusicPulseState()
        state.activate()
        val dt = 1f / 60f
        state.advance(dt, AudioEnergyFrame(level = 1f, bass = 1f, mid = 1f, treble = 1f))
        val attacked = state.energy
        // τ_attack = 20 ms → one 16.7 ms frame rises to 1 − e^(−0.833) ≈ 0.565, much faster than
        // the old symmetric 62.5 ms smoother; every band uses the same fast attack.
        assertTrue("attack should rise quickly, got $attacked", attacked > 0.5f)
        assertTrue(state.bass > 0.5f && state.mid > 0.5f && state.treble > 0.5f)

        state.advance(dt, AudioEnergyFrame())
        val releasedDrop = attacked - state.energy
        // τ_release = 220 ms → the first falling frame only releases ~7% (≈0.04), far slower than attack.
        assertTrue("release should be slow, got drop $releasedDrop", releasedDrop > 0f && releasedDrop < attacked * 0.12f)
        assertTrue("attack must be much faster than release", attacked * 0.5f > releasedDrop * 5f)

        val afterOneTau = state.energy
        repeat(12) { state.advance(dt, AudioEnergyFrame()) } // another 0.2 s ≈ one release τ
        assertTrue("energy should keep releasing smoothly", state.energy < afterOneTau && state.energy > 0f)

        // Onset accent decays with τ = 120 ms: after 120 ms it is e^-1 of the initial accent.
        state.advance(dt, AudioEnergyFrame(onset = 1f, onsetBand = 1, onsetSeq = 1))
        assertTrue(state.onset > 0.95f)
        repeat(6) { state.advance(0.02f, AudioEnergyFrame(onset = 1f, onsetBand = 1, onsetSeq = 1)) }
        assertEquals(exp(-1f), state.onset, 0.03f)
    }

    @Test
    fun beatSequenceDrivesBeatPulseDecayAndExposesTempoState() {
        val state = MusicPulseState()
        // Activating while a beat is already present must not replay that stale beat as a pulse.
        state.activate(AudioEnergyFrame(beatSeq = 3, beatStrength = 0.8f, bpm = 120f, beatConfidence = 0.7f))
        assertEquals(0f, state.beatPulse, 0.0001f)
        assertEquals(120f, state.bpm, 0.0001f)
        assertEquals(0.7f, state.beatConfidence, 0.0001f)
        state.advance(1f / 30f, AudioEnergyFrame(beatSeq = 3, beatStrength = 0.8f, bpm = 120f, beatConfidence = 0.7f))
        assertEquals(0f, state.beatPulse, 0.0001f)

        // A new beat resets beatPulse to 1.
        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 4, beatStrength = 0.65f, bpm = 120f, beatConfidence = 0.7f))
        assertEquals(1f, state.beatPulse, 0.0001f)
        // The same sequence number persists between beats and must not retrigger.
        repeat(4) {
            state.advance(0.05f, AudioEnergyFrame(beatSeq = 4, beatStrength = 0.65f, bpm = 120f, beatConfidence = 0.7f))
        }
        // 0.2 s after the beat with τ = 0.2 s the pulse has decayed to e^-1.
        assertEquals(exp(-1f), state.beatPulse, 0.02f)
        assertEquals(120f, state.bpm, 0.001f)

        // Analyzer reset on seek (seq 0, strength 0) realigns without firing a pulse and clears tempo.
        val decayed = state.beatPulse
        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 0, beatStrength = 0f, bpm = 0f, beatConfidence = 0f))
        assertEquals(decayed * exp(-1f / 12f), state.beatPulse, 0.005f)
        assertEquals(0f, state.bpm, 0f)
        assertEquals(0f, state.beatConfidence, 0f)

        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 1, beatStrength = 0.5f, bpm = 126f, beatConfidence = 0.6f))
        assertEquals(1f, state.beatPulse, 0.0001f)
        assertEquals(126f, state.bpm, 0.001f)

        state.deactivate()
        assertEquals(0f, state.beatPulse, 0f)
        assertEquals(0f, state.bpm, 0f)
        assertEquals(0f, state.beatConfidence, 0f)
        assertTrue(state.ripples.isEmpty())
    }

    @Test
    fun beatSequenceDrivesShortRipplesWithLifetimeBandAndCap() {
        val state = MusicPulseState()
        state.activate(AudioEnergyFrame(beatSeq = 10, beatStrength = 0.8f))
        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 10, beatStrength = 0.8f))
        assertEquals("activating on an existing beat must not replay a ring", 0, state.ripples.size)

        // Beat 11: moderate strength, band 1 → one ring whose lifetime sits inside 300–500 ms.
        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 11, beatStrength = 0.5f, onsetBand = 1))
        assertEquals(1, state.ripples.size)
        val moderate = state.ripples.last()
        assertEquals(0.5f, moderate.strength, 0.0001f)
        assertEquals(1, moderate.band)
        assertEquals(0.3f + 0.18f * 0.5f, moderate.lifetime, 0.0001f)
        assertTrue(moderate.lifetime in 0.3f..0.5f)

        // Same beatSeq on later frames is the persisted beat, not a new ring.
        repeat(3) { state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 11, beatStrength = 0.5f, onsetBand = 1)) }
        assertEquals(1, state.ripples.size)

        // Beat 12: full strength, band 2 → stronger beat gets the longer/bigger ring (still ≤ 0.5 s).
        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 12, beatStrength = 1f, onsetBand = 2))
        assertEquals(2, state.ripples.size)
        val strong = state.ripples.last()
        assertEquals(0.3f + 0.18f, strong.lifetime, 0.0001f)
        assertEquals(2, strong.band)
        assertTrue(strong.lifetime > moderate.lifetime)

        // The old 1.05–1.75 s slow rings are gone: 0.55 s after beat 11 it has expired, and
        // 0.55 s after beat 12 no ring remains (the whole burst is over well under a slow ring).
        repeat(33) { state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 12, beatStrength = 1f, onsetBand = 2)) }
        assertTrue("short ripples must expire within ~0.5 s, got ${state.ripples.map { it.lifetime }}", state.ripples.isEmpty())

        // Analyzer reset on seek (seq 0, strength 0) realigns without spawning a ring.
        state.advance(1f / 60f, AudioEnergyFrame(beatSeq = 0, beatStrength = 0f))
        assertTrue(state.ripples.isEmpty())

        // Rapid beat train is capped at MAX_RIPPLES = 4 and keeps the newest rings.
        repeat(8) { index ->
            state.advance(0.05f, AudioEnergyFrame(beatSeq = index + 1, beatStrength = 1f, onsetBand = 0))
        }
        assertEquals(4, state.ripples.size)
        assertEquals(listOf(6, 7, 8, 9), state.ripples.map { it.id })

        state.deactivate()
        assertTrue(state.ripples.isEmpty())
        assertEquals(0f, state.beatPulse, 0.0001f)
    }

    @Test
    fun randomBubbleShapeStaysInPoolAndAvoidsRepeatingPrevious() {
        val first = ExpressiveShapes.randomBubbleShape(random = Random(7))
        assertTrue(first in ExpressiveShapes.bubblePool)
        assertSame(first, ExpressiveShapes.randomBubbleShape(random = Random(7)))
        repeat(20) { index ->
            val next = ExpressiveShapes.randomBubbleShape(exclude = first, random = Random(11 + index))
            assertNotEquals(first, next)
            assertTrue(next in ExpressiveShapes.bubblePool)
        }
    }

    @Test
    fun chipPairDrawsDistinctShapesAndAvoidsPreviousPair() {
        val pool = ExpressiveShapes.chipPool
        val random = Random(20261225)
        var pair = ExpressiveShapes.chipPair(random = random)
        assertTrue(pair.first in pool)
        assertTrue(pair.second in pool)
        assertNotEquals(pair.first, pair.second)

        repeat(24) {
            val previous = pair
            pair = ExpressiveShapes.chipPair(exclude = previous, random = random)
            assertNotEquals(previous.first, pair.first)
            assertNotEquals(previous.second, pair.second)
            assertNotEquals(pair.first, pair.second)
        }
    }

    @Test
    fun randomChipShapeAvoidsPreviousShape() {
        val first = ExpressiveShapes.randomChipShape(random = Random(7))
        assertTrue(first in ExpressiveShapes.chipPool)
        assertSame(first, ExpressiveShapes.randomChipShape(random = Random(7)))
        repeat(20) { index ->
            val next = ExpressiveShapes.randomChipShape(exclude = first, random = Random(11 + index))
            assertNotEquals(first, next)
            assertTrue(next in ExpressiveShapes.chipPool)
        }
    }

    @Test
    fun skipPairDrawsDistinctShapesAndAvoidsPreviousPair() {
        val pool = ExpressiveShapes.skipShapePool
        val random = Random(20261224)
        var pair = ExpressiveShapes.skipPair(random = random)
        assertTrue(pair.first in pool)
        assertTrue(pair.second in pool)
        assertNotEquals(pair.first, pair.second)

        repeat(24) {
            val previous = pair
            pair = ExpressiveShapes.skipPair(exclude = previous, random = random)
            assertNotEquals(previous.first, pair.first)
            assertNotEquals(previous.second, pair.second)
            assertNotEquals(pair.first, pair.second)
        }
    }

    @Test
    fun playerCoverShapeOptionsCoverAutoAndExplicitPolygons() {
        val options = PlayerCoverShapeOption.entries
        assertEquals(9, options.size)
        assertEquals(9, options.map { it.id }.toSet().size)
        assertEquals(PlayerCoverShapeOption.Auto, PlayerCoverShapeOption.fromId("unknown"))
        // 新增「圆角矩形」紧挨「跟随歌曲」右侧；旧保存的斜切选项回退到跟随歌曲。
        assertEquals(PlayerCoverShapeOption.Auto, options[0])
        assertEquals(PlayerCoverShapeOption.RoundedRect, options[1])
        assertEquals("圆角矩形", options[1].label)
        assertTrue(options[1].roundedRect)
        assertNull(options[1].polygon)
        assertEquals(PlayerCoverShapeOption.Auto, PlayerCoverShapeOption.fromId("slanted"))
        assertTrue(options.none { it.id == "slanted" })

        val auto = PlayerCoverShapeOption.Auto.resolve("track-7")
        assertSame(ExpressiveShapes.trackCover("track-7"), auto)

        val diamond = PlayerCoverShapeOption.fromId("puffy_diamond")
        assertNotNull(diamond.polygon)
        assertSame(diamond.polygon, diamond.resolve("track-7"))
        val explicitCount = options.count { it.polygon != null }
        assertEquals(7, explicitCount)
    }

    @Test
    fun playlistCoverShapeOptionsResolveAutoAndExplicitShapes() {
        val options = PlaylistCoverShapeOption.entries
        assertEquals(8, options.size)
        assertEquals(options.size, options.map { it.id }.toSet().size)
        assertEquals(PlaylistCoverShapeOption.Auto, PlaylistCoverShapeOption.fromId("unknown"))
        assertEquals(PlaylistCoverShapeOption.Auto, PlaylistCoverShapeOption.fromId(null))
        assertEquals(PlaylistCoverShapeOption.Auto, PlaylistCoverShapeOption.fromId("slanted"))
        assertTrue(options.none { it.id == "slanted" })

        val auto = PlaylistCoverShapeOption.resolve("local:9001", null)
        assertSame(ExpressiveShapes.playlistCover("local:9001"), auto)
        assertEquals(auto, PlaylistCoverShapeOption.resolve("local:9001", "auto"))

        val sunny = PlaylistCoverShapeOption.resolve("local:9001", "sunny")
        assertSame(MaterialShapes.Sunny, sunny)
        assertEquals(7, options.count { it.polygon != null })
        assertEquals(
            PlayerCoverShapeOption.entries.map { it.id }.toSet() - PlayerCoverShapeOption.RoundedRect.id,
            options.map { it.id }.toSet(),
        )
    }

    @Test
    fun plainShapesModeUsesOnlyCircleOrRoundedRectangle() {
        assertSame(androidx.compose.foundation.shape.CircleShape, ExpressiveShapes.plainShape(circle = true))
        val rect = ExpressiveShapes.plainShape()
        assertTrue(rect is AdaptiveRoundedRectShape)
        assertNotEquals(rect, androidx.compose.foundation.shape.CircleShape)
        assertNotEquals(rect, ExpressiveShapes.playerCoverRoundedRectShape)
    }

    @Test
    fun plainModeContainerCardsUseRoundedRectangleAndRoundedCoverShrinks() {
        val plain = ExpressiveShapes.container("liked-card", plain = true)
        assertEquals(RoundedCornerShape(24.dp), plain)
        assertEquals(plain, ExpressiveShapes.container("profile-entries", plain = true))
        assertNotEquals(ExpressiveShapes.container("liked-card", plain = false), plain)
        assertEquals(
            plain,
            ExpressiveShapes.container("liked-card", plain = false, forceRounded = true),
        )
        assertEquals(
            plain,
            ExpressiveShapes.container("profile-card", plain = false, forceRounded = true),
        )
        listOf("stats-goal", "stats-hourly", "stat-累计播放", "stats-最常听的歌曲").forEach { key ->
            assertEquals(plain, ExpressiveShapes.container(key, plain = false, forceRounded = true))
            assertNotEquals(plain, ExpressiveShapes.container(key, plain = false))
        }
        assertTrue(ROUNDED_RECT_COVER_SCALE < 1f)
        assertEquals(0.84f, ROUNDED_RECT_COVER_SCALE)
        assertEquals(0.84f, playerCoverVisualScale(roundedRectCover = true, rhythmEffectsEnabled = true))
        assertEquals(1f, playerCoverVisualScale(roundedRectCover = true, rhythmEffectsEnabled = false))
        assertEquals(1f, playerCoverVisualScale(roundedRectCover = false, rhythmEffectsEnabled = true))
    }

    @Test
    fun roundedCoverPolygonMorphsWithMaterialShapes() {
        val rounded = ExpressiveShapes.playerCoverRoundedRectPolygon(0.16f)
        val cookie = MaterialShapes.Cookie7Sided
        val roundedBounds = rounded.calculateBounds()
        assertEquals(0f, roundedBounds[0], 0.001f)
        assertEquals(0f, roundedBounds[1], 0.001f)
        assertEquals(1f, roundedBounds[2], 0.001f)
        assertEquals(1f, roundedBounds[3], 0.001f)
        val cookieBounds = cookie.calculateBounds()
        assertEquals(0f, cookieBounds[0], 0.05f)
        assertEquals(0f, cookieBounds[1], 0.05f)
        assertEquals(1f, cookieBounds[2], 0.05f)
        assertEquals(1f, cookieBounds[3], 0.05f)
        val forward = Morph(cookie, rounded).asCubics(0.5f)
        val backward = Morph(rounded, cookie).asCubics(0.5f)
        assertTrue(forward.isNotEmpty())
        assertTrue(backward.isNotEmpty())
        listOf(forward, backward).forEach { cubics ->
            val xs = cubics.flatMap { listOf(it.anchor0X, it.anchor1X) }
            val ys = cubics.flatMap { listOf(it.anchor0Y, it.anchor1Y) }
            assertTrue("morph must stay around x bounds, got ${xs.minOrNull()}..${xs.maxOrNull()}", xs.min() >= -0.05f)
            assertTrue("morph must stay around x bounds, got ${xs.minOrNull()}..${xs.maxOrNull()}", xs.max() <= 1.05f)
            assertTrue("morph must stay around y bounds, got ${ys.minOrNull()}..${ys.maxOrNull()}", ys.min() >= -0.05f)
            assertTrue("morph must stay around y bounds, got ${ys.minOrNull()}..${ys.maxOrNull()}", ys.max() <= 1.05f)
        }
    }

    @Test
    fun miniPlayerControlGapOnlyWidensInPlainShapesMode() {
        assertEquals(6.dp, miniPlayerControlGap(tabletScale = true, wideBar = false, plainShapes = false))
        assertEquals(4.dp, miniPlayerControlGap(tabletScale = false, wideBar = true, plainShapes = false))
        assertEquals(2.dp, miniPlayerControlGap(tabletScale = false, wideBar = false, plainShapes = false))
        assertEquals(14.dp, miniPlayerControlGap(tabletScale = true, wideBar = false, plainShapes = true))
        assertEquals(12.dp, miniPlayerControlGap(tabletScale = false, wideBar = true, plainShapes = true))
        assertEquals(8.dp, miniPlayerControlGap(tabletScale = false, wideBar = false, plainShapes = true))
    }

    @Test
    fun settingsSummariesStayShortAndReadable() {
        val prefs =
            UiPreferences(
                themeMode = ThemeModeUi.System,
                coverColorMode = CoverColorModeUi.Global,
                plainShapes = false,
                motionMode = MotionModeUi.Full,
                playerRhythmEffects = false,
                wifiQuality = "hires",
                mobileQuality = "hires",
                audioCacheLimitMb = 4096,
                lyricFont = 28f,
                showMiniLyrics = false,
                showTranslation = true,
            )
        assertEquals("跟随系统 · 配色全局 · 曲奇", appearanceSettingsSummary(prefs))
        assertEquals("完整动效 · 仅封面呼吸", motionSettingsSummary(prefs))
        assertEquals("音质 Hi-Res · 缓存 4 GB", playbackSettingsSummary(prefs))
        assertEquals("字号大 · 底栏歌词关 · 翻译开", lyricsSettingsSummary(prefs))
        val splitQuality = prefs.copy(wifiQuality = "lossless", mobileQuality = "exhigh")
        assertEquals("Wi‑Fi 无损 · 流量 极高", playbackSettingsSummary(splitQuality))
    }

    @Test
    fun expressiveSegmentShapeSeparatesListEnds() {
        assertEquals(RoundedCornerShape(26.dp), expressiveSegmentShape(0, 1))
        assertNotEquals(expressiveSegmentShape(0, 3), expressiveSegmentShape(2, 3))
        assertNotEquals(expressiveSegmentShape(0, 3), expressiveSegmentShape(1, 3))
        assertEquals(RoundedCornerShape(6.dp), expressiveSegmentShape(1, 3))
    }

    @Test
    fun slantedShapeIsRemovedFromAllShapePools() {
        val pools =
            listOf(
                ExpressiveShapes.coverPool,
                ExpressiveShapes.smallCoverPool,
                ExpressiveShapes.avatarPool,
                ExpressiveShapes.markerPool,
                ExpressiveShapes.cardPool,
                ExpressiveShapes.chipPool,
                ExpressiveShapes.skipShapePool,
                ExpressiveShapes.playerCoverPool,
                ExpressiveShapes.bubblePool,
            )
        pools.forEach { pool -> assertFalse("斜切形状不应出现在形状池中", pool.contains(MaterialShapes.Slanted)) }
        assertNotEquals(MaterialShapes.Slanted, ExpressiveShapes.selectedRowShape)
    }

    @Test
    fun playerSheetStateDragClampsAndReducedMotionSettlesImmediately() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val sheet = PlayerSheetState(scope)
        assertFalse(sheet.overlayActive)
        assertEquals(0f, sheet.progress, 0.0001f)

        sheet.beginDrag()
        assertTrue(sheet.overlayActive)
        sheet.dragTo(0.4f)
        assertEquals(0.4f, sheet.progress, 0.0001f)
        sheet.dragTo(2f)
        assertEquals(1f, sheet.progress, 0.0001f)
        sheet.dragTo(-1f)
        assertEquals(0f, sheet.progress, 0.0001f)

        sheet.settle(1f, reduceMotion = true)
        assertEquals(1f, sheet.progress, 0.0001f)
        assertTrue(sheet.overlayActive)

        sheet.settle(0f, reduceMotion = true)
        assertEquals(0f, sheet.progress, 0.0001f)
        assertFalse(sheet.overlayActive)

        sheet.snap(0.7f)
        assertEquals(0.7f, sheet.progress, 0.0001f)
        assertTrue(sheet.overlayActive)
    }
}
