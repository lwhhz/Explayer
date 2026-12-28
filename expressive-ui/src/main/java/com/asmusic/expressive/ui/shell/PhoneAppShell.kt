package com.asmusic.expressive.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.AppContent
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppRoute
import com.asmusic.expressive.ui.AppTab
import com.asmusic.expressive.ui.AppUiState
import com.asmusic.expressive.ui.MiniPlayerBar
import com.asmusic.expressive.ui.PlayerSheetOverlay
import com.asmusic.expressive.ui.design.ExpressiveShapes
import com.asmusic.expressive.ui.design.PlayerOverlayTransitionInput
import com.asmusic.expressive.ui.design.PlayerOverlayTransitionPolicy
import com.asmusic.expressive.ui.design.PlayerSheetState
import com.asmusic.expressive.ui.design.expressiveSafeDrawingPadding
import com.asmusic.expressive.ui.screens.HeartModePageOverlay
import com.asmusic.expressive.ui.screens.HeartModePreviewOverlay
import com.asmusic.expressive.ui.screens.HeartPendantOverlay
import com.asmusic.expressive.ui.tabIcon
import kotlin.math.roundToInt

/**
 * Phone front-end shell: floating bottom stack (mini player dock + navigation bar) with the
 * full-screen player sheet growing out of the dock. Kept separate from `TabletAppShell.kt`; the
 * phone experience is frozen here so tablet layout work can never change it.
 */
@Composable
internal fun PhoneAppShell(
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetUpTravelPx = with(LocalDensity.current) { (maxHeight * 0.5f).toPx() }
        val baseSemanticsModifier = if (sheet.overlayActive) Modifier.clearAndSetSemantics {} else Modifier
        // 1 = floating navigation dock visible, 0 = dropped below the window on a secondary route.
        // A bouncy spring gives the stack a free-fall feel and a soft rebound when it reaches the slot.
        val dockVisibility =
            remember { Animatable(if (activeRoute == null) 1f else 0f, visibilityThreshold = 0.0005f) }
        var navSlotHeightPx by remember { mutableIntStateOf(0) }
        val dockVisibilityReader = remember(dockVisibility) { { dockVisibility.value } }
        var miniBarBounds by remember { mutableStateOf<Rect?>(null) }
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
        // The app, dock and navigation bar stay composed underneath the player sheet so the dock
        // can grow continuously into the full-screen player and collapse back into place.
        // Phone layout: page content fills the whole window and scrolls behind the floating
        // dock/navigation surfaces (no opaque backing strip); the bars are drawn on top in a
        // bottom-aligned overlay column.
        Box(Modifier.fillMaxSize().expressiveSafeDrawingPadding()) {
            val bottomOverlayInset =
                (if (state.player.current != null) 88.dp else 0.dp) +
                    (if (activeRoute == null) 92.dp else 0.dp)
            AppContent(
                controller = controller,
                state = state,
                activeRoute = activeRoute,
                reduceMotion = reduceMotion,
                bottomOverlayInset = bottomOverlayInset,
                modifier = Modifier.fillMaxSize().then(baseSemanticsModifier),
            )
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        // Layout-stage offset keeps hit testing and boundsInRoot() aligned, so the
                        // player sheet starts from the dropped mini player position.
                        .offset {
                            IntOffset(
                                x = 0,
                                y = (navSlotHeightPx * (1f - dockVisibility.value)).roundToInt(),
                            )
                        }.then(baseSemanticsModifier),
            ) {
                if (state.player.current != null) {
                    MiniPlayerBar(
                        controller = controller,
                        state = state,
                        sheet = sheet,
                        sheetTravelPx = sheetUpTravelPx,
                        onBarBounds = { miniBarBounds = it },
                        dockVisibility = dockVisibilityReader,
                        // Same 16dp side margins and 80dp height as the floating navigation bar
                        // so the dock and tab bar read as one aligned bottom stack.
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { navSlotHeightPx = it.height }
                            // Off-screen on secondary routes: keep measured height for the shared
                            // fall, but remove it from accessibility traversal.
                            .then(
                                if (activeRoute != null) {
                                    Modifier.clearAndSetSemantics {}
                                } else {
                                    Modifier
                                },
                            ),
                ) {
                    AppNavigationBar(selectedTab = state.tab, onSelect = controller::selectTab)
                }
            }
            if (heartPageVisible) {
                HeartModePageOverlay(
                    controller = controller,
                    state = state,
                    bottomInset = bottomOverlayInset,
                    onClose = requestCloseHeartPage,
                    onCloseFinished = finishCloseHeartPage,
                    closing = heartPageClosing,
                    modifier = Modifier.fillMaxSize(),
                    startPreviewProgress = heartPageLaunchPreview,
                    initialVelocityDp = heartPageLaunchVelocity,
                )
            }
        }
        if (sheet.overlayActive && state.player.current != null) {
            PlayerSheetOverlay(
                controller = controller,
                state = state,
                sheet = sheet,
                miniBarBounds = miniBarBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val phonePendantLayer =
            PlayerOverlayTransitionPolicy.resolve(
                PlayerOverlayTransitionInput(
                    topLevelRoute = activeRoute == null,
                    heartPageVisible = heartPageVisible,
                    hasContinuousSheet = true,
                    playerExpanded = state.playerExpanded,
                    sheetOverlayActive = sheet.overlayActive,
                    sheetAtTop = sheetAtTop,
                    sheetAtPlayer = sheetAtPlayer,
                    exitIntent = sheet.exitIntent,
                ),
            )
        val pendantBottomOverlayInset =
            (if (state.player.current != null) 88.dp else 0.dp) +
                (if (activeRoute == null) 92.dp else 0.dp)
        if (phonePendantLayer.composed) {
            val pendantAlpha by
                animateFloatAsState(
                    targetValue = if (phonePendantLayer.visible) 1f else 0f,
                    animationSpec =
                        tween(
                            durationMillis = if (reduceMotion) 0 else 220,
                            easing = FastOutSlowInEasing,
                        ),
                    label = "heart-pendant-alpha",
                )
            // Rendered above PlayerSheetOverlay so the pendant remains visible over the expanding
            // sheet and from the first exit intent through the collapse. Its composition is kept
            // alive while entering the player so physics state survives.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = pendantAlpha
                        }.then(
                            if (phonePendantLayer.interactive) {
                                Modifier
                            } else {
                                Modifier.clearAndSetSemantics {}
                            },
                        ),
            ) {
                HeartPendantOverlay(
                    onPullOpen = openHeartPage,
                    modifier = Modifier.fillMaxSize(),
                    previewBottomInset = pendantBottomOverlayInset,
                    previewContent = { peekFraction ->
                        HeartModePreviewOverlay(
                            peekFraction = peekFraction,
                            bottomInset = pendantBottomOverlayInset,
                            modifier = Modifier.fillMaxSize(),
                        )
                    },
                    enabled = phonePendantLayer.interactive,
                    active = phonePendantLayer.visible,
                )
            }
        }
    }
}

@Composable
private fun AppNavigationBar(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
) {
    // Floating dock sibling: inset from the edges, shadowless tonal surface, restrained top
    // shoulders and the large rounded base matching the system shape scale (12dp / 28dp).
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        shape = ExpressiveShapes.floatingNavigationBarShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        NavigationBar(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            AppTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(tab) },
                    icon = {
                        Icon(
                            imageVector = tabIcon(tab, selected),
                            contentDescription = null,
                        )
                    },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
    }
}
