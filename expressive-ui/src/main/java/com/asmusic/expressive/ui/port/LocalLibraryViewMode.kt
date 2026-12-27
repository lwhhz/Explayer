package com.asmusic.expressive.ui.port

/** 本地歌曲分区的临时展示方式：文件夹树逐级浏览，或平铺全部歌曲。 */
enum class LocalLibraryViewMode(
    val label: String,
) {
    Folders("文件夹视图"),
    AllSongs("所有歌曲视图"),
}
