package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.AudioQuality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseSongQualitiesTest {
    private fun songWithHr(hasHr: Boolean): JSONObject =
        JSONObject().apply {
            put("l", JSONObject().put("br", 128000).put("size", 1L))
            put("m", JSONObject().put("br", 192000).put("size", 1L))
            put("h", JSONObject().put("br", 320000).put("size", 1L))
            put("sq", JSONObject().put("br", 1063650).put("size", 1L))
            if (hasHr) put("hr", JSONObject().put("br", 1744659).put("size", 1L))
        }

    private fun privilege(playLevel: String): JSONObject =
        JSONObject()
            .put("maxbr", 999000)
            .put("maxBrLevel", "jymaster")
            .put("playMaxBrLevel", "jymaster")
            .put("plLevel", playLevel)

    @Test
    fun losslessOnlySongDoesNotAdvertiseHires() {
        val qualities = parseSongQualities(songWithHr(hasHr = false), privilege("jymaster"))
        assertNull(qualities.firstOrNull { it.quality == AudioQuality.Hires })
        assertTrue(qualities.any { it.quality == AudioQuality.Lossless && it.playable })
        assertTrue(qualities.any { it.quality == AudioQuality.Jymaster && it.playable })
    }

    @Test
    fun hiresSongListsRealHiresAndMarksLockedAccountLevels() {
        val qualities = parseSongQualities(songWithHr(hasHr = true), privilege("exhigh"))
        val hires = qualities.firstOrNull { it.quality == AudioQuality.Hires }
        assertEquals(1744659, hires?.bitrate)
        assertFalse(hires?.playable ?: true)
        val lossless = qualities.firstOrNull { it.quality == AudioQuality.Lossless }
        assertFalse(lossless?.playable ?: true)
        val exhigh = qualities.firstOrNull { it.quality == AudioQuality.Exhigh }
        assertTrue(exhigh?.playable ?: false)
        assertTrue(qualities.any { it.quality == AudioQuality.Jymaster && !it.playable })
    }
}
