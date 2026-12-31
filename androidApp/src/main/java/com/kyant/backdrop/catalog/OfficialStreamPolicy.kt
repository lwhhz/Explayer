package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.AudioQuality
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared policy for stream resolution priority and Netease official fallback.
 *
 * Netease official play/url is tried first at the requested level; lower levels are
 * only attempted after the higher level fails, so a fast lower-quality response can
 * never preempt the requested Hi-Res stream. JS sources are used as a fallback when
 * the official endpoint fails or cannot reach the requested level. QQ / Kugou audio
 * streams never request official endpoints and are resolved only by enabled JS
 * sources; failure copy is handled by [PlatformStreamPolicy].
 */
internal object OfficialStreamPolicy {
    /** Total budget for one official stream resolution (all levels + legacy API). */
    const val TOTAL_BUDGET_MS = 5_000L

    /** Per-level timeout while walking the ordered quality ladder. */
    const val PREFERRED_ATTEMPT_TIMEOUT_MS = 1_500L

    /** Stagger between quality-level attempts (retained for non-ordered callers). */
    const val ATTEMPT_STAGGER_MS = 120L

    /** How long the official stream gets to answer before JS fallback is awaited. */
    const val OFFICIAL_PRIORITY_WAIT_MS = 2_200L

    /** Small head start for the official endpoint before starting JS resolution. */
    const val SCRIPT_FALLBACK_GRACE_MS = 350L

    /**
     * Official URLs are trusted if a liveness probe hangs longer than this (some Netease
     * CDNs stall Range probes); the probe only rejects an explicit 4xx/5xx quickly.
     */
    const val OFFICIAL_PROBE_TIMEOUT_MS = 600L

    /** How long to wait for JS fallback when the official endpoint already returned. */
    const val SCRIPT_WAIT_AFTER_OFFICIAL_MS = 3_500L

    /** How long to wait for JS fallback while the official endpoint is still pending. */
    const val SCRIPT_WAIT_WHILE_OFFICIAL_PENDING_MS = 2_600L

    /** Cached URL liveness probe cap before resolving a fresh stream. */
    const val CACHED_PROBE_TIMEOUT_MS = 1_200L

    /** Cap for one QuickJS source-resolution batch. */
    const val NODE_RESOLVE_BUDGET_MS = 4_500L

    /** Cap for probing JS candidate URLs before falling back. */
    const val JS_PROBE_BUDGET_MS = 3_500L

    /** End-to-end cap for resolving one playable URL. */
    const val STREAM_TOTAL_BUDGET_MS = 8_000L

    fun levelsFor(level: String): List<String> =
        when (level) {
            "jymaster" -> listOf("jymaster", "sky", "jyeffect", "hires", "lossless", "exhigh", "standard")

            "sky" -> listOf("sky", "jyeffect", "hires", "lossless", "exhigh", "standard")

            "jyeffect" -> listOf("jyeffect", "hires", "lossless", "exhigh", "standard")

            // Hi-Res 不可用时优先退到无损，而不是跳到环绕声或极高。
            "hires" -> listOf("hires", "lossless", "exhigh", "standard")

            "lossless" -> listOf("lossless", "hires", "jyeffect", "exhigh", "standard")

            "exhigh" -> listOf("exhigh", "lossless", "standard")

            else -> listOf("standard")
        }.distinct()

    /**
     * 判断接口返回的实际档位是否达到本次请求候选档位。
     * 网易云 v1 取流接口在曲库缺少请求档位时可能直接返回降档后的 level（例如请求 hires
     * 返回 exhigh）；必须拒绝这种降档结果并继续尝试下一候选档位，而不是把降档结果当作成功。
     * 缺少 level 的响应无法验证档位，同样视为不满足。
     */
    fun meetsRequestedQuality(
        actualLevel: String,
        requestedLevel: String,
    ): Boolean {
        val actual = AudioQuality.fromOrNull(actualLevel.trim()) ?: return false
        val requested = AudioQuality.fromOrNull(requestedLevel.trim()) ?: return true
        return actual.rank >= requested.rank
    }

    fun shouldFallbackToOfficial(platform: MusicPlatform): Boolean = platform == MusicPlatform.Netease

    /**
     * 官方取流返回的 CDN 地址可能是 http://，而 App 禁止全局明文流量；
     * 网易云媒体 CDN 同时支持 HTTPS，所以统一升级协议，不放开 cleartext 策略。
     */
    fun normalizeOfficialUrl(url: String): String {
        val trimmed = url.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring("http://".length)
        } else {
            trimmed
        }
    }

    fun failureMessage(
        platform: MusicPlatform,
        reason: StreamFailureReason? = null,
    ): String =
        when (platform) {
            MusicPlatform.Netease -> {
                "无法播放：JS 音源与网易云官方接口均未返回可用地址"
            }

            MusicPlatform.QQMusic, MusicPlatform.Kugou -> {
                PlatformStreamPolicy.failureMessage(platform, reason, switchingQuality = false)
            }

            MusicPlatform.Local -> {
                "无法播放：本地文件不可用"
            }
        }

    fun qualityFailureMessage(
        platform: MusicPlatform,
        reason: StreamFailureReason? = null,
    ): String =
        when (platform) {
            MusicPlatform.Netease -> {
                "无法解析当前音质：JS 音源与网易云官方接口均未返回可用地址"
            }

            MusicPlatform.QQMusic, MusicPlatform.Kugou -> {
                PlatformStreamPolicy.failureMessage(platform, reason, switchingQuality = true)
            }

            MusicPlatform.Local -> {
                "无法解析当前音质：本地文件使用保存时的音质"
            }
        }

    /**
     * Tries [attempts] strictly in order: each attempt gets [attemptTimeoutMs] (capped
     * by the remaining [budgetMs]) before the next lower-quality attempt is allowed to
     * start. This prevents a fast lower level from winning the race against the requested
     * level while still bounding total resolution time.
     */
    suspend fun <T : Any> orderedSuccess(
        budgetMs: Long,
        attemptTimeoutMs: Long,
        attempts: List<suspend () -> T?>,
    ): T? =
        coroutineScope {
            if (attempts.isEmpty()) return@coroutineScope null
            val deadlineNanos = System.nanoTime() + budgetMs * 1_000_000L
            for (attempt in attempts) {
                val remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0L) break
                val result = CompletableDeferred<T?>()
                val job =
                    launch(Dispatchers.IO) {
                        val value =
                            try {
                                attempt()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        result.complete(value)
                    }
                val value =
                    withTimeoutOrNull(minOf(attemptTimeoutMs, remainingMs)) {
                        result.await()
                    }
                job.cancel()
                if (value != null) return@coroutineScope value
            }
            null
        }

    /**
     * Runs all [attempts], starting them one after another with [staggerMs]
     * delay, and returns the first non-null result. All remaining attempts are
     * cancelled as soon as a result arrives or [budgetMs] elapses.
     */
    suspend fun <T : Any> firstSuccess(
        budgetMs: Long,
        staggerMs: Long,
        attempts: List<suspend () -> T?>,
    ): T? =
        coroutineScope {
            if (attempts.isEmpty()) return@coroutineScope null
            val winner = CompletableDeferred<T?>()
            val remaining = AtomicInteger(attempts.size)
            val jobs =
                attempts.mapIndexed { index, attempt ->
                    launch(Dispatchers.IO) {
                        if (index > 0) delay(index * staggerMs)
                        val value =
                            try {
                                attempt()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        if (value != null) {
                            winner.complete(value)
                        } else if (remaining.decrementAndGet() == 0) {
                            winner.complete(null)
                        }
                    }
                }
            val result = withTimeoutOrNull(budgetMs) { winner.await() }
            jobs.forEach { it.cancel() }
            result
        }
}
