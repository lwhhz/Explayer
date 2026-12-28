package com.asmusic.expressive.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.AppContent
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppRoute
import com.asmusic.expressive.ui.AppTab
import com.asmusic.expressive.ui.AppUiState
import com.asmusic.expressive.ui.MiniPlayerBar
import com.asmusic.expressive.ui.design.PlayerOverlayTransitionInput
import com.asmusic.expressive.ui.design.PlayerOverlayTransitionPolicy
import com.asmusic.expressive.ui.design.PlayerSheetState
import com.asmusic.expressive.ui.design.expressiveSafeDrawingPadding
import com.asmusic.expressive.ui.screens.HeartModePageOverlay
import com.asmusic.expressive.ui.screens.HeartModePreviewOverlay
import com.asmusic.expressive.ui.screens.HeartPendantOverlay
import com.asmusic.expressive.ui.screens.HeartTabletPageEndMargin
import com.asmusic.expressive.ui.screens.HeartTabletPageHeight
import com.asmusic.expressive.ui.screens.HeartTabletPageTopMargin
import com.asmusic.expressive.ui.screens.HeartTabletPageWidth
import com.asmusic.expressive.ui.screens.PlayerScreen
import com.asmusic.expressive.ui.tabIcon

/**
 * Tablet front-end shell: permanent NavigationRail on the left, the page in the middle and the
 * player / queue as an animated side panel on the right. The phone shell lives in
 * `PhoneAppShell.kt`; both are wired from `ExpressiveApp` by [com.asmusic.expressive.ui.design.AppDeviceClass]
 * so layout work on one form factor never changes the other.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TabletAppShell(
    controller: AppController,
    state: AppUiState,
    activeRoute: AppRoute?,
    reduceMotion: Boolean,
    sheet: PlayerSheetState,
    sheetAtTop: Boolean,
    sheetAtPlayer: Boolean,
    heartPageVisible: Boolean,
    heartPageClosing: Boolean,
    heartPageLaunchPreview: Float,
    heartPageLaunchVelocity: Float,
    openHeartPage: (initialVelocityDp: Float, previewProgress: Float) -> Unit,
    requestCloseHeartPage: () -> Unit,
    finishCloseHeartPage: () -> Unit,
) {
    // 1 = rail docked on the left, 0 = dropped out on a secondary route. Same bouncy spring as the
    // phone dock fall so both front ends share the motion language.
    val dockVisibility =
        remember { Animatable(if (activeRoute == null) 1f else 0f, visibilityThreshold = 0.0005f) }
    LaunchedEffect(activeRoute == null, reduceMotion) {
        val target = if (activeRoute == null) 1f else 0f
        if (reduceMotion) {
            dockVisibility.snapTo(target)
        } else {
            dockVisibility.animateTo(
                targetValue = target,
                animationSpec =
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow,
                    ),
            )
        }
    }
    val widePendantLayer =
        PlayerOverlayTransitionPolicy.resolve(
            PlayerOverlayTransitionInput(
                topLevelRoute = activeRoute == null,
                heartPageVisible = heartPageVisible,
                hasContinuousSheet = false,
                playerExpanded = state.playerExpanded,
                sheetOverlayActive = sheet.overlayActive,
                sheetAtTop = sheetAtTop,
                sheetAtPlayer = sheetAtPlayer,
                exitIntent = sheet.exitIntent,
            ),
        )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth =
            if (maxWidth >= 840.dp) {
                // Scale with the window instead of a fixed 420dp: on narrow portrait tablets
                // (≈873dp) the panel no longer takes nearly half of the page area, while large
                // landscape windows get a slightly wider stage.
                (maxWidth * 0.42f).coerceIn(340.dp, 460.dp)
            } else {
                (maxWidth * 0.42f).coerceAtLeast(280.dp)
            }
        Box(Modifier.fillMaxSize().expressiveSafeDrawingPadding()) {
            Row(Modifier.fillMaxSize()) {
                WideNavigationRailSlot(
                    dockVisibility = dockVisibility,
                    hidden = activeRoute != null,
                    selectedTab = state.tab,
                    onSelect = controller::selectTab,
                )
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val showMiniBar = state.player.current != null && !state.playerExpanded
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        AppContent(
                            controller = controller,
                            state = state,
                            activeRoute = activeRoute,
                            reduceMotion = reduceMotion,
                            modifier = Modifier.fillMaxSize(),
                            // The docked mini player floats over the page with no opaque backing
                            // strip: pages reserve its height as scrollable bottom room.
                            bottomOverlayInset = if (showMiniBar) WideMiniBarOverlayInset else 0.dp,
                            floatingBottomBars = false,
                        )
                        if (!heartPageVisible && widePendantLayer.composed) {
                            val pendantAlpha by
                                animateFloatAsState(
                                    targetValue = if (widePendantLayer.visible) 1f else 0f,
                                    animationSpec =
                                        tween(
                                            durationMillis = if (reduceMotion) 0 else 220,
                                            easing = FastOutSlowInEasing,
                                        ),
                                    label = "heart-pendant-alpha-wide",
                                )
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            alpha = pendantAlpha
                                        }.then(
                                            if (widePendantLayer.interactive) {
                                                Modifier
                                            } else {
                                                Modifier.clearAndSetSemantics {}
                                            },
                                        ),
                            ) {
                                HeartPendantOverlay(
                                    onPullOpen = openHeartPage,
                                    modifier = Modifier.fillMaxSize(),
                                    previewCardHeight = HeartTabletPageHeight,
                                    previewContent = { peekFraction ->
                                        Box(Modifier.fillMaxSize().clipToBounds()) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(
                                                            top = HeartTabletPageTopMargin,
                                                            end = HeartTabletPageEndMargin,
                                                        ),
                                            ) {
                                                HeartModePreviewOverlay(
                                                    peekFraction = peekFraction,
                                                    card = true,
                                                    modifier =
                                                        Modifier
                                                            .width(HeartTabletPageWidth)
                                                            .height(HeartTabletPageHeight),
                                                )
                                            }
                                        }
                                    },
                                    enabled = widePendantLayer.interactive,
                                    active = widePendantLayer.visible,
                                )
                            }
                        }
                        // The heart-mode page drops as a small floating card in the content
                        // area's top-right slot, with its right edge resting just left of the two
                        // header actions instead of taking over the whole tablet window.
                        if (heartPageVisible) {
                            HeartModePageOverlay(
                                controller = controller,
                                state = state,
                                onClose = requestCloseHeartPage,
                                onCloseFinished = finishCloseHeartPage,
                                closing = heartPageClosing,
                                card = true,
                                modifier = Modifier.fillMaxSize(),
                                startPreviewProgress = heartPageLaunchPreview,
                                initialVelocityDp = heartPageLaunchVelocity,
                            )
                        }
                        TabletFloatingMiniBar(
                            visible = showMiniBar,
                            reduceMotion = reduceMotion,
                            controller = controller,
                            state = state,
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        )
                    }
                }
                WidePlayerPanelSlot(
                    visible = state.playerExpanded,
                    panelWidth = panelWidth,
                    reduceMotion = reduceMotion,
                    controller = controller,
                    state = state,
                )
            }
        }
    }
}

/**
 * Floating tablet dock: slides up from the bottom edge with the official expressive spatial
 * spring and fades out with the effects spec when playback stops or the side panel opens. It sits
 * over the page with no opaque backing, so page content shows around its rounded corners.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabletFloatingMiniBar(
    visible: Boolean,
    reduceMotion: Boolean,
    controller: AppController,
    state: AppUiState,
    modifier: Modifier = Modifier,
) {
    val spatialSpec =
        if (reduceMotion) {
            snap()
        } else {
            MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
        }
    val effectsSpec =
        if (reduceMotion) {
            snap()
        } else {
            MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        }
    // Keep the last track on screen while the exit transition plays after playback stops.
    var lastTrack by remember { mutableStateOf(state.player.current) }
    if (state.player.current != null) lastTrack = state.player.current
    AnimatedVisibility(
        visible = visible,
        enter =
            slideInVertically(
                animationSpec = spatialSpec,
                initialOffsetY = { it },
            ) + fadeIn(animationSpec = effectsSpec),
        exit =
            slideOutVertically(
                animationSpec = spatialSpec,
                targetOffsetY = { it },
            ) + fadeOut(animationSpec = effectsSpec),
        modifier = modifier,
    ) {
        // Full content width with the same 16dp side margins as the page grid; all four corners
        // keep the large radius now that no bottom navigation bar sits underneath.
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            MiniPlayerBar(
                controller = controller,
                state = state,
                dockVisibility = FloatingMiniBarDockVisibility,
                tabletScale = true,
                trackOverride = state.player.current ?: lastTrack,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private val WideRailWidth = 88.dp

/** Tablet rail glyph size; a 24dp phone glyph reads tiny on a 12-inch display. */
private val WideRailIconSize = 28.dp

/** Height the floating tablet dock reserves at the bottom of scrolling pages (88dp + 12dp). */
private val WideMiniBarOverlayInset = 100.dp

/** On the wide shell nothing floats below the mini player, so it always keeps the large base radius. */
private val FloatingMiniBarDockVisibility: () -> Float = { 0f }

/**
 * Navigation rail slot for the tablet shell. Mirrors the phone dock's spring fall: on a secondary
 * route the rail collapses horizontally (clipped from the right edge so it reads as sliding out to
 * the left) and springs back when returning to a top-level tab.
 */
@Composable
private fun WideNavigationRailSlot(
    dockVisibility: Animatable<Float, *>,
    hidden: Boolean,
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
) {
    val fraction = dockVisibility.value.coerceIn(0f, 1f)
    Box(
        modifier =
            Modifier
                .width(WideRailWidth * fraction)
                .fillMaxHeight()
                .clipToBounds(),
    ) {
        Box(
            modifier =
                Modifier
                    .width(WideRailWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        // Fade early in the fall so clipped labels never linger half-drawn.
                        alpha = (fraction * 1.6f).coerceIn(0f, 1f)
                    }.then(
                        if (hidden) {
                            Modifier.clearAndSetSemantics {}
                        } else {
                            Modifier
                        },
                    ),
        ) {
            AppNavigationRail(selectedTab = selectedTab, onSelect = onSelect)
        }
    }
}

/**
 * Side player panel for the tablet shell. Its laid-out width animates from 0 so the page column
 * reflows smoothly instead of snapping narrower in one frame; the surface itself stays at its final
 * width pinned to the end edge and is clipped by the slot, which makes it slide in from the right.
 */
@Composable
private fun WidePlayerPanelSlot(
    visible: Boolean,
    panelWidth: Dp,
    reduceMotion: Boolean,
    controller: AppController,
    state: AppUiState,
) {
    val slotWidth by
        animateDpAsState(
            targetValue = if (visible) panelWidth else 0.dp,
            animationSpec = if (reduceMotion) snap() else tween(320, easing = FastOutSlowInEasing),
            label = "wide-player-panel-width",
        )
    if (!visible && slotWidth <= 0.dp) return
    Box(Modifier.width(slotWidth).fillMaxHeight().clipToBounds()) {
        Surface(
            modifier = Modifier.align(Alignment.CenterEnd).requiredWidth(panelWidth).fillMaxHeight(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 3.dp,
        ) {
            PlayerScreen(controller = controller, state = state, dockSidePanel = true)
        }
    }
}

@Composable
private fun AppNavigationRail(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        header = { Spacer(Modifier.height(12.dp)) },
    ) {
        AppTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.label,
                        modifier = Modifier.size(WideRailIconSize),
                    )
                },
                label = { Text(tab.label, style = MaterialTheme.typography.labelLarge) },
            )
        }
    }
}
