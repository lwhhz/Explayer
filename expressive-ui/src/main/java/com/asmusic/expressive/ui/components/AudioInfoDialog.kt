package com.asmusic.expressive.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asmusic.expressive.ui.audio.AudioFormatFormatter
import com.asmusic.expressive.ui.design.LocalReduceMotion
import com.asmusic.expressive.ui.port.AudioDetailFieldUi
import com.asmusic.expressive.ui.port.PlayerAudioInfoUi
import com.asmusic.expressive.ui.port.SignalPathStageKindUi
import com.asmusic.expressive.ui.port.SignalPathStageUi
import kotlinx.coroutines.launch

/**
 * 播放页播放/暂停胶囊上方的小标签：展示采样率、位深度、比特率与编码格式。
 * 规格尚未读取完成时显示“正在读取音频信息”占位，不显示空标签。
 */
@Composable
fun AudioFormatTag(
    trackKey: String,
    audioInfo: PlayerAudioInfoUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ready = audioInfo.trackKey == trackKey && audioInfo.format.hasAnyValue
    val text = if (ready) AudioFormatFormatter.compact(audioInfo.format) else "正在读取音频信息"
    val description = if (ready) "查看音频信息：$text" else "正在读取音频信息"
    val shape = RoundedCornerShape(50)
    Row(
        modifier =
            modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(
                    if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    CircleShape,
                ),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * “歌曲标签 / Signal Path”双页左右滑动弹窗：顶部分段标签与 pager 双向同步，
 * 切歌时内容跟随当前曲目刷新，返回手势可直接关闭。
 */
@Composable
fun TrackAudioInfoDialog(
    trackKey: String,
    audioInfo: PlayerAudioInfoUi,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    val info = if (audioInfo.trackKey == trackKey) audioInfo else PlayerAudioInfoUi(trackKey = trackKey, loading = true)
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val selectedPage = pagerState.currentPage
    PredictiveBackHandler { onDismiss() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val pageHeight = (maxHeight * 0.54f).coerceIn(240.dp, 430.dp)
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
            ) {
                Column(Modifier.padding(top = 16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "音频信息",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text =
                                    if (info.format.hasAnyValue) {
                                        AudioFormatFormatter.compact(info.format)
                                    } else if (info.loading) {
                                        "正在读取音频信息…"
                                    } else {
                                        "暂无音频规格"
                                    },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.semantics { contentDescription = "关闭音频信息" },
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AudioInfoTab(
                            label = "歌曲标签",
                            isSelected = selectedPage == 0,
                            modifier = Modifier.weight(1f),
                        ) {
                            scope.launch {
                                if (reduceMotion) pagerState.scrollToPage(0) else pagerState.animateScrollToPage(0)
                            }
                        }
                        AudioInfoTab(
                            label = "Signal Path",
                            isSelected = selectedPage == 1,
                            modifier = Modifier.weight(1f),
                        ) {
                            scope.launch {
                                if (reduceMotion) pagerState.scrollToPage(1) else pagerState.animateScrollToPage(1)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth().height(pageHeight).testTag("audio-info-pager"),
                        pageSpacing = 12.dp,
                    ) { page ->
                        when (page) {
                            0 -> AudioTagsPage(info)
                            else -> SignalPathPage(info, reduceMotion)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioInfoTab(
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier =
            modifier.semantics {
                selected = isSelected
                contentDescription = label
            },
        shape = RoundedCornerShape(50),
        color =
            if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        contentColor =
            if (isSelected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
    ) {
        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun AudioTagsPage(info: PlayerAudioInfoUi) {
    if (info.fields.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = if (info.loading) "正在读取歌曲标签…" else "暂无歌曲标签信息",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(info.fields, key = { it.label }) { field ->
            AudioFieldCard(field)
        }
    }
}

@Composable
private fun AudioFieldCard(field: AudioDetailFieldUi) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = field.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = field.value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SignalPathPage(
    info: PlayerAudioInfoUi,
    reduceMotion: Boolean,
) {
    if (info.signalPath.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = if (info.loading) "正在分析信号路径…" else "暂无可展示的信号路径",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val active = info.isPlaying
    val pulseAlpha =
        if (active && !reduceMotion) {
            val transition = rememberInfiniteTransition(label = "signal-path-pulse")
            val alpha by
                transition.animateFloat(
                    initialValue = 0.45f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(durationMillis = 900), RepeatMode.Reverse),
                    label = "signal-path-pulse-alpha",
                )
            alpha
        } else {
            1f
        }
    val path = info.signalPath
    val railColor =
        if (active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
    ) {
        itemsIndexed(path, key = { _, stage -> stage.id }) { index, stage ->
            SignalPathStageRow(
                stage = stage,
                railColor = railColor.copy(alpha = if (active) pulseAlpha else 1f),
                active = active,
                pulseAlpha = pulseAlpha,
                isFirst = index == 0,
                isLast = index == path.lastIndex,
            )
            if (index < path.lastIndex) {
                SignalPathConnector(color = railColor.copy(alpha = if (active) pulseAlpha else 1f))
            }
        }
    }
}

@Composable
private fun SignalPathStageRow(
    stage: SignalPathStageUi,
    railColor: Color,
    active: Boolean,
    pulseAlpha: Float,
    isFirst: Boolean,
    isLast: Boolean,
) {
    val badgeContainer =
        if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val badgeContent =
        if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    // The rail fills the whole card row and draws behind the badge, so the line runs
    // continuously through every stage and the badge stays centred on its info block.
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier.width(34.dp).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val centerX = size.width / 2f
                val centerY = size.height / 2f
                val top = if (isFirst) centerY else 0f
                val bottom = if (isLast) centerY else size.height
                if (bottom > top) {
                    drawLine(
                        color = railColor,
                        start = Offset(centerX, top),
                        end = Offset(centerX, bottom),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            Box(
                modifier =
                    Modifier
                        .size(28.dp)
                        .graphicsLayer { alpha = if (active) pulseAlpha else 0.9f }
                        .background(badgeContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = stageIcon(stage.kind),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = badgeContent,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = stage.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stage.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (stage.detail.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stage.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SignalPathConnector(color: Color) {
    Row(Modifier.fillMaxWidth().height(10.dp)) {
        Box(
            modifier = Modifier.width(34.dp).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(color))
        }
    }
}

private fun stageIcon(kind: SignalPathStageKindUi): ImageVector =
    when (kind) {
        SignalPathStageKindUi.Source -> Icons.Rounded.FolderOpen
        SignalPathStageKindUi.Encoding -> Icons.Rounded.GraphicEq
        SignalPathStageKindUi.Decode -> Icons.Rounded.Memory
        SignalPathStageKindUi.Processing -> Icons.Rounded.Tune
        SignalPathStageKindUi.Output -> Icons.AutoMirrored.Rounded.VolumeUp
    }
