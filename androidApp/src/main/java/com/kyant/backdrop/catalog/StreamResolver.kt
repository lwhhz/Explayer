package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.AudioQuality
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 取流 URL 缓存项：除地址外同时保存实际生效档位，缓存命中时不能误报成请求档位。 */
internal data class CachedStream(
    val url: String,
    /** 实际生效档位；空串表示官方未返回档位或来自无法判定档位的第三方脚本。 */
    val effectiveLevel: String,
    val savedAtMs: Long,
)

/**
 * 取流编排（从 [MusicBridgeImpl.resolveStream] 抽出）：
 * 1. 本地歌曲不走取流解析，直接失败；
 * 2. 先查 10 分钟有效的 URL 缓存，命中且探测可用就直接复用（保留实际生效档位）；
 * 3. 网易云：优先请求官方取流，官方在请求档位上返回可用流时直接采用（保证账号可播的
 *    Hi-Res 不会被低档位或脚本结果抢先）；官方失败或只能返回更低档位时，再由已启用的
 *    第三方 JS 音源兜底；
 * 4. QQ / 酷狗：不请求官方音频流，仅由第三方 JS 音源解析候选地址并探测；
 *    未启用任何 JS 音源时直接失败并提示启用音源；
 * 5. 成功结果按 歌曲 + 请求档位 + 有效期 写回缓存；失败携带具体原因返回。
 */
internal class StreamResolver(
    private val scope: CoroutineScope,
    private val cachedUrl: (String) -> CachedStream?,
    private val putCachedUrl: (String, CachedStream) -> Unit,
    private val isPlayable: suspend (String) -> Boolean,
    private val hasEnabledScripts: () -> Boolean,
    private val candidatesFor: suspend (songJson: String, quality: String) -> List<String>,
    private val firstPlayable: suspend (candidates: List<String>, budgetMs: Long) -> String?,
    private val officialUrl: suspend (song: Song, quality: String) -> ResolvedStream?,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun resolve(
        song: Song,
        requestedQuality: String,
    ): ResolvedStream? = resolveOutcome(song, requestedQuality).stream

    suspend fun resolveOutcome(
        song: Song,
        requestedQuality: String,
    ): StreamOutcome {
        // 本地歌曲不需要取流解析；查询 JSON 的字段与各平台 ID 回落都在 StreamCandidatePolicy 里。
        val json =
            StreamCandidatePolicy.songQuery(song)
                ?: return StreamOutcome.failure(StreamFailureReason.Unavailable)
        val cacheKey = "${song.id}:$requestedQuality"
        val cached = cachedUrl(cacheKey)?.takeIf { now() - it.savedAtMs < CACHE_TTL_MS }
        if (cached != null &&
            withTimeoutOrNull(OfficialStreamPolicy.CACHED_PROBE_TIMEOUT_MS) { playable(cached.url) } == true
        ) {
            return StreamOutcome.success(cached.url, cached.effectiveLevel)
        }
        val outcome =
            withTimeoutOrNull<StreamOutcome>(OfficialStreamPolicy.STREAM_TOTAL_BUDGET_MS) {
                when (song.platform) {
                    MusicPlatform.Netease -> resolveNetease(song, json, requestedQuality)
                    MusicPlatform.QQMusic, MusicPlatform.Kugou -> resolveScriptOnly(json, requestedQuality)
                    else -> StreamOutcome.failure(StreamFailureReason.Unavailable)
                }
            } ?: StreamOutcome.failure(StreamFailureReason.Unavailable)
        val stream = outcome.stream
        if (stream != null) {
            putCachedUrl(
                cacheKey,
                CachedStream(
                    url = stream.url,
                    effectiveLevel = stream.effectiveLevel,
                    savedAtMs = now(),
                ),
            )
        }
        return outcome
    }

    private suspend fun resolveNetease(
        song: Song,
        json: String,
        requestedQuality: String,
    ): StreamOutcome {
        val official =
            scope.async(Dispatchers.IO) {
                try {
                    officialUrl(song, requestedQuality)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        if (!hasEnabledScripts()) {
            try {
                val stream = official.await()
                val link = stream?.url?.trim().orEmpty()
                if (stream != null && link.isNotEmpty() && officialUsable(link)) {
                    return StreamOutcome.success(link, stream.effectiveLevel)
                }
                return StreamOutcome.failure(StreamFailureReason.Unavailable)
            } finally {
                official.cancel()
            }
        }
        val scripts =
            scope.async(Dispatchers.IO) {
                delay(OfficialStreamPolicy.SCRIPT_FALLBACK_GRACE_MS)
                try {
                    resolveScriptCandidate(json, requestedQuality)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        try {
            // 官方优先：先等待官方在请求档位上的结果，脚本只在官方未满足请求档位时兜底。
            val earlyOfficial =
                withTimeoutOrNull(OfficialStreamPolicy.OFFICIAL_PRIORITY_WAIT_MS) {
                    official.await()
                }
            if (earlyOfficial != null) {
                val earlyLink = earlyOfficial.url.trim()
                val earlyPlayable = earlyLink.isNotEmpty() && officialUsable(earlyLink)
                if (earlyPlayable &&
                    meetsRequestedQuality(earlyOfficial.effectiveLevel, requestedQuality)
                ) {
                    return StreamOutcome.success(earlyLink, earlyOfficial.effectiveLevel)
                }
                val script =
                    withTimeoutOrNull(OfficialStreamPolicy.SCRIPT_WAIT_AFTER_OFFICIAL_MS) {
                        scripts.await()
                    }
                if (!script.isNullOrBlank()) {
                    // 第三方脚本地址无法确认实际音质，保持空档位，避免展示伪造音质。
                    return StreamOutcome.success(script, "")
                }
                if (earlyPlayable) {
                    return StreamOutcome.success(earlyLink, earlyOfficial.effectiveLevel)
                }
                return StreamOutcome.failure(StreamFailureReason.Unavailable)
            }
            // 官方还在路上：给脚本一段等待时间，但必须留出窗口接收稍晚返回的官方结果。
            val script =
                withTimeoutOrNull(OfficialStreamPolicy.SCRIPT_WAIT_WHILE_OFFICIAL_PENDING_MS) {
                    scripts.await()
                }
            if (!script.isNullOrBlank()) {
                return StreamOutcome.success(script, "")
            }
            val late = official.await()
            val lateLink = late?.url?.trim().orEmpty()
            if (late != null && lateLink.isNotEmpty() && officialUsable(lateLink)) {
                return StreamOutcome.success(lateLink, late.effectiveLevel)
            }
            return StreamOutcome.failure(StreamFailureReason.Unavailable)
        } finally {
            official.cancel()
            scripts.cancel()
        }
    }

    /** QQ / 酷狗：不请求任何官方音频流，只使用用户启用的第三方 JS 音源。 */
    private suspend fun resolveScriptOnly(
        json: String,
        requestedQuality: String,
    ): StreamOutcome {
        if (!hasEnabledScripts()) return StreamOutcome.failure(StreamFailureReason.SourceRequired)
        val best = resolveScriptCandidate(json, requestedQuality)
        return if (best != null) {
            // 脚本音源不提供可验证的实际档位，不能把请求档位当成实际音质展示。
            StreamOutcome.success(best, "")
        } else {
            StreamOutcome.failure(StreamFailureReason.Unavailable)
        }
    }

    private suspend fun resolveScriptCandidate(
        json: String,
        requestedQuality: String,
    ): String? {
        val candidates =
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(OfficialStreamPolicy.NODE_RESOLVE_BUDGET_MS) {
                    runCatching { candidatesFor(json, requestedQuality) }
                        .getOrDefault(emptyList())
                } ?: emptyList()
            }
        // Sources often return a syntactically valid but dead URL (404/403). Probe
        // candidates concurrently so one slow/dead candidate cannot serialize the
        // whole wait; pick the first successful probe within a total budget.
        return firstPlayable(candidates, OfficialStreamPolicy.JS_PROBE_BUDGET_MS)
    }

    private suspend fun playable(url: String): Boolean =
        try {
            isPlayable(url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    /**
     * 官方接口返回的地址只要非空即可当作可用：CDN 的 Range 探测可能长时间不返回
     * （真机实测会被 8 秒总超时误杀，导致明明拿到 Hi-Res 地址却播放失败）。
     * 仅在探测于短超时内明确返回不可用时才判定失败。
     */
    private suspend fun officialUsable(url: String): Boolean =
        withTimeoutOrNull(OfficialStreamPolicy.OFFICIAL_PROBE_TIMEOUT_MS) { playable(url) } ?: true

    private fun meetsRequestedQuality(
        actualLevel: String,
        requestedLevel: String,
    ): Boolean {
        val actual = AudioQuality.fromOrNull(actualLevel.trim()) ?: return false
        val requested = AudioQuality.fromOrNull(requestedLevel.trim()) ?: return true
        return actual.rank >= requested.rank
    }

    companion object {
        const val CACHE_TTL_MS = 10 * 60_000L
    }
}
