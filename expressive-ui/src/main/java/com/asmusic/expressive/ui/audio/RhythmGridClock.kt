package com.asmusic.expressive.ui.audio

import kotlin.math.abs

/**
 * 离线网格节拍时钟：把 [RhythmGrid] 的拍点时间戳映射成由播放位置驱动的 beat 事件流。
 *
 * 与实时 [BeatClock] 不同，它不需要暖机、不依赖 ODF，也不会因段落变化而漂移：只要播放位置
 * 越过网格里的下一个拍点就发一拍。[beatSeq] 只在「真正发拍」或「重锚」时自增，供
 * `MusicPulseState` 按序号增量消费；重锚时 [beatStrength] 置 0，UI 只对齐序号、不补发脉冲。
 *
 * 语义：
 * - [attach] 换曲或离线网格首次就绪：序号 +1、强度 0，从当前位置之后的第一拍开始；
 * - 正常播放：跨过拍点只发一拍（UI 掉帧跨过多拍也只补一次，不连环爆发），强度按网格置信度
 *   映射到 0.72..1；
 * - seek / 大幅位置跳变（> [MAX_PLAYBACK_STEP_MS] 或位置回退）：重锚到新位置，不误触发脉冲；
 * - 暂停：冻结，不补发暂停期间错过的拍；暂停中 seek 也在恢复前重新锚定；
 * - 超出最后一个网格拍点（如长曲只分析了前段）：不再发拍，由调用方决定是否回退实时节拍钟。
 *
 * 约束：只打算在 UI 帧线程调用（[onPosition] 不分配临时对象）；所有状态仅在调用线程读写。
 */
class RhythmGridClock {
    /** 最近一次发拍 / 重锚的累计序号；attach 后首次采样前保持旧值。 */
    var beatSeq: Int = 0
        private set

    /** 最近一拍的强度（0.72..1），重锚或未发拍时为 0。 */
    var beatStrength: Float = 0f
        private set

    /** 离线网格 BPM；未 attach 有效网格时为 0。 */
    var bpm: Float = 0f
        private set

    /** 离线网格置信度（0..1）；未 attach 有效网格时为 0。 */
    var beatConfidence: Float = 0f
        private set

    /** 当前是否持有有效网格。 */
    var isActive: Boolean = false
        private set

    private var grid: RhythmGrid? = null

    private var beats: List<Float> = emptyList()

    private var nextIndex: Int = 0

    private var lastPositionMs: Long = Long.MIN_VALUE

    /**
     * 绑定新曲目的离线网格并重锚到 [positionMs]。
     *
     * 传入 null 或 [RhythmGrid.isValid] 为 false 的网格会解绑（调用方应回退实时节拍钟）；
     * 解绑不清零 [beatSeq]，避免序号回退让 UI 误判为新拍。
     */
    fun attach(
        grid: RhythmGrid?,
        positionMs: Long,
    ) {
        if (grid == null || !grid.isValid) {
            detach()
            return
        }
        this.grid = grid
        beats = grid.beatTimesMs
        bpm = grid.bpm
        beatConfidence = grid.confidence.coerceIn(0f, 1f)
        isActive = true
        beatStrength = 0f
        beatSeq++
        nextIndex = upperBound(positionMs)
        lastPositionMs = positionMs
    }

    /** 解绑网格并回到未激活状态；保留 [beatSeq] 单调，不触发脉冲。 */
    fun detach() {
        grid = null
        beats = emptyList()
        nextIndex = 0
        lastPositionMs = Long.MIN_VALUE
        beatStrength = 0f
        bpm = 0f
        beatConfidence = 0f
        isActive = false
    }

    /**
     * 喂入当前播放位置与播放状态；返回本次是否发出了一个离线拍点。
     *
     * [positionMs] 是播放器真实播放位置（毫秒），与网格拍点同一时间基准。
     */
    fun onPosition(
        positionMs: Long,
        isPlaying: Boolean,
    ): Boolean {
        val currentGrid = grid ?: return false
        if (!isPlaying) {
            // 暂停时位置通常不动；若暂停中 seek，提前把下一拍索引移到新位置之后。
            if (lastPositionMs != Long.MIN_VALUE && abs(positionMs - lastPositionMs) > PAUSE_SEEK_TOLERANCE_MS) {
                nextIndex = upperBound(positionMs)
                beatStrength = 0f
            }
            lastPositionMs = positionMs
            return false
        }
        val previousPositionMs = lastPositionMs
        lastPositionMs = positionMs
        if (previousPositionMs != Long.MIN_VALUE &&
            (positionMs < previousPositionMs || positionMs - previousPositionMs > MAX_PLAYBACK_STEP_MS)
        ) {
            reanchor(positionMs)
            return false
        }
        if (nextIndex >= beats.size) return false
        if (positionMs < beats[nextIndex]) return false
        // 跨过一拍（可能因 UI 掉帧跨过多个拍点）：只发一次，索引推进到当前位置之后。
        nextIndex = upperBound(positionMs)
        beatStrength = strengthFor(currentGrid)
        beatSeq++
        return true
    }

    private fun reanchor(positionMs: Long) {
        // 序号前进但强度为 0：UI 只同步序号，不把 seek 当作一拍触发脉冲/短环。
        beatSeq++
        beatStrength = 0f
        nextIndex = upperBound(positionMs)
    }

    private fun upperBound(positionMs: Long): Int {
        var low = 0
        var high = beats.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (beats[mid] <= positionMs) low = mid + 1 else high = mid
        }
        return low
    }

    private fun strengthFor(grid: RhythmGrid): Float =
        (MIN_GRID_STRENGTH + (1f - MIN_GRID_STRENGTH) * grid.confidence.coerceIn(0f, 1f))
            .coerceIn(MIN_GRID_STRENGTH, 1f)

    private companion object {
        /** 单次采样间隔超过 750 ms 视为 seek / 卡顿跳变，重锚而不是迟到的脉冲。 */
        const val MAX_PLAYBACK_STEP_MS: Long = 750L

        /** 暂停期间位置变化超过 80 ms 视为 seek，恢复后从新位置之后继续。 */
        const val PAUSE_SEEK_TOLERANCE_MS: Long = 80L

        /** 网格拍点最低脉冲强度，保持与实时节拍钟一致的明显度。 */
        const val MIN_GRID_STRENGTH: Float = 0.72f
    }
}
