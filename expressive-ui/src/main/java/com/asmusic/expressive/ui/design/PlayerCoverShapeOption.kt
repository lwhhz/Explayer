package com.asmusic.expressive.ui.design

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.RoundedPolygon

/** 圆角矩形封面（显式选择或普通形状模式）在版面中略缩小，给周围留出呼吸空间。 */
internal const val ROUNDED_RECT_COVER_SCALE = 0.84f

/**
 * Player artwork silhouette options. [Auto] keeps the per-track shape derived from the track key;
 * every other entry pins the player cover (and its rhythm ripple) to a chosen MaterialShape.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
enum class PlayerCoverShapeOption(
    val id: String,
    val label: String,
    val polygon: RoundedPolygon?,
    val roundedRect: Boolean = false,
) {
    Auto("auto", "跟随歌曲", null),
    RoundedRect("rounded_rect", "圆角矩形", null, roundedRect = true),
    Cookie4("cookie4", "四边曲奇", MaterialShapes.Cookie4Sided),
    Cookie6("cookie6", "六边曲奇", MaterialShapes.Cookie6Sided),
    Cookie7("cookie7", "七边曲奇", MaterialShapes.Cookie7Sided),
    Cookie9("cookie9", "九边曲奇", MaterialShapes.Cookie9Sided),
    Cookie12("cookie12", "十二边曲奇", MaterialShapes.Cookie12Sided),
    PuffyDiamond("puffy_diamond", "蓬松菱形", MaterialShapes.PuffyDiamond),
    Sunny("sunny", "阳光", MaterialShapes.Sunny),
    ;

    fun resolve(trackKey: String): RoundedPolygon = polygon ?: ExpressiveShapes.trackCover(trackKey)

    companion object {
        fun fromId(id: String): PlayerCoverShapeOption = entries.firstOrNull { it.id == id } ?: Auto
    }
}
