package com.kyant.backdrop.catalog.rhythm

import com.asmusic.expressive.ui.audio.RhythmGrid
import org.json.JSONArray
import org.json.JSONObject

/**
 * [RhythmGrid] 的磁盘 JSON 编解码。
 *
 * 字段：formatVersion / engine / bpm / confidence / durationMs / savedAtMs / beatsMs（相对曲目起点的
 * 毫秒时间戳，保留 0.1 ms 精度）。解码时严格校验顺序、范围与版本；任何异常都返回 null 触发回退实时节拍钟。
 */
object RhythmGridCodec {
    private const val KEY_FORMAT_VERSION = "formatVersion"
    private const val KEY_ENGINE = "engine"
    private const val KEY_BPM = "bpm"
    private const val KEY_CONFIDENCE = "confidence"
    private const val KEY_DURATION_MS = "durationMs"
    private const val KEY_SAVED_AT_MS = "savedAtMs"
    private const val KEY_BEATS_MS = "beatsMs"

    fun encode(
        grid: RhythmGrid,
        savedAtMs: Long,
    ): String {
        val beats = JSONArray()
        for (timeMs in grid.beatTimesMs) {
            beats.put(Math.round(timeMs * 10f) / 10.0)
        }
        return JSONObject()
            .put(KEY_FORMAT_VERSION, grid.formatVersion)
            .put(KEY_ENGINE, grid.engine)
            .put(KEY_BPM, grid.bpm.toDouble())
            .put(KEY_CONFIDENCE, grid.confidence.toDouble())
            .put(KEY_DURATION_MS, grid.durationMs)
            .put(KEY_SAVED_AT_MS, savedAtMs)
            .put(KEY_BEATS_MS, beats)
            .toString()
    }

    fun decode(text: String): RhythmGrid? {
        val root =
            runCatching { JSONObject(text) }.getOrNull()
                ?: return null
        val beatsJson = root.optJSONArray(KEY_BEATS_MS) ?: return null
        if (beatsJson.length() == 0 || beatsJson.length() > RhythmGrid.MAX_BEATS) return null
        val beats = ArrayList<Float>(beatsJson.length())
        for (i in 0 until beatsJson.length()) {
            val value = beatsJson.optDouble(i, Double.NaN)
            if (!value.isFinite()) return null
            beats += value.toFloat()
        }
        val grid =
            RhythmGrid(
                bpm = root.optDouble(KEY_BPM, Double.NaN).toFloat(),
                beatTimesMs = beats,
                confidence = root.optDouble(KEY_CONFIDENCE, 0.0).toFloat(),
                durationMs = root.optLong(KEY_DURATION_MS, 0L).coerceAtLeast(0L),
                engine = root.optString(KEY_ENGINE, RhythmGrid.ENGINE_ESSENTIA_RHYTHM_2013),
                formatVersion = root.optInt(KEY_FORMAT_VERSION, -1),
            )
        return grid.takeIf { it.isValid }
    }

    fun savedAtMs(text: String): Long = runCatching { JSONObject(text).optLong(KEY_SAVED_AT_MS, 0L) }.getOrDefault(0L)
}
