package com.asmusic.expressive.ui.audio

import com.asmusic.expressive.ui.port.AudioFormatUi
import java.util.Locale
import kotlin.math.roundToInt

/** 播放页音频规格的纯展示格式化：数值缺失时统一显示破折号，不编造未读取到的值。 */
object AudioFormatFormatter {
    const val UNKNOWN = "—"

    fun sampleRate(hz: Int): String {
        if (hz <= 0) return UNKNOWN
        val tenths = (hz / 100.0).roundToInt()
        val khz = hz / 1000.0
        return if (kotlin.math.abs(khz - tenths / 10.0) < 0.005) {
            "${tenths / 10}.${tenths % 10}".trimEnd('0').trimEnd('.') + " kHz"
        } else {
            String.format(Locale.ROOT, "%.2f", khz).trimEnd('0').trimEnd('.') + " kHz"
        }
    }

    fun bitDepth(bits: Int): String = if (bits <= 0) UNKNOWN else "$bits-bit"

    fun bitrate(kbps: Int): String {
        if (kbps <= 0) return UNKNOWN
        if (kbps < 1000) return "$kbps kbps"
        val mbps = kbps / 1000.0
        val formatted =
            if (kbps % 1000 == 0) {
                (kbps / 1000).toString()
            } else {
                String.format(Locale.ROOT, "%.1f", mbps).trimEnd('0').trimEnd('.')
            }
        return "$formatted Mbps"
    }

    fun codec(raw: String?): String = raw?.trim()?.takeIf { it.isNotEmpty() }?.let(::normalizeCodec) ?: UNKNOWN

    /** 合并 ExoPlayer 的 mimeType / codecs 线索为稳定的展示名。 */
    fun normalizeCodec(
        mime: String?,
        codecs: String? = null,
    ): String {
        val m = mime?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val c = codecs?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val combined = "$m $c"
        return when {
            "alac" in combined -> "ALAC"
            "mp4a" in combined || "aac" in combined || m == "audio/mp4a-latm" -> "AAC"
            "opus" in combined -> "Opus"
            "vorbis" in combined -> "Ogg Vorbis"
            "flac" in combined -> "FLAC"
            "wavpack" in combined || m == "audio/wavpack" -> "WavPack"
            "ape" in c.split(',').map(String::trim) || m in setOf("audio/x-ape", "audio/ape", "ape") -> "APE"
            "dsd" in combined || m == "audio/x-dsf" || m == "audio/x-dff" -> "DSD"
            "dts" in combined -> "DTS"
            "eac3" in combined || "ec-3" in combined || "e-ac-3" in combined -> "E-AC-3"
            "ac3" in combined || "ac-3" in combined -> "AC-3"
            m == "audio/mpeg" || m == "audio/mp3" || m == "mp3" -> "MP3"
            "pcm" in combined || m == "audio/raw" -> "PCM"
            m == "audio/wav" || m == "audio/x-wav" || m == "wav" -> "WAV"
            m == "audio/aiff" || m == "audio/x-aiff" || m == "aiff" -> "AIFF"
            "wma" in combined || m == "audio/x-ms-wma" -> "WMA"
            else -> c.takeIf { it.isNotEmpty() } ?: m.takeIf { it.isNotEmpty() } ?: ""
        }
    }

    fun compact(format: AudioFormatUi): String =
        listOf(
            sampleRate(format.sampleRateHz),
            bitDepth(format.bitDepth),
            bitrate(format.bitrateKbps),
            codec(format.codec),
        ).joinToString(" · ")

    fun channels(count: Int): String =
        when {
            count <= 0 -> UNKNOWN
            count == 1 -> "1（单声道）"
            count == 2 -> "2（立体声）"
            else -> "$count 声道"
        }
}

/** 字段级优先级：本地标签（TagLib） > 播放器运行时格式（ExoPlayer） > 解码 PCM 输出 > 列表兜底码率。 */
object AudioFormatMergePolicy {
    fun merge(
        local: AudioFormatUi?,
        runtime: AudioFormatUi?,
        pcm: AudioFormatUi?,
        fallbackBitrateKbps: Int = 0,
    ): AudioFormatUi {
        fun pickInt(field: (AudioFormatUi) -> Int): Int = listOfNotNull(local, runtime, pcm).map(field).firstOrNull { it > 0 } ?: 0
        val codec =
            listOfNotNull(local, runtime)
                .map { it.codec.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?: pcm?.codec?.trim().orEmpty()
        return AudioFormatUi(
            sampleRateHz = pickInt { it.sampleRateHz },
            bitDepth = pickInt { it.bitDepth },
            bitrateKbps =
                listOfNotNull(local, runtime).map { it.bitrateKbps }.firstOrNull { it > 0 }
                    ?: fallbackBitrateKbps.takeIf { it > 0 }
                    ?: 0,
            codec = if (codec.isBlank()) "" else AudioFormatFormatter.normalizeCodec(codec),
            channels = pickInt { it.channels },
        )
    }
}
