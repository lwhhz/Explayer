package com.kyant.backdrop.catalog

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 创建在线歌单并批量收录歌曲的结果。 */
internal sealed interface CreateWithSongsResult {
    data class Created(
        val playlistId: Long,
        val requestedCount: Int,
        val addedCount: Int,
    ) : CreateWithSongsResult

    data object NotLoggedIn : CreateWithSongsResult

    data object Invalid : CreateWithSongsResult

    data object CreateFailed : CreateWithSongsResult
}

/**
 * 在线歌单写操作仓库：创建歌单、个人歌单歌曲增删 / 重排、非本人歌单收藏 / 取消收藏。
 *
 * 所有写操作都要求已登录，并在同一把互斥锁内串行执行，避免连续拖动 / 快速点击让云端顺序错乱；
 * 写成功后由回调清理本地缓存（歌单歌曲缓存、个人歌单列表、收藏成员缓存），失败不清理。
 */
internal class OnlinePlaylistRepository(
    private val loggedIn: () -> Boolean,
    private val createPlaylistInCloud: suspend (String) -> Long?,
    private val deletePlaylistInCloud: suspend (Long) -> Boolean,
    private val addSongInCloud: suspend (Long, Long) -> Boolean,
    private val addSongsInCloud: suspend (Long, List<Long>) -> Boolean,
    private val removeSongInCloud: suspend (Long, Long) -> Boolean,
    private val reorderSongsInCloud: suspend (Long, List<Long>) -> Boolean,
    private val setSubscribedInCloud: suspend (Long, Boolean) -> Boolean,
    private val fetchSubscribed: suspend (Long) -> Boolean?,
    private val invalidatePlaylist: suspend (Long) -> Unit,
    private val invalidatePersonalPlaylists: suspend () -> Unit,
) {
    private val mutex = Mutex()

    suspend fun create(name: String): Long? {
        val clean = name.trim()
        if (clean.isEmpty() || !loggedIn()) return null
        return mutex.withLock {
            if (!loggedIn()) return@withLock null
            val id = createPlaylistInCloud(clean)?.takeIf { it > 0L } ?: return@withLock null
            invalidatePersonalPlaylists()
            id
        }
    }

    /**
     * 在同一互斥锁内创建歌单并分批收录歌曲，避免创建与加歌之间被其他写操作插队。
     * 创建成功后即使加歌失败也会返回 [CreateWithSongsResult.Created]（addedCount 可能为 0 或部分），
     * 让调用方提示「已创建但加歌失败」，而不是误报创建失败。
     */
    suspend fun createWithSongs(
        name: String,
        songIds: List<Long>,
    ): CreateWithSongsResult {
        val clean = name.trim()
        // 网易云批量加歌接口会让落库后的顺序与提交的 trackIds 相反；在分批前整体反转，
        // 既修正单批收藏（如歌手页 50 首）倒序，也保持跨批恢复时的整体顺序。
        val ids = OnlinePlaylistBatchPolicy.cloudAddOrder(songIds)
        if (!loggedIn()) return CreateWithSongsResult.NotLoggedIn
        if (clean.isEmpty() || ids.isEmpty()) return CreateWithSongsResult.Invalid
        return mutex.withLock {
            if (!loggedIn()) return@withLock CreateWithSongsResult.NotLoggedIn
            val id =
                createPlaylistInCloud(clean)?.takeIf { it > 0L }
                    ?: return@withLock CreateWithSongsResult.CreateFailed
            invalidatePersonalPlaylists()
            var addedCount = 0
            for (chunk in OnlinePlaylistBatchPolicy.chunks(ids)) {
                val chunkOk = runCatching { addSongsInCloud(id, chunk) }.getOrDefault(false)
                if (chunkOk) addedCount += chunk.size
            }
            invalidatePlaylist(id)
            CreateWithSongsResult.Created(
                playlistId = id,
                requestedCount = ids.size,
                addedCount = addedCount,
            )
        }
    }

    suspend fun delete(playlistId: Long): Boolean {
        if (playlistId <= 0L || !loggedIn()) return false
        return mutex.withLock {
            if (!loggedIn()) return@withLock false
            val ok = deletePlaylistInCloud(playlistId)
            if (ok) {
                invalidatePlaylist(playlistId)
                invalidatePersonalPlaylists()
            }
            ok
        }
    }

    suspend fun addSong(
        playlistId: Long,
        songId: Long,
    ): Boolean {
        if (playlistId <= 0L || songId <= 0L || !loggedIn()) return false
        return mutex.withLock {
            if (!loggedIn()) return@withLock false
            val ok = addSongInCloud(playlistId, songId)
            if (ok) invalidatePlaylist(playlistId)
            ok
        }
    }

    suspend fun removeSong(
        playlistId: Long,
        songId: Long,
    ): Boolean {
        if (playlistId <= 0L || songId <= 0L || !loggedIn()) return false
        return mutex.withLock {
            if (!loggedIn()) return@withLock false
            val ok = removeSongInCloud(playlistId, songId)
            if (ok) invalidatePlaylist(playlistId)
            ok
        }
    }

    suspend fun reorder(
        playlistId: Long,
        orderedSongIds: List<Long>,
    ): Boolean {
        if (playlistId <= 0L || orderedSongIds.isEmpty() || !loggedIn()) return false
        if (orderedSongIds.any { it <= 0L }) return false
        return mutex.withLock {
            if (!loggedIn()) return@withLock false
            val ok = reorderSongsInCloud(playlistId, orderedSongIds)
            if (ok) invalidatePlaylist(playlistId)
            ok
        }
    }

    suspend fun setSubscribed(
        playlistId: Long,
        subscribed: Boolean,
    ): Boolean {
        if (playlistId <= 0L || !loggedIn()) return false
        return mutex.withLock {
            if (!loggedIn()) return@withLock false
            val ok = setSubscribedInCloud(playlistId, subscribed)
            if (ok) {
                invalidatePlaylist(playlistId)
                invalidatePersonalPlaylists()
            }
            ok
        }
    }

    suspend fun subscribed(playlistId: Long): Boolean? {
        if (playlistId <= 0L || !loggedIn()) return null
        return fetchSubscribed(playlistId)
    }
}
