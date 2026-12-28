@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.asmusic.expressive.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.design.AppSpacing
import com.asmusic.expressive.ui.design.ExpressiveShapes
import com.asmusic.expressive.ui.design.toExpressiveShape
import com.asmusic.expressive.ui.port.DownloadTaskStatusUi
import com.asmusic.expressive.ui.port.DownloadTaskUi
import java.util.Locale
import kotlin.math.floor

/** 独立下载任务行：仅封面、歌名、进度条、网速、百分比；不向共享 TrackRow 塞下载开关。 */
@Composable
fun DownloadTaskRow(
    task: DownloadTaskUi,
    modifier: Modifier = Modifier,
) {
    val fraction = task.fraction
    val percentText = downloadTaskPercentText(fraction)
    val speedText = formatDownloadSpeed(task.speedBytesPerSecond)
    val supporting =
        if (task.status == DownloadTaskStatusUi.Downloading) {
            speedText
        } else {
            task.status.label
        }
    val percentState = if (fraction != null) "已下载 $percentText" else "进度未知"
    val semanticState =
        if (task.status == DownloadTaskStatusUi.Downloading) {
            "$percentState，网速 $speedText"
        } else {
            "$percentState，${task.status.label}"
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .heightIn(min = 72.dp)
                .clearAndSetSemantics {
                    contentDescription = "正在下载：${task.title}，$semanticState"
                }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = task.coverUrl,
            contentDescription = null,
            modifier = Modifier.size(52.dp),
            shape = ExpressiveShapes.trackCover(task.id).toExpressiveShape(),
            edgeDp = 256,
        )
        Spacer(Modifier.width(AppSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val progressModifier = Modifier.fillMaxWidth().height(4.dp)
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = progressModifier,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.secondaryContainer,
                )
            } else {
                LinearProgressIndicator(
                    modifier = progressModifier,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.secondaryContainer,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = percentText,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 40.dp),
        )
    }
}

/** 百分比：按已下载比例向下取整，只有到达 100% 才显示 100%；总量未知时显示占位符。 */
internal fun downloadTaskPercentText(fraction: Float?): String {
    if (fraction == null) return "—"
    val percent = floor(fraction.coerceIn(0f, 1f) * 100f).toInt()
    return "$percent%"
}

/** 将字节/秒格式化为紧凑的 KiB/MiB 风格网速（基于 1024）。 */
internal fun formatDownloadSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0L) return "0 B/s"
    var value = bytesPerSecond.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < SPEED_UNITS.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    val pattern =
        when {
            unitIndex == 0 -> "%.0f %s"
            value >= 100.0 -> "%.0f %s"
            else -> "%.1f %s"
        }
    return String.format(Locale.US, pattern, value, SPEED_UNITS[unitIndex])
}

private val SPEED_UNITS = listOf("B/s", "KB/s", "MB/s", "GB/s")
