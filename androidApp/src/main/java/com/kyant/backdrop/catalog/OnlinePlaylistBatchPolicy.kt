package com.kyant.backdrop.catalog

/**
 * 网易云歌单批量加歌的纯逻辑：过滤非法 ID、去重并按批大小切分。
 * 网易云批量接口对单次请求的 trackIds 数量有限制，超过上限时由调用方分批提交。
 */
internal object OnlinePlaylistBatchPolicy {
    const val DEFAULT_BATCH_SIZE: Int = 100

    fun sanitize(songIds: Iterable<Long>): List<Long> = songIds.filter { it > 0L }.distinct()

    /**
     * 网易云批量加歌接口会让落库后的歌曲顺序与提交的 trackIds 相反，
     * 因此提交前先反转（先清洗去重），保证歌单展示顺序与调用方传入顺序一致。
     */
    fun cloudAddOrder(songIds: Iterable<Long>): List<Long> = sanitize(songIds).reversed()

    fun chunks(
        songIds: Iterable<Long>,
        batchSize: Int = DEFAULT_BATCH_SIZE,
    ): List<List<Long>> {
        val size = batchSize.coerceAtLeast(1)
        return sanitize(songIds).chunked(size)
    }
}
