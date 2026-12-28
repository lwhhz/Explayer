package com.asmusic.expressive.ui.design

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Height of the floating bottom stack (mini player dock + navigation bar) currently drawn on
 * top of the page content in the compact phone layout.
 *
 * Scrollable screens add this value to their bottom content padding so every item can still be
 * scrolled clear of the bars, while the content itself is free to render underneath the floating
 * surfaces instead of being clipped above an opaque backing.
 */
val LocalBottomOverlayInset = compositionLocalOf { 0.dp }

/**
 * Whether floating bottom surfaces (mini player + navigation bar/dock) are drawn on top of page
 * content, as in the compact phone shell. In the wide rail shell the mini player is a docked
 * sibling below the page, so screens must not reserve the floating stack's height.
 */
val LocalFloatingBottomBars = compositionLocalOf { true }

/**
 * Bottom content padding for a scrollable screen: on the compact phone shell it is
 * [floatingBase] plus the live [LocalBottomOverlayInset]; on the wide shell the page is laid out
 * above the docked mini player, so a small [dockedBase] is enough.
 */
@Composable
fun expressiveBottomContentPadding(
    floatingBase: Dp,
    dockedBase: Dp = 24.dp,
): Dp = if (LocalFloatingBottomBars.current) floatingBase + LocalBottomOverlayInset.current else dockedBase

/** Max width for single-column settings / form / reading pages on tablets. */
val WideFormContentMaxWidth: Dp = 840.dp

/** Max width for track-list style pages on tablets. */
val WideListContentMaxWidth: Dp = 960.dp

/**
 * Keeps single-column page content readable on wide windows: the content stretches up to
 * [maxWidth] and is centered in the available width. Compact phone windows (narrower than
 * [maxWidth]) are unaffected and keep their full-width layout.
 */
fun Modifier.wideCentered(maxWidth: Dp): Modifier =
    fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = maxWidth)
        .fillMaxWidth()
