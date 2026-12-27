package com.asmusic.expressive.ui.components

import com.asmusic.expressive.ui.port.LyricLineUi
import com.asmusic.expressive.ui.port.LyricWordUi
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AmllLyricsPayloadTest {
    @Test
    fun lineWithoutWordTimingsGetsSyntheticCharacterWords() {
        val payload =
            amllLyricLinesJson(
                listOf(
                    LyricLineUi(timeMs = 1_000L, text = "夜航信号"),
                    LyricLineUi(timeMs = 6_000L, text = "下一句"),
                ),
            )
        val array = JSONArray(payload)
        val words = array.getJSONObject(0).getJSONArray("w")

        assertEquals(4, words.length())
        val joined =
            (0 until words.length()).joinToString("") { index ->
                words.getJSONObject(index).getString("s")
            }
        assertEquals("夜航信号", joined)
        var cursor = 1_000L
        for (index in 0 until words.length()) {
            val word = words.getJSONObject(index)
            assertEquals(cursor, word.getLong("t"))
            val duration = word.getLong("d")
            assertTrue("each synthetic character must have a positive duration", duration >= 1L)
            cursor += duration
        }
        // 4 chars -> max(1400, 4 * 240) = 1400 ms, so the reveal ends well before the next line.
        assertEquals(2_400L, cursor)
    }

    @Test
    fun longInstrumentalGapCapsSyntheticRevealSpan() {
        val payload =
            amllLyricLinesJson(
                listOf(
                    LyricLineUi(timeMs = 0L, text = "一二三四五六七八九十"),
                    LyricLineUi(timeMs = 20_000L, text = "下一句"),
                ),
            )
        val words = JSONArray(payload).getJSONObject(0).getJSONArray("w")
        val last = words.getJSONObject(words.length() - 1)
        val revealEnd = last.getLong("t") + last.getLong("d")

        assertEquals(10, words.length())
        // 10 chars -> 10 * 240 = 2400 ms natural reveal, not stretched across the 20 s gap.
        assertEquals(2_400L, revealEnd)
    }

    @Test
    fun realWordTimingsArePreserved() {
        val payload =
            amllLyricLinesJson(
                listOf(
                    LyricLineUi(
                        timeMs = 1_000L,
                        text = "你好",
                        words =
                            listOf(
                                LyricWordUi(timeMs = 1_100L, durationMs = 220L, text = "你"),
                                LyricWordUi(timeMs = 1_400L, durationMs = 180L, text = "好"),
                            ),
                    ),
                ),
            )
        val words = JSONArray(payload).getJSONObject(0).getJSONArray("w")

        assertEquals(2, words.length())
        assertEquals(1_100L, words.getJSONObject(0).getLong("t"))
        assertEquals(220L, words.getJSONObject(0).getLong("d"))
        assertEquals("你", words.getJSONObject(0).getString("s"))
        assertEquals(1_400L, words.getJSONObject(1).getLong("t"))
        assertEquals(180L, words.getJSONObject(1).getLong("d"))
        assertEquals("好", words.getJSONObject(1).getString("s"))
    }

    @Test
    fun singleWordTimingFallsBackToSyntheticPerCharacterWords() {
        val payload =
            amllLyricLinesJson(
                listOf(
                    LyricLineUi(
                        timeMs = 2_000L,
                        text = "夜航信号",
                        words = listOf(LyricWordUi(timeMs = 2_000L, durationMs = 3_000L, text = "夜航信号")),
                    ),
                ),
            )
        val words = JSONArray(payload).getJSONObject(0).getJSONArray("w")

        assertEquals(4, words.length())
        assertEquals("夜", words.getJSONObject(0).getString("s"))
        assertEquals("号", words.getJSONObject(3).getString("s"))
    }
}
