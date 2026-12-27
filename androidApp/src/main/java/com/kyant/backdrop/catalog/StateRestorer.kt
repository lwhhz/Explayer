package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.AvatarSource
import com.kyant.backdrop.catalog.appstore.music.DetailTopStyle
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.TodayCardsPolicy

/**
 * 启动时把本地配置（[AppConfig]）恢复成内存状态（[MusicState] 的偏好字段）。
 *
 * 从 [MusicBridgeImpl.initState] 里那一整段 `st.xxx = config.xxx` 抽出，只负责「配置 → 状态」映射：
 * - 详情页顶栏样式 / 播放模式这类枚举字符串，解析失败回落到默认值（Solid / LoopAll）；
 * - 今日卡片类型交给 [TodayCardsPolicy.normalize] 归一化；
 * - 后台常驻是否放行由调用方注入（BatteryAssist 依赖 Context，单测可替换）。
 */
internal class StateRestorer(
    private val config: AppConfig,
    private val state: MusicState,
    private val batteryAllowed: () -> Boolean,
) {
    fun restorePreferences() {
        state.qqLyricEnabled = config.qqLyricEnabled
        state.avatarSource = AvatarSource.decode(config.avatarSource)
        state.todayKinds = TodayCardsPolicy.normalize(config.todayKinds)
        state.capsuleOnLeft = config.capsuleOnLeft
        state.capsuleCorner = config.capsuleCorner
        state.detailTopStyle = detailTopStyle(config.detailTopStyle)
        state.audioCacheLimitMb = config.audioCacheLimitMb
        state.weekGoalMinutes = config.weekGoalMinutes
        state.wifiQuality = QualityPolicy.normalizeLevel(config.wifiQuality)
        state.mobileQuality = QualityPolicy.normalizeLevel(config.mobileQuality)
        state.wordByWord = config.wordByWord
        state.showTranslation = config.showTranslation
        state.lyricGlow = config.lyricGlow
        state.amllFontSize = config.amllFontSize
        state.amllFontWeight = config.amllFontWeight
        state.amllFontFamily = config.amllFontFamily
        state.amllMaskProfanity = config.amllMaskProfanity
        state.amllTtmlEnabled = config.amllTtmlEnabled
        state.amllTtmlSource = config.amllTtmlSource
        state.amllFontFile = config.amllFontFile
        state.amllResumeDelay = config.amllResumeDelay
        state.amllStaticBg = config.amllStaticBg
        state.reduceMotion = config.reduceMotion
        state.kugouKrcEnabled = config.kugouKrcEnabled
        state.lyricSynthWords = config.lyricSynthWords
        state.lyricKeepSung = config.lyricKeepSung
        state.keepAmllWarm = config.keepAmllWarm
        state.prefetchNext = config.prefetchNext
        state.waitForCache = config.waitForCache
        state.lyricSpring = config.lyricSpring
        state.lyricFlow = config.lyricFlow
        state.lyricFont = config.lyricFont
        state.translationFont = config.translationFont
        state.backgroundAllowed = batteryAllowed()
        state.hazeHeightDp = config.hazeHeightDp
        state.hazeOpaqueDp = config.hazeOpaqueDp
        state.hazeBlurDp = config.hazeBlurDp
        state.hazeScrim = config.hazeScrim
        state.uiScale = config.uiScale
        state.detailHideTabs = config.detailHideTabs
        state.fluidBlurDp = config.fluidBlurDp
        state.fluidWarp = config.fluidWarp
        state.fluidSpeed = config.fluidSpeed
        state.fluidDark = config.fluidDark
    }

    companion object {
        fun detailTopStyle(value: String): DetailTopStyle = runCatching { DetailTopStyle.valueOf(value) }.getOrDefault(DetailTopStyle.Solid)

        fun playMode(value: String): PlayMode = runCatching { PlayMode.valueOf(value) }.getOrDefault(PlayMode.LoopAll)
    }
}
