package com.kyant.backdrop.catalog.rhythm

import com.asmusic.expressive.ui.audio.RhythmGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineRhythmAnalyzerTest {
    @Test
    fun validNativeResultConvertsSecondsToMilliseconds() {
        val grid =
            OfflineRhythmAnalyzer.parseNativeResult(
                raw = floatArrayOf(120f, 2.66f, 0.5f, 1.0f, 1.5f, 2.0f),
                durationMs = 5_000L,
            )
        assertNotNull(grid)
        grid!!
        assertEquals(120f, grid.bpm, 0.0001f)
        assertEquals(0.5f, grid.confidence, 0.0001f)
        assertEquals(5_000L, grid.durationMs)
        assertEquals(RhythmGrid.ENGINE_ESSENTIA_RHYTHM_2013, grid.engine)
        assertEquals(listOf(500f, 1_000f, 1_500f, 2_000f), grid.beatTimesMs)
        assertEquals(true, grid.isValid)
    }

    @Test
    fun rejectsTooFewBeatsOrNonPositiveBpm() {
        assertNull(OfflineRhythmAnalyzer.parseNativeResult(floatArrayOf(120f, 0.8f, 0.5f, 1.0f, 1.5f), 3_000L))
        assertNull(OfflineRhythmAnalyzer.parseNativeResult(floatArrayOf(0f, 0.8f, 0.5f, 1.0f, 1.5f, 2.0f), 3_000L))
        assertNull(OfflineRhythmAnalyzer.parseNativeResult(floatArrayOf(Float.NaN, 0.8f, 0.5f, 1f, 1.5f, 2f), 3_000L))
        assertNull(OfflineRhythmAnalyzer.parseNativeResult(floatArrayOf(120f, Float.NaN, 0.5f, 1f, 1.5f, 2f), 3_000L))
    }

    @Test
    fun rejectsDuplicateOrOutOfOrderTicks() {
        assertNull(
            OfflineRhythmAnalyzer.parseNativeResult(
                floatArrayOf(120f, 0.8f, 0.5f, 0.5f, 1.0f, 1.5f, 2.0f),
                3_000L,
            ),
        )
        assertNull(
            OfflineRhythmAnalyzer.parseNativeResult(
                floatArrayOf(120f, 0.8f, 1.0f, 0.5f, 1.5f, 2.0f),
                3_000L,
            ),
        )
    }

    @Test
    fun dropsInvalidTicksAndNormalizesConfidence() {
        val grid =
            OfflineRhythmAnalyzer.parseNativeResult(
                raw = floatArrayOf(100f, 10f, 0.2f, Float.NaN, -1f, 0.4f, 0.6f, 0.8f),
                durationMs = -10L,
            )
        assertNotNull(grid)
        grid!!
        // Essentia confidence 10 超过 5.32，归一后钳制到 1。
        assertEquals(1f, grid.confidence, 0.0001f)
        assertEquals(0L, grid.durationMs)
        assertEquals(listOf(200f, 400f, 600f, 800f), grid.beatTimesMs)
        assertEquals(true, grid.isValid)
    }
}
