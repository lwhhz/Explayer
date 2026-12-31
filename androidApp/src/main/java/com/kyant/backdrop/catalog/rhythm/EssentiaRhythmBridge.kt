package com.kyant.backdrop.catalog.rhythm

/**
 * Essentia lightweight（v2.1-beta5，RhythmExtractor2013 multifeature）的 JNI 桥。
 *
 * 原生库 `libessentia_rhythm.so` 只导出本对象的 4 个 native 方法；加载失败时 [isAvailable] 为 false，
 * 上层直接回退实时节拍钟。PCM 以 44.1 kHz 单声道 float 分块喂入，原生侧累积后一次性计算，
 * 计算结束立即释放整曲缓冲。
 */
internal object EssentiaRhythmBridge {
    private const val LIBRARY_NAME = "essentia_rhythm"

    val isAvailable: Boolean by lazy {
        runCatching { System.loadLibrary(LIBRARY_NAME) }.isSuccess
    }

    fun create(
        sampleRateHz: Int,
        expectedSamples: Int,
    ): Long {
        if (!isAvailable) return 0L
        return runCatching { nativeCreate(sampleRateHz, expectedSamples) }.getOrDefault(0L)
    }

    fun feed(
        handle: Long,
        samples: FloatArray,
        count: Int,
    ): Boolean {
        if (handle == 0L || count <= 0) return false
        return runCatching { nativeFeed(handle, samples, count) }.getOrDefault(false)
    }

    /** 返回 `[bpm, confidence, tickSeconds...]`；失败 / 无有效 BPM 返回 null。 */
    fun finish(handle: Long): FloatArray? {
        if (handle == 0L) return null
        return runCatching { nativeFinish(handle) }.getOrNull()
    }

    fun destroy(handle: Long) {
        if (handle == 0L) return
        runCatching { nativeDestroy(handle) }
    }

    @JvmStatic
    external fun nativeCreate(
        sampleRateHz: Int,
        expectedSamples: Int,
    ): Long

    @JvmStatic
    external fun nativeFeed(
        handle: Long,
        samples: FloatArray,
        count: Int,
    ): Boolean

    @JvmStatic
    external fun nativeFinish(handle: Long): FloatArray?

    @JvmStatic
    external fun nativeDestroy(handle: Long)
}
