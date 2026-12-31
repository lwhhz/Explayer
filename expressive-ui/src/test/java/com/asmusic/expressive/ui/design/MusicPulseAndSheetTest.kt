package com.asmusic.expressive.ui.design

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import com.asmusic.expressive.ui.port.AudioEnergyFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.random.Random

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MusicPulseAndSheetTest {
    @Test
    fun newOnsetSequenceDrivesIrregularRipplesAndSilenceStaysStill() {
        val state = MusicPulseState()
        state.activate()
        // Steady bed with no new onset sequence: never spawns decorative ripples.
        repeat(40) { state.advance(1f / 30f, AudioEnergyFrame(level = 0.45f, bass = 0.4f, mid = 0.5f, treble = 0.35f)) }
        assertEquals(0, state.ripples.size)
        assertEquals(0f, state.onset, 0.02f)

        // First peak-picked onset from the analyzer (sequence 1, low band).
        state.advance(
            1f / 30f,
            AudioEnergyFrame(level = 0.7f, bass = 0.9f, mid = 0.5f, onset = 0.62f, onsetBand = 0, onsetSeq = 1),
        )
        assertEquals(1, state.ripples.size)
        val first = state.ripples.last()
        assertEquals(0.62f, first.strength, 0.0001f)
        assertEquals(0, first.band)
        assertEquals(1.05f + 0.62f * 0.62f + 0.08f, first.lifetime, 0.001f)

        // Repeated frames carrying the same sequence number are the persisted onset, not new hits.
        repeat(4) {
            state.advance(
                1f / 30f,
                AudioEnergyFrame(level = 0.6f, bass = 0.5f, mid = 0.55f, onset = 0.62f, onsetBand = 0, onsetSeq = 1),
            )
        }
        assertEquals(1, state.ripples.size)

        // Second onset arrives at a different, non-timer spacing and in another band.
        state.advance(
            0.16f,
            AudioEnergyFrame(level = 0.72f, bass = 0.35f, mid = 0.9f, treble = 0.8f, onset = 0.9f, onsetBand = 1, onsetSeq = 2),
        )
        assertEquals(2, state.ripples.size)
        assertEquals(1, state.ripples.last().band)
        assertTrue("no ripple aligns to a fixed timer", state.ripples.last().bornAt - first.bornAt > 0.15f)

        // The analyzer resets its sequence on seek with a zero onset strength: realign only, no fake ripple.
        state.advance(1f / 30f, AudioEnergyFrame(onsetSeq = 0))
        assertEquals(2, state.ripples.size)

        state.deactivate()
        assertFalse(state.active)
        assertTrue(state.ripples.isEmpty())
        assertEquals(0f, state.energy, 0.0001f)
    }

    @Test
    fun steadyFullScaleEnergyWithoutNewOnsetNeverSpawnsRipples() {
        val state = MusicPulseState()
        state.activate()
        // The old fixed-dB saturation case: every band pinned at 1.0 for 3 s must stay still
        // because the analyzer found no new onset (this is what "no feedback" used to look like).
        repeat(90) {
            state.advance(1f / 30f, AudioEnergyFrame(level = 1f, bass = 1f, mid = 1f, treble = 1f, onsetSeq = 0))
        }
        assertEquals(0, state.ripples.size)
        assertTrue(state.energy > 0.9f)

        // A fresh onset at moderate strength uses the analyzer's 0.3..1 band-tagged strength.
        state.advance(
            1f / 30f,
            AudioEnergyFrame(level = 0.8f, bass = 0.6f, mid = 0.7f, onset = 0.35f, onsetBand = 2, onsetSeq = 1),
        )
        assertEquals(1, state.ripples.size)
        assertEquals(2, state.ripples.last().band)
        assertTrue(state.ripples.last().strength in 0.28f..1f)
    }

    @Test
    fun activatingWithExistingFrameDoesNotReplayStaleOnset() {
        val state = MusicPulseState()
        state.activate(AudioEnergyFrame(onset = 0.9f, onsetBand = 1, onsetSeq = 5))
        state.advance(1f / 30f, AudioEnergyFrame(onset = 0.9f, onsetBand = 1, onsetSeq = 5))
        assertEquals(0, state.ripples.size)
        state.advance(1f / 30f, AudioEnergyFrame(onset = 0.5f, onsetBand = 0, onsetSeq = 6))
        assertEquals(1, state.ripples.size)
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

        val auto = PlayerCoverShapeOption.Auto.resolve("track-7")
        assertSame(ExpressiveShapes.trackCover("track-7"), auto)

        val diamond = PlayerCoverShapeOption.fromId("puffy_diamond")
        assertNotNull(diamond.polygon)
        assertSame(diamond.polygon, diamond.resolve("track-7"))
        val explicitCount = options.count { it.polygon != null }
        assertEquals(8, explicitCount)
    }

    @Test
    fun playlistCoverShapeOptionsResolveAutoAndExplicitShapes() {
        val options = PlaylistCoverShapeOption.entries
        assertEquals(9, options.size)
        assertEquals(options.size, options.map { it.id }.toSet().size)
        assertEquals(PlaylistCoverShapeOption.Auto, PlaylistCoverShapeOption.fromId("unknown"))
        assertEquals(PlaylistCoverShapeOption.Auto, PlaylistCoverShapeOption.fromId(null))

        val auto = PlaylistCoverShapeOption.resolve("local:9001", null)
        assertSame(ExpressiveShapes.playlistCover("local:9001"), auto)
        assertEquals(auto, PlaylistCoverShapeOption.resolve("local:9001", "auto"))

        val sunny = PlaylistCoverShapeOption.resolve("local:9001", "sunny")
        assertSame(MaterialShapes.Sunny, sunny)
        assertEquals(8, options.count { it.polygon != null })
        assertEquals(
            PlayerCoverShapeOption.entries.map { it.id }.toSet(),
            options.map { it.id }.toSet(),
        )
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
