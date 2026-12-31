package com.asmusic.expressive.ui.audio

/**
 * 流式单声道线性插值重采样器：把源采样率 PCM 转为离线节奏分析要求的 44.1 kHz（Essentia
 * RhythmExtractor2013 固定要求 44100 Hz 单声道输入）。
 *
 * 跨缓冲保留上一采样与下一个输出点在全局输入采样坐标中的位置，因此分块解码的结果与整段一次处理一致。
 * 每个 [process] 最多处理 [MAX_INPUT_SAMPLES] 个输入采样，输出不会超过 [OUT_CAPACITY]。
 * 只用于离线 IO 线程，不要求实时零分配。
 */
class StreamingMonoResampler(
    sourceRateHz: Int,
    targetRateHz: Int = 44_100,
) {
    private val step: Double = sourceRateHz.coerceAtLeast(1).toDouble() / targetRateHz.coerceAtLeast(1).toDouble()

    private var sampleIndex: Long = -1L

    private var previousSample: Float = 0f

    private var nextOutputPosition: Double = 0.0

    /**
     * 重采样 [input] 的前 [inputCount] 个采样并写入 [output] 从 0 开始的位置。
     *
     * @return 写入 [output] 的有效采样数。
     */
    fun process(
        input: FloatArray,
        inputCount: Int,
        output: FloatArray,
    ): Int {
        val count = inputCount.coerceAtMost(input.size).coerceAtLeast(0)
        var written = 0
        for (i in 0 until count) {
            val current = input[i]
            if (sampleIndex < 0L) {
                sampleIndex = 0L
                previousSample = current
                if (written < output.size) output[written++] = current
                nextOutputPosition = step
                continue
            }
            sampleIndex++
            while (nextOutputPosition <= sampleIndex.toDouble() && written < output.size) {
                val fraction = (nextOutputPosition - (sampleIndex - 1).toDouble()).toFloat()
                output[written++] = previousSample + (current - previousSample) * fraction
                nextOutputPosition += step
            }
            previousSample = current
        }
        return written
    }

    companion object {
        /** 输入分块上限；配合 8 kHz 最低源采样率，上采样 5.5 倍后仍小于输出缓冲。 */
        const val MAX_INPUT_SAMPLES: Int = 1_024

        const val OUT_CAPACITY: Int = 8_192
    }
}
