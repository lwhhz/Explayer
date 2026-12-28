package com.asmusic.expressive.ui.design

import androidx.compose.runtime.Immutable

/**
 * Immutable inputs for resolving top-level overlay layers during a player transition.
 *
 * The app shell only reads the resolved layer description; it does not encode feature-specific
 * visibility rules or platform branches itself.
 */
@Immutable
data class PlayerOverlayTransitionInput(
    val topLevelRoute: Boolean,
    val heartPageVisible: Boolean,
    val hasContinuousSheet: Boolean,
    val playerExpanded: Boolean,
    val sheetOverlayActive: Boolean,
    val sheetAtTop: Boolean,
    val sheetAtPlayer: Boolean,
    val exitIntent: Boolean,
)

/**
 * Resolved placement of the heart pendant overlay in the app shell's layer stack.
 *
 * [renderAbovePlayerSheet] is true for the phone container transform so the pendant stays visible
 * over the expanding/collapsing player sheet until the player is fully entered, or from the first
 * exit intent through the whole collapse.
 */
@Immutable
data class PendantOverlayLayer(
    val composed: Boolean = false,
    val visible: Boolean = false,
    val interactive: Boolean = false,
    val renderAbovePlayerSheet: Boolean = false,
)

/**
 * Single policy for the heart pendant's relationship to the player transition. Kept as a pure
 * function so the behavior is independent from composable layout code and easy to extend.
 */
object PlayerOverlayTransitionPolicy {
    fun resolve(input: PlayerOverlayTransitionInput): PendantOverlayLayer {
        if (!input.topLevelRoute || input.heartPageVisible) {
            return PendantOverlayLayer()
        }
        if (!input.hasContinuousSheet) {
            // Wide side-panel layout has no sheet transform, so the pendant is always composed on
            // top-level pages and cross-fades between visible and hidden instead of popping.
            val visible = !input.playerExpanded && !input.sheetOverlayActive && !input.exitIntent
            return PendantOverlayLayer(
                composed = true,
                visible = visible,
                interactive = visible,
                renderAbovePlayerSheet = false,
            )
        }

        val fullyEntered =
            input.playerExpanded && !input.exitIntent && input.sheetAtPlayer
        // Keep the pendant visible throughout both transition directions; only a fully entered
        // player page hides it, and an explicit exit intent reveals it immediately.
        val visible = !fullyEntered
        val settledAtTop =
            !input.playerExpanded && !input.sheetOverlayActive && input.sheetAtTop
        val interactive = visible && settledAtTop
        return PendantOverlayLayer(
            composed = true,
            visible = visible,
            interactive = interactive,
            renderAbovePlayerSheet = true,
        )
    }
}
