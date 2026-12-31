package com.asmusic.expressive.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatShapes
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StarRate
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppRoute
import com.asmusic.expressive.ui.AppUiState
import com.asmusic.expressive.ui.components.DetailTopBar
import com.asmusic.expressive.ui.components.ExpressiveBadge
import com.asmusic.expressive.ui.components.ExpressiveSegmentedControl
import com.asmusic.expressive.ui.design.AppSpacing
import com.asmusic.expressive.ui.design.WideFormContentMaxWidth
import com.asmusic.expressive.ui.design.expressiveBottomContentPadding
import com.asmusic.expressive.ui.design.wideCentered
import com.asmusic.expressive.ui.port.CacheScopeUi
import com.asmusic.expressive.ui.port.CacheUi
import com.asmusic.expressive.ui.port.CoverColorModeUi
import com.asmusic.expressive.ui.port.MotionModeUi
import com.asmusic.expressive.ui.port.ThemeModeUi
import com.asmusic.expressive.ui.port.UiPreferences
import com.asmusic.expressive.ui.registry.BadgeSpec
import kotlinx.coroutines.launch
import java.util.Locale

private val QUALITY_OPTIONS =
    listOf(
        "standard" to "标准",
        "exhigh" to "极高",
        "lossless" to "无损",
        "hires" to "Hi-Res",
    )

private val LYRIC_SIZES = listOf(19f to "小", 23f to "标准", 28f to "大", 33f to "特大")

private val GOAL_OPTIONS = listOf(300 to "5 小时", 720 to "12 小时", 1020 to "17 小时", 1500 to "25 小时")

private val CACHE_LIMIT_OPTIONS = listOf(512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 4096 to "4 GB")

private fun qualityLabel(value: String): String = QUALITY_OPTIONS.firstOrNull { it.first == value }?.second ?: value

private fun lyricSizeLabel(value: Float): String = LYRIC_SIZES.firstOrNull { it.first == value }?.second ?: "标准"

private fun goalLabel(value: Int): String = GOAL_OPTIONS.firstOrNull { it.first == value }?.second ?: "$value 分钟"

private fun cacheLimitLabel(value: Int): String = CACHE_LIMIT_OPTIONS.firstOrNull { it.first == value }?.second ?: "$value MB"

internal fun appearanceSettingsSummary(prefs: UiPreferences): String {
    val coverLabel =
        when (prefs.coverColorMode) {
            CoverColorModeUi.Off -> "配色关闭"
            CoverColorModeUi.Global -> "配色全局"
            CoverColorModeUi.PlayerOnly -> "配色播放页"
        }
    val shapeLabel = if (prefs.plainShapes) "普通形状" else "曲奇"
    return "${prefs.themeMode.label} · $coverLabel · $shapeLabel"
}

internal fun motionSettingsSummary(prefs: UiPreferences): String =
    "${prefs.motionMode.label} · ${if (prefs.playerRhythmEffects) "律动开启" else "仅封面呼吸"}"

internal fun playbackSettingsSummary(prefs: UiPreferences): String {
    val wifi = qualityLabel(prefs.wifiQuality)
    val mobile = qualityLabel(prefs.mobileQuality)
    return if (wifi == mobile) {
        "音质 $wifi · 缓存 ${cacheLimitLabel(prefs.audioCacheLimitMb)}"
    } else {
        "Wi‑Fi $wifi · 流量 $mobile"
    }
}

internal fun lyricsSettingsSummary(prefs: UiPreferences): String =
    "字号${lyricSizeLabel(prefs.lyricFont)} · 底栏歌词${if (prefs.showMiniLyrics) "开" else "关"} · " +
        "翻译${if (prefs.showTranslation) "开" else "关"}"

@Composable
fun SettingsScreen(
    controller: AppController,
    state: AppUiState,
) {
    val settings = controller.ports.settings
    val prefs = state.preferences
    val scope = rememberCoroutineScope()
    var cache by remember { mutableStateOf<CacheUi?>(null) }
    var pendingClear by remember { mutableStateOf<CacheScopeUi?>(null) }
    var expandedKeys by remember { mutableStateOf(setOf<String>()) }

    fun toggleSection(key: String) {
        expandedKeys = if (key in expandedKeys) expandedKeys - key else expandedKeys + key
    }

    fun reloadCache() {
        scope.launch { cache = runCatching { settings.cacheInfo() }.getOrNull() }
    }

    LaunchedEffect("cache" in expandedKeys) {
        if ("cache" in expandedKeys) reloadCache()
    }

    pendingClear?.let { clearScope ->
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text("清除缓存？") },
            text = {
                Text(
                    when (clearScope) {
                        CacheScopeUi.All -> "会清除歌曲缓存、封面图片和临时数据，不会影响账号、歌单与本地文件。"
                        CacheScopeUi.Data -> "会清除临时数据，不影响已下载的歌曲与账号。"
                        CacheScopeUi.Images -> "会清除已缓存的封面与图片，下次浏览时重新下载。"
                        CacheScopeUi.Audio -> "会清除已缓存的音频，已下载到本地的歌曲不受影响。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = null
                        scope.launch {
                            val result = runCatching { settings.clearCache(clearScope) }
                            if (result.isSuccess) {
                                controller.showMessage("缓存已清除")
                                reloadCache()
                            } else {
                                controller.showMessage("清除失败：${result.exceptionOrNull()?.message ?: "未知错误"}")
                            }
                        }
                    },
                ) { Text("清除") }
            },
            dismissButton = { TextButton(onClick = { pendingClear = null }) { Text("取消") } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        DetailTopBar(title = "设置", onBack = controller::back)
        LazyColumn(
            modifier = Modifier.wideCentered(WideFormContentMaxWidth).fillMaxSize(),
            contentPadding = PaddingValues(bottom = expressiveBottomContentPadding(112.dp), top = AppSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
            item(key = "hint") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            text = "按分类展开，调整需要的设置",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "appearance") {
                DisclosureSection(
                    icon = Icons.Rounded.FormatShapes,
                    title = "外观",
                    summary = appearanceSettingsSummary(prefs),
                    expanded = "appearance" in expandedKeys,
                    onToggle = { toggleSection("appearance") },
                ) {
                    SegmentedSetting(
                        index = 0,
                        count = 4,
                        title = "主题模式",
                        description = "深色模式会跟随系统或在下方手动指定。",
                        options = ThemeModeUi.entries.map { it to it.label },
                        selected = prefs.themeMode,
                        onSelect = settings::setThemeMode,
                    )
                    SwitchSetting(
                        index = 1,
                        count = 4,
                        title = "动态取色",
                        description = "Android 12 及以上使用系统壁纸色彩；关闭后使用 Explayer 品牌蓝。",
                        checked = prefs.dynamicColor,
                        onCheckedChange = settings::setDynamicColor,
                    )
                    SegmentedSetting(
                        index = 2,
                        count = 4,
                        title = "封面配色",
                        description = "让配色跟随当前播放歌曲的封面：全局会替换整个应用的强调色，仅播放页只在播放界面同步。",
                        options = CoverColorModeUi.entries.map { it to it.label },
                        selected = prefs.coverColorMode,
                        onSelect = settings::setCoverColorMode,
                    )
                    SwitchSetting(
                        index = 3,
                        count = 4,
                        title = "普通形状",
                        description = "开启后全局把曲奇等 Material Shapes 替换为普通圆角矩形与圆形，界面更简洁克制。",
                        checked = prefs.plainShapes,
                        onCheckedChange = settings::setPlainShapes,
                    )
                }
            }
            item(key = "motion") {
                DisclosureSection(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "动效",
                    summary = motionSettingsSummary(prefs),
                    expanded = "motion" in expandedKeys,
                    onToggle = { toggleSection("motion") },
                ) {
                    SegmentedSetting(
                        index = 0,
                        count = 2,
                        title = "动态效果",
                        description = "减少动态会关闭强调动画与装饰性呼吸效果，保留必要的状态反馈。",
                        options = MotionModeUi.entries.map { it to it.label },
                        selected = prefs.motionMode,
                        onSelect = settings::setMotionMode,
                    )
                    SwitchSetting(
                        index = 1,
                        count = 2,
                        title = "播放页律动视觉效果",
                        description = "关闭后播放页只保留播放时封面的呼吸效果，不再显示节拍波纹与随节奏缩放。",
                        checked = prefs.playerRhythmEffects,
                        onCheckedChange = settings::setPlayerRhythmEffects,
                    )
                }
            }
            item(key = "playback") {
                DisclosureSection(
                    icon = Icons.Rounded.PlayArrow,
                    title = "播放",
                    summary = playbackSettingsSummary(prefs),
                    expanded = "playback" in expandedKeys,
                    onToggle = { toggleSection("playback") },
                ) {
                    SegmentedSetting(
                        index = 0,
                        count = 5,
                        title = "Wi‑Fi 音质",
                        description = "在 Wi‑Fi 下优先请求的音质，实际以曲库可用音质为准。",
                        options = QUALITY_OPTIONS,
                        selected = prefs.wifiQuality,
                        onSelect = settings::setWifiQuality,
                    )
                    SegmentedSetting(
                        index = 1,
                        count = 5,
                        title = "移动网络音质",
                        description = "使用流量时优先请求的音质，避免不必要的高码率消耗。",
                        options = QUALITY_OPTIONS,
                        selected = prefs.mobileQuality,
                        onSelect = settings::setMobileQuality,
                    )
                    SwitchSetting(
                        index = 2,
                        count = 5,
                        title = "预取下一首",
                        description = "提前缓存下一首歌曲，切歌更顺畅。",
                        checked = prefs.prefetchNext,
                        onCheckedChange = settings::setPrefetchNext,
                    )
                    SwitchSetting(
                        index = 3,
                        count = 5,
                        title = "等待缓存就绪",
                        description = "缓存尚未写完时稍等片刻再播放，减少卡顿。",
                        checked = prefs.waitForCache,
                        onCheckedChange = settings::setWaitForCache,
                    )
                    SegmentedSetting(
                        index = 4,
                        count = 5,
                        title = "音频缓存上限",
                        description = "超过上限后自动淘汰较早的缓存歌曲。",
                        options = CACHE_LIMIT_OPTIONS,
                        selected = prefs.audioCacheLimitMb,
                        onSelect = settings::setAudioCacheLimit,
                    )
                }
            }
            item(key = "lyrics") {
                DisclosureSection(
                    icon = Icons.Rounded.Subtitles,
                    title = "歌词",
                    summary = lyricsSettingsSummary(prefs),
                    expanded = "lyrics" in expandedKeys,
                    onToggle = { toggleSection("lyrics") },
                ) {
                    SegmentedSetting(
                        index = 0,
                        count = 4,
                        title = "歌词字号",
                        description = "调整原生歌词页面的字号与行距，沉浸歌词会按比例跟随。",
                        options = LYRIC_SIZES,
                        selected = prefs.lyricFont,
                        onSelect = settings::setLyricFont,
                    )
                    SwitchSetting(
                        index = 1,
                        count = 4,
                        title = "底部播放栏歌词",
                        description = "在底部迷你播放栏滚动显示当前歌词，长句自动横向滚动。",
                        checked = prefs.showMiniLyrics,
                        onCheckedChange = settings::setShowMiniLyrics,
                    )
                    SwitchSetting(
                        index = 2,
                        count = 4,
                        title = "显示翻译",
                        description = "有翻译歌词时在原文下方显示译文；播放页与底部播放栏歌词同步生效。",
                        checked = prefs.showTranslation,
                        onCheckedChange = settings::setShowTranslation,
                    )
                    SettingSegment(index = 3, count = 4) {
                        Text(
                            text = "在原生歌词页右上角点“沉浸”可进入 AMLL 沉浸歌词，背景统一使用跟随封面的动态流光效果。",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "goal") {
                DisclosureSection(
                    icon = Icons.Rounded.StarRate,
                    title = "收听目标",
                    summary = "每周 ${goalLabel(prefs.weekGoalMinutes)}",
                    expanded = "goal" in expandedKeys,
                    onToggle = { toggleSection("goal") },
                ) {
                    SegmentedSetting(
                        index = 0,
                        count = 1,
                        title = "每周目标",
                        description = "在“我的”和“收听统计”中显示完成进度。",
                        options = GOAL_OPTIONS,
                        selected = prefs.weekGoalMinutes,
                        onSelect = settings::setWeekGoal,
                    )
                }
            }
            item(key = "cache") {
                DisclosureSection(
                    icon = Icons.Rounded.FolderOpen,
                    title = "存储与缓存",
                    summary = cache?.let { "已占用 ${formatBytes(it.totalBytes)}" } ?: "缓存占用与清理",
                    expanded = "cache" in expandedKeys,
                    onToggle = { toggleSection("cache") },
                ) {
                    SettingSegment(index = 0, count = 2) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            cache?.let { info ->
                                CacheLine("音频缓存", "${formatBytes(info.audioBytes)} · ${info.songCount} 首")
                                CacheLine("封面与图片", formatBytes(info.imageBytes))
                                CacheLine("其他数据", formatBytes(info.dataBytes))
                                CacheLine("合计", formatBytes(info.totalBytes), emphasize = true)
                            } ?: CacheLine("缓存占用", "正在统计…")
                        }
                    }
                    SettingSegment(index = 1, count = 2) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { pendingClear = CacheScopeUi.Data },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) { Text("清数据", maxLines = 1) }
                                FilledTonalButton(
                                    onClick = { pendingClear = CacheScopeUi.Images },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) { Text("清图片", maxLines = 1) }
                                FilledTonalButton(
                                    onClick = { pendingClear = CacheScopeUi.Audio },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) { Text("清音频", maxLines = 1) }
                            }
                            FilledTonalButton(
                                onClick = { pendingClear = CacheScopeUi.All },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(50),
                            ) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("清除全部缓存")
                            }
                        }
                    }
                }
            }
            item(key = "diagnostics") {
                DisclosureSection(
                    icon = Icons.Rounded.FactCheck,
                    title = "脚本与诊断",
                    summary = "音源脚本 · 自检修复",
                    expanded = "diagnostics" in expandedKeys,
                    onToggle = { toggleSection("diagnostics") },
                ) {
                    ActionSetting(
                        index = 0,
                        count = 2,
                        title = "音源脚本",
                        description = "从文件、HTTPS 链接或内置目录导入，启用、更新或删除音源脚本。",
                        onClick = { controller.push(AppRoute.Scripts) },
                    )
                    ActionSetting(
                        index = 1,
                        count = 2,
                        title = "自检与修复",
                        description = "检查播放内核、音源脚本、Node 运行环境、网络、存储与权限状态。",
                        onClick = { controller.push(AppRoute.SelfCheck) },
                    )
                }
            }
            item(key = "about") {
                DisclosureSection(
                    icon = Icons.Rounded.Info,
                    title = "关于",
                    summary = "v${settings.appVersion()} · 软件信息与设计",
                    expanded = "about" in expandedKeys,
                    onToggle = { toggleSection("about") },
                ) {
                    ActionSetting(
                        index = 0,
                        count = 1,
                        title = "关于 Explayer",
                        description = "版本 ${settings.appVersion()} · 软件信息与设计说明",
                        onClick = { controller.push(AppRoute.About) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DisclosureSection(
    icon: ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val headerShape: Shape =
        if (expanded) {
            RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        } else {
            RoundedCornerShape(26.dp)
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = headerShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(headerShape)
                        .clickable(role = Role.Button, onClick = onToggle)
                        .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val rotation by animateFloatAsState(
                    targetValue = if (expanded) 90f else 0f,
                    label = "disclosure-chevron",
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation },
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
        }
    }
}

private fun settingBodyShape(
    index: Int,
    count: Int,
): Shape =
    if (count > 1 && index != count - 1) {
        RoundedCornerShape(6.dp)
    } else {
        RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 26.dp, bottomEnd = 26.dp)
    }

@Composable
private fun SettingSegment(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = settingBodyShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(content = content)
    }
}

@Composable
private fun <T> SegmentedSetting(
    index: Int,
    count: Int,
    title: String,
    description: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    SettingSegment(index, count) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            ExpressiveSegmentedControl(
                options = options,
                selected = selected,
                onSelect = onSelect,
                unselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SwitchSetting(
    index: Int,
    count: Int,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: BadgeSpec? = null,
) {
    SettingSegment(index, count) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (tag != null) ExpressiveBadge(tag)
                }
                Spacer(Modifier.height(2.dp))
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { contentDescription = title },
            )
        }
    }
}

@Composable
private fun ActionSetting(
    index: Int,
    count: Int,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    val shape = settingBodyShape(index, count)
    SettingSegment(index, count) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CacheLine(
    label: String,
    value: String,
    emphasize: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = if (emphasize) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = if (emphasize) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
