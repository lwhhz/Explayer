package com.kyant.backdrop.catalog

/**
 * 下载文件名与标题里的历史后缀处理。
 *
 * 旧版下载文件名形如「歌手 - 歌名 [1a2b3c4d].flac」，方括号内是 syntheticSongId 的十六进制
 * 表示，只用于避免重名，不应出现在界面标题或文件名里。新版下载不再追加该后缀；这里集中
 * 兼容清理旧文件、MediaStore 标题与未带扩展名的展示名。
 */
internal object DownloadNamePolicy {
    private val legacySuffix = Regex("""(?i) \[-?[0-9a-f]+\](?: \(\d+\))?$""")

    fun cleanTitle(value: String?): String? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return legacySuffix.replace(raw, "").trim().ifBlank { null }
    }

    fun cleanFileName(fileName: String): String {
        val trimmed = fileName.trim()
        if (trimmed.isEmpty()) return trimmed
        val dot = trimmed.lastIndexOf('.')
        val hasExtension = dot > 0 && dot < trimmed.length - 1 && trimmed.length - dot - 1 <= 8
        val stem = if (hasExtension) trimmed.substring(0, dot) else trimmed
        val extension = if (hasExtension) trimmed.substring(dot) else ""
        val cleanStem = legacySuffix.replace(stem, "").trim().ifBlank { stem }
        return cleanStem + extension
    }

    fun cleanFileStem(fileName: String): String {
        val cleaned = cleanFileName(fileName)
        return cleanTitle(cleaned.substringBeforeLast('.', cleaned)) ?: cleaned.substringBeforeLast('.', cleaned)
    }
}
