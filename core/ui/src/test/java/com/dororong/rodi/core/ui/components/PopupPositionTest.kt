package com.dororong.rodi.core.ui.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class PopupPositionTest {
    @Test
    fun `메뉴는 읽기 방향 끝에 맞추고 가장자리와 작은 창 안에서 위치를 제한한다`() {
        fun point(anchor: IntRect, direction: LayoutDirection, width: Int = 160) =
            BelowAnchorEndAlignedPositionProvider.calculatePosition(
                anchor, IntSize(width, 180), direction, IntSize(70, 50),
            )
        val middle = IntRect(60, 40, 100, 80)
        assertEquals(IntOffset(30, 80), point(middle, LayoutDirection.Ltr))
        assertEquals(IntOffset(60, 80), point(middle, LayoutDirection.Rtl))
        assertEquals(IntOffset(0, 130), point(IntRect(0, 150, 20, 170), LayoutDirection.Ltr))
        assertEquals(IntOffset(90, 130), point(IntRect(140, 150, 160, 170), LayoutDirection.Rtl))
        assertEquals(IntOffset(0, 80), point(middle, LayoutDirection.Rtl, 40))
    }
}
