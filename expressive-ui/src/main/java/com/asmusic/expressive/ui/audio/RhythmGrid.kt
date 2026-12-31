package com.asmusic.expressive.ui.audio

/**
 * 离线预分析得到的曲目节拍网格：BPM 与每拍相对曲目起点的毫秒时间戳。
 *
 * 由宿主后台线程调用离线分析器生成并落盘；播放时交给 [RhythmGridClock] 按播放位置发拍。
 * [formatVersion] 与 [engine] 用于缓存失效：分析引擎或字段语义变更时旧缓存不再复用。
 * 网格不合法（BPM 越界、拍点为空/乱序/含非有限值）时 [isValid] 为 false，调用方必须回退实时节拍钟。
 */
data class RhythmGrid(
    val bpm: Float,
    val beatTimesMs: List<Float>,
    val confidence: Float = 0f,
    val durationMs: Long = 0L,
    val engine: String = ENGINE_ESSENTIA_RHYTHM_2013,
    val formatVersion: Int = FORMAT_VERSION,
) {
    /** 是否可作为离线优先网格使用；O(n) 校验只应在载入/切换曲目时调用。 */
    val isValid: Boolean
        get() {
            if (formatVersion != FORMAT_VERSION) return false
            if (!bpm.isFinite() || bpm < MIN_BPM || bpm > MAX_BPM) return false
            if (!confidence.isFinite() || confidence < 0f) return false
            if (beatTimesMs.isEmpty() || beatTimesMs.size > MAX_BEATS) return false
            var previous = -1f
            for (timeMs in beatTimesMs) {
                if (!timeMs.isFinite() || timeMs < 0f || timeMs <= previous) return false
                previous = timeMs
            }
            return true
        }

    companion object {
        const val FORMAT_VERSION: Int = 2

        const val ENGINE_ESSENTIA_RHYTHM_2013: String = "essentia-rhythm2013-multifeature"

        const val MIN_BPM: Float = 30f

        const val MAX_BPM: Float = 240f

        const val MAX_BEATS: Int = 30_000
    }
}
