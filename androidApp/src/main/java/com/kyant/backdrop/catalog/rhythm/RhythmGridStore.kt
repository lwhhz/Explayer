package com.kyant.backdrop.catalog.rhythm

import com.asmusic.expressive.ui.audio.RhythmGrid
import java.io.File
import java.security.MessageDigest

/**
 * 离线节拍网格的磁盘缓存：`filesDir/rhythm_grids/<sha256>.json`（每曲一个 JSON 文件）。
 *
 * 键由「当前格式/引擎版本 + 音频 URI + 文件字节数 + 文件修改时间」哈希得到：音频文件被替换或修改后
 * 自动落到新键，旧条目由 [prune] 按年龄 / 数量淘汰。缓存只是加速：文件缺失、损坏或版本不符时
 * [read] 返回 null，由调用方重新分析或回退实时节拍钟。
 *
 * 线程模型：磁盘读写应在 IO 线程调用；单个方法是线程安全的。
 */
class RhythmGridStore(
    private val root: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    fun keyFor(
        uri: String,
        sizeBytes: Long,
        modifiedMs: Long,
    ): String {
        val material =
            "v${RhythmGrid.FORMAT_VERSION}|${RhythmGrid.ENGINE_ESSENTIA_RHYTHM_2013}|" +
                "$uri|${sizeBytes.coerceAtLeast(0L)}|${modifiedMs.coerceAtLeast(0L)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    fun fileFor(key: String): File = File(root, "$key.json")

    fun read(key: String): RhythmGrid? =
        synchronized(lock) {
            val file = fileFor(key)
            if (!file.isFile || file.length() <= 0L || file.length() > MAX_ENTRY_BYTES) return@synchronized null
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@synchronized null
            RhythmGridCodec.decode(text)
        }

    fun write(
        key: String,
        grid: RhythmGrid,
    ): Boolean =
        synchronized(lock) {
            if (!grid.isValid) return@synchronized false
            runCatching {
                if (!root.exists() && !root.mkdirs() && !root.isDirectory) return@synchronized false
                val file = fileFor(key)
                val tmp = File(root, "$key.json.tmp")
                tmp.writeText(RhythmGridCodec.encode(grid, clock()), Charsets.UTF_8)
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    return@synchronized false
                }
                true
            }.getOrDefault(false)
        }

    fun cachedCount(): Int = synchronized(lock) { listJsonFiles().size }

    /**
     * 淘汰过期与超量条目；只在启动初始化时于 IO 线程调用。
     *
     * @return 删除的文件数。
     */
    fun prune(
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
        maxFiles: Int = DEFAULT_MAX_FILES,
    ): Int =
        synchronized(lock) {
            val now = clock()
            val files = listJsonFiles().sortedBy { it.lastModified() }
            var removed = 0
            val kept = ArrayList<File>(files.size)
            for (file in files) {
                val age = now - file.lastModified()
                if (age > maxAgeMs || file.length() <= 0L || file.length() > MAX_ENTRY_BYTES) {
                    if (file.delete()) removed++
                } else {
                    kept += file
                }
            }
            val overflow = kept.size - maxFiles.coerceAtLeast(1)
            if (overflow > 0) {
                for (i in 0 until overflow) {
                    if (kept[i].delete()) removed++
                }
            }
            removed
        }

    private fun listJsonFiles(): List<File> =
        root
            .listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.toList()
            .orEmpty()

    companion object {
        const val ROOT_DIR_NAME: String = "rhythm_grids"

        const val DEFAULT_MAX_FILES: Int = 400

        const val DEFAULT_MAX_AGE_MS: Long = 90L * 24L * 60L * 60L * 1000L

        private const val MAX_ENTRY_BYTES: Long = 2L * 1024L * 1024L
    }
}
