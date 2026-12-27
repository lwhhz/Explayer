package com.kyant.backdrop.catalog.expressive

import com.asmusic.expressive.ui.port.FolderPlaylistMeta
import com.kyant.backdrop.catalog.appstore.music.Song
import org.json.JSONArray

/**
 * 文件夹本地歌单的匹配状态策略：
 * - 联网匹配成功，或本地文件已同时具备内嵌封面与内嵌歌词（例如通过 Lyrico 外部编辑补齐），
 *   都视为“已匹配”；
 * - 受管歌曲的联网匹配 URI 单独落盘，方便 Lyrico 写回标签后与本地完整状态合并重算；
 * - 旧数据没有 URI 列表时，用旧 matched 计数与未内嵌完整但带在线封面回退的歌曲做保守对账。
 */
internal object FolderPlaylistMatchPolicy {
    private val SETTLED_STATUSES =
        setOf(
            FolderPlaylistMeta.ADAPT_COMPLETED,
            FolderPlaylistMeta.ADAPT_PARTIAL,
            FolderPlaylistMeta.ADAPT_UNMATCHED,
        )

    fun isLocallyComplete(song: Song): Boolean = song.hasEmbeddedArtwork && song.hasEmbeddedLyrics

    fun encodeMatchedUris(uris: Set<String>): String {
        val array = JSONArray()
        uris.filter { it.isNotBlank() }.sorted().forEach(array::put)
        return array.toString()
    }

    fun decodeMatchedUris(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return runCatching {
            val array = JSONArray(raw)
            buildSet {
                for (index in 0 until array.length()) {
                    array
                        .optString(index)
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let(::add)
                }
            }
        }.getOrDefault(emptySet())
    }

    fun matchedManagedUris(
        metadata: Map<String, String>,
        managed: List<Song>,
    ): Set<String> {
        val managedUris = managed.mapTo(mutableSetOf()) { it.sourceId }
        return decodeMatchedUris(metadata[FolderPlaylistMeta.KEY_ADAPT_MATCHED_URIS])
            .filterTo(linkedSetOf()) { it in managedUris }
    }

    fun countMatched(
        managed: List<Song>,
        onlineMatchedUris: Set<String>,
    ): Int = managed.count { it.sourceId in onlineMatchedUris || isLocallyComplete(it) }

    fun statusFor(
        total: Int,
        matched: Int,
    ): String =
        when {
            total == 0 || matched >= total -> FolderPlaylistMeta.ADAPT_COMPLETED
            matched > 0 -> FolderPlaylistMeta.ADAPT_PARTIAL
            else -> FolderPlaylistMeta.ADAPT_UNMATCHED
        }

    /**
     * 根据当前歌曲重算文件夹歌单匹配状态。
     *
     * @param includeUnsettled 为 true 时（Lyrico 保存后的即时刷新），待适配/失败/无状态歌单在全部
     *   受管歌曲本地完整时也可直接升级为已匹配；否则保留原状态，交给后台联网适配继续处理。
     */
    fun reconcile(
        metadata: Map<String, String>,
        songs: List<Song>,
        treeUri: String,
        now: Long,
        includeUnsettled: Boolean = false,
    ): Map<String, String> {
        val managed = songs.filter { FolderPlaylistAdapter.isManaged(it, treeUri) }
        if (managed.isEmpty()) return metadata
        val status = metadata[FolderPlaylistMeta.KEY_ADAPT_STATUS]
        val settled = status in SETTLED_STATUSES
        if (!settled) {
            if (!includeUnsettled || status == FolderPlaylistMeta.ADAPT_RUNNING) return metadata
            if (managed.any { !isLocallyComplete(it) }) return metadata
            return metadata +
                mapOf(
                    FolderPlaylistMeta.KEY_ADAPT_STATUS to FolderPlaylistMeta.ADAPT_COMPLETED,
                    FolderPlaylistMeta.KEY_ADAPT_TOTAL to managed.size.toString(),
                    FolderPlaylistMeta.KEY_ADAPT_MATCHED to managed.size.toString(),
                    FolderPlaylistMeta.KEY_ADAPT_UPDATED_AT to now.toString(),
                )
        }
        val hasMatchedUris = metadata.containsKey(FolderPlaylistMeta.KEY_ADAPT_MATCHED_URIS)
        val onlineMatched = matchedManagedUris(metadata, managed)
        val previousMatched =
            metadata[FolderPlaylistMeta.KEY_ADAPT_MATCHED]
                ?.toIntOrNull()
                ?.coerceIn(0, managed.size)
                ?: 0
        val candidateMatched =
            managed.count { song ->
                song.sourceId in onlineMatched ||
                    isLocallyComplete(song) ||
                    (!hasMatchedUris && !song.coverUrl.isNullOrBlank())
            }
        val matched = if (hasMatchedUris) candidateMatched else maxOf(candidateMatched, previousMatched)
        val total = managed.size
        val targetStatus = statusFor(total, matched)
        val currentTotal = metadata[FolderPlaylistMeta.KEY_ADAPT_TOTAL]?.toIntOrNull()
        val currentMatched = metadata[FolderPlaylistMeta.KEY_ADAPT_MATCHED]?.toIntOrNull()
        if (status == targetStatus && currentTotal == total && currentMatched == matched) return metadata
        return metadata +
            mapOf(
                FolderPlaylistMeta.KEY_ADAPT_STATUS to targetStatus,
                FolderPlaylistMeta.KEY_ADAPT_TOTAL to total.toString(),
                FolderPlaylistMeta.KEY_ADAPT_MATCHED to matched.toString(),
                FolderPlaylistMeta.KEY_ADAPT_UPDATED_AT to now.toString(),
            )
    }
}
