package com.asmusic.expressive.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.asmusic.expressive.ui.design.ExpressiveShapes
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpressivePlayerSheetShapeTest {
    private fun bottomCorners(visibility: Float): Pair<Float, Float> {
        val density = Density(3f)
        val outline =
            ExpressiveShapes.playerBarShape { visibility }.createOutline(
                size = Size(984f, 240f),
                layoutDirection = LayoutDirection.Ltr,
                density = density,
            )
        val bar = (outline as Outline.Rounded).roundRect
        return bar.bottomLeftCornerRadius.x to bar.bottomRightCornerRadius.x
    }

    @Test
    fun sheetStartUsesLargeCornersOnAllFourSides() {
        val density = Density(3f)
        val start = sheetCornerRadiiPx(progress = 0f, density = density)
        assertEquals("topLeft", 28f * 3f, start.topLeft, 0.01f)
        assertEquals("topRight", 28f * 3f, start.topRight, 0.01f)
        assertEquals("bottomRight", 28f * 3f, start.bottomRight, 0.01f)
        assertEquals("bottomLeft", 28f * 3f, start.bottomLeft, 0.01f)
    }

    @Test
    fun sheetCornersFlattenAsTheSheetOpens() {
        val density = Density(3f)
        val half = sheetCornerRadiiPx(progress = 0.5f, density = density)
        assertEquals(14f * 3f, half.topLeft, 0.01f)
        assertEquals(14f * 3f, half.bottomLeft, 0.01f)
        val open = sheetCornerRadiiPx(progress = 1f, density = density)
        assertEquals(0f, open.topLeft, 0.01f)
        assertEquals(0f, open.bottomLeft, 0.01f)
        val clamped = sheetCornerRadiiPx(progress = 2f, density = density)
        assertEquals(0f, clamped.bottomLeft, 0.01f)
    }

    @Test
    fun playerBarBottomCornersMorphWithDockVisibility() {
        val density = Density(3f)
        val visible = bottomCorners(1f)
        assertEquals(12f * 3f, visible.first, 0.01f)
        assertEquals(12f * 3f, visible.second, 0.01f)

        val half = bottomCorners(0.5f)
        assertEquals(20f * 3f, half.first, 0.01f)
        assertEquals(20f * 3f, half.second, 0.01f)

        val hidden = bottomCorners(0f)
        assertEquals(28f * 3f, hidden.first, 0.01f)
        assertEquals(28f * 3f, hidden.second, 0.01f)
        assertEquals("overshoot stays clamped", 28f * 3f, bottomCorners(-0.4f).first, 0.01f)
        assertEquals("overshoot stays clamped", 12f * 3f, bottomCorners(1.4f).first, 0.01f)

        val topOutline =
            ExpressiveShapes.playerBarShape { 0f }.createOutline(
                size = Size(984f, 240f),
                layoutDirection = LayoutDirection.Ltr,
                density = density,
            ) as Outline.Rounded
        assertEquals(28f * 3f, topOutline.roundRect.topLeftCornerRadius.x, 0.01f)
        assertEquals(28f * 3f, topOutline.roundRect.topRightCornerRadius.x, 0.01f)
    }
}
