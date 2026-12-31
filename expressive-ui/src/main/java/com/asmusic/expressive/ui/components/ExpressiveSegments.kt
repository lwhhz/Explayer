package com.asmusic.expressive.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** 评论区、我的页入口和设置页共用的 Expressive 分段列表形状。 */
internal fun expressiveSegmentShape(
    index: Int,
    count: Int,
): Shape =
    when {
        count <= 1 -> {
            RoundedCornerShape(26.dp)
        }

        index == 0 -> {
            RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        }

        index == count - 1 -> {
            RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 26.dp, bottomEnd = 26.dp)
        }

        else -> {
            RoundedCornerShape(6.dp)
        }
    }
