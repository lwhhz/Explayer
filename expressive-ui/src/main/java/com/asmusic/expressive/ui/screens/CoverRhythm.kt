package com.asmusic.expressive.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.design.MusicPulseState
import kotlin.math.pow

/**
 * Theme-colored short ripples that follow the cover's silhouette. Each ring is tied to one
 * tracked beat emitted by [MusicPulseState] and lives only 300–500 ms: it expands quickly from
 * 1.03× to 1.12–1.20× with a crisp fade (alpha ≤ 0.7), so every beat reads as a clean pop instead
 * of stacking long-lived rings. Stronger beats are slightly larger and brighter; quiet passages
 * stay still because the beat clock stops emitting beats when confidence drops.
 */
@Composable
internal fun CoverRipple(
    shape: Shape,
    pulse: MusicPulseState?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val tertiary = scheme.tertiary
    Canvas(modifier = modifier) {
        val state = pulse ?: return@Canvas
        if (!state.active) return@Canvas
        val clock = state.clockSeconds
        val ripples = state.ripples
        if (ripples.isEmpty()) return@Canvas
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseStroke = 2.6.dp.toPx()
        for (ripple in ripples) {
            val age = clock - ripple.bornAt
            val phase = (age / ripple.lifetime).coerceIn(0f, 1f)
            if (age < 0f || phase >= 1f) continue
            val remaining = 1f - phase
            val eased = 1f - remaining * remaining * remaining
            val maxScale = 1.12f + 0.08f * ripple.strength
            val scale = 1.03f + (maxScale - 1.03f) * eased
            val alpha =
                (remaining.pow(1.15f) * (0.34f + 0.34f * ripple.strength)).coerceIn(0f, 0.7f)
            if (alpha <= 0.008f) continue
            val color =
                when (ripple.band) {
                    0 -> primary.copy(alpha = alpha)
                    1 -> tertiary.copy(alpha = alpha * 0.92f)
                    else -> tertiary.copy(alpha = alpha * 0.78f)
                }
            val stroke = baseStroke * (0.8f + 0.45f * ripple.strength)
            withTransform({ scale(scaleX = scale, scaleY = scale, pivot = center) }) {
                drawPath(
                    path = path,
                    color = color,
                    style =
                        Stroke(
                            width = stroke / scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                )
            }
        }
    }
}
