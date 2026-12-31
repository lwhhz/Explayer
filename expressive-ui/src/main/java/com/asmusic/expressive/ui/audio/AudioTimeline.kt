package com.asmusic.expressive.ui.audio

/**
 * 环形缓冲 + epoch 锚定：把播放器此刻的播放位置映射到对应的历史分析帧。
 *
 * 生产端（音频线程）：
 * - [onFrame] 追加一帧，[SpectralFeatures.streamMs] 是窗口中心相对本段流起点的输出 PCM 时间；
 * - [onFlush] 在 PCM 流被 flush / 重置（seek、切歌、换格式）时清空历史并把 [epoch] 加一，
 *   随后新帧的 streamMs 从 0 重新计时。
 *
 * 消费端（UI 线程）：
 * - [frameForPosition] 传入播放器真实播放位置（毫秒）。第一次看到某个 [epoch] 时把当时的播放位置记为
 *   基准 `epochBaseMs`（seek 后播放位置立即跳到目标、切歌为 0），之后 `targetStreamMs = positionMs −
 *   epochBaseMs`，再用 [frameAt] 取最接近目标的帧。分析点在 AudioTrack 之前，最新帧比声音早
 *   0.25–0.75 s；按播放位置取旧帧，返回的才是「此刻正在听到」的那一段。
 *
 * 回退规则（不阻塞、不抛异常，也绝不返回其他 epoch 的帧）：
 * - 缓冲为空 → null；
 * - target 早于最旧帧（刚 flush 的头几帧，或目标已滑出窗口）→ 最旧帧；
 * - target 晚于最新帧（解码暂时没追上播放位置）→ 最新帧；
 * - 其余 → streamMs 离 target 最近的一帧（误差 ≤ 半个 hop ≈ 5.8 ms）。
 *
 * 线程安全：公开方法都在同一把短锁内完成；音频线程的 [onFrame] 只写一个数组槽位，不分配内存。
 */
class AudioTimeline(
    capacity: Int = DEFAULT_CAPACITY,
) {
    private val lock = Any()

    private val frames = arrayOfNulls<SpectralFeatures>(capacity.coerceAtLeast(MIN_CAPACITY))

    private val capacity: Int = frames.size

    private var oldestIndex: Int = 0

    private var size: Int = 0

    private var anchoredEpoch: Int = -1

    private var baseMs: Long = 0L

    /** 每发生一次 PCM flush / 重置自增；seek、切歌、换格式都会开启新 epoch。 */
    @Volatile
    var epoch: Int = 0
        private set

    /** 当前缓冲里的帧数（≤ 容量）。 */
    val frameCount: Int
        get() = synchronized(lock) { size }

    /** 最旧一帧的 streamMs；缓冲为空时为 null。 */
    val earliestStreamMs: Float?
        get() = synchronized(lock) { if (size == 0) null else frames[oldestIndex]?.streamMs }

    /** 最新一帧的 streamMs；缓冲为空时为 null。 */
    val latestStreamMs: Float?
        get() =
            synchronized(lock) {
                if (size == 0) null else frames[(oldestIndex + size - 1) % capacity]?.streamMs
            }

    /** 当前 epoch 已锚定的基准播放位置（毫秒）；本 epoch 还没被 [frameForPosition] 看过时为 null。 */
    val anchorBaseMs: Long?
        get() = synchronized(lock) { if (anchoredEpoch == epoch) baseMs else null }

    /** 音频线程调用：追加一帧。 */
    fun onFrame(frame: SpectralFeatures) {
        synchronized(lock) {
            if (size < capacity) {
                frames[(oldestIndex + size) % capacity] = frame
                size++
            } else {
                frames[oldestIndex] = frame
                oldestIndex = (oldestIndex + 1) % capacity
            }
        }
    }

    /** 音频线程调用：PCM 流被 flush / 重置，清空历史并开启新 epoch。 */
    fun onFlush() {
        synchronized(lock) {
            frames.fill(null)
            oldestIndex = 0
            size = 0
            epoch++
        }
    }

    /** 取 streamMs 离 [streamMs] 最近的一帧；缓冲为空返回 null，越界时钳到最旧 / 最新帧。 */
    fun frameAt(streamMs: Float): SpectralFeatures? = synchronized(lock) { frameAtLocked(streamMs) }

    /**
     * 取「此刻听到的播放位置」对应的帧；缓冲为空返回 null（仍会锚定基准，供后续帧到来后直接换算）。
     * 同一个 epoch 只在第一次调用时锚定基准，后续调用不改变基准。
     */
    fun frameForPosition(positionMs: Long): SpectralFeatures? =
        synchronized(lock) {
            if (anchoredEpoch != epoch) {
                anchoredEpoch = epoch
                baseMs = positionMs
            }
            val targetMs = (positionMs - baseMs).coerceAtLeast(0L).toFloat()
            frameAtLocked(targetMs)
        }

    private fun frameAtLocked(targetMs: Float): SpectralFeatures? {
        if (size == 0) return null
        var low = 0
        var high = size - 1
        while (low < high) {
            val mid = (low + high) ushr 1
            val midFrame = frames[(oldestIndex + mid) % capacity] ?: return null
            if (midFrame.streamMs < targetMs) low = mid + 1 else high = mid
        }
        val upper = frames[(oldestIndex + low) % capacity] ?: return null
        if (low == 0) return upper
        val lower = frames[(oldestIndex + low - 1) % capacity] ?: return upper
        // 选离 target 更近的一帧；等距时取较早的一帧，越界（target 晚于最新帧）自然落到最新帧。
        return if (targetMs - lower.streamMs <= upper.streamMs - targetMs) lower else upper
    }

    companion object {
        /** 约 3 秒（86 帧/秒 × 3 s ≈ 258 帧），足以覆盖 250–750 ms 的 PCM 预缓冲并留出余量。 */
        const val DEFAULT_CAPACITY: Int = 256

        private const val MIN_CAPACITY = 8
    }
}
