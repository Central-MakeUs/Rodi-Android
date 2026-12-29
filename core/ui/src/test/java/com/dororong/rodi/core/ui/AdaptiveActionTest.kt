package com.dororong.rodi.core.ui
import androidx.compose.material3.Text
import com.dororong.rodi.core.ui.components.RodiPopupMenu
import com.dororong.rodi.core.ui.components.dialog.RodiDialog

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dororong.rodi.core.ui.theme.RodiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import com.dororong.rodi.core.ui.components.RodiIllustratedEmptyState
import com.dororong.rodi.core.ui.components.button.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class AdaptiveActionTest {
    @get:Rule val ui = createComposeRule()
    private val tapped = mutableListOf<String>()
    private fun desc(label: String) = ui.onNodeWithContentDescription(label)
    private fun text(label: String) = ui.onNodeWithText(label)

    @Test
    fun `좁은 아이콘을 넓은 동작으로 교체해도 터치 범위와 비활성 상태와 접근성 설명을 유지한다`() {
        val selected = mutableStateOf(false)
        val busy = mutableStateOf(false)
        ui.setContent { RodiTheme {
            val edit = selected.value
            val label = if (edit) "수정 종료" else "설정 열기"
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                RodiIconButton(
                    painterResource(if (edit) R.drawable.ic_chevron_left else R.drawable.ic_settings),
                    { tapped.add(label) }, Modifier.padding(if (edit) 8.dp else 12.dp),
                    iconSize = if (edit) 28.dp else 20.dp, touchSize = if (edit) 56.dp else 48.dp,
                    layoutSize = if (edit) 40.dp else 24.dp, rippleRadius = if (edit) 28.dp else 24.dp,
                    contentDescription = label, tint = if (busy.value) Color.Gray else Color.Black, enabled = !busy.value)
            }
        } }
        desc("설정 열기").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        selected.value = true
        busy.value = true
        desc("설정 열기").assertDoesNotExist()
        desc("수정 종료").assertIsNotEnabled().performClick()
        busy.value = false
        desc("수정 종료").assertWidthIsAtLeast(56.dp).assertHeightIsAtLeast(56.dp).performClick()
        ui.runOnIdle { assertEquals(listOf("설정 열기", "수정 종료"), tapped) }
    }

    @Test
    fun `재시도에서 빈 목록으로 바뀌면 오류 설명이 사라지고 새 작업만 허용한다`() {
        val failed = mutableStateOf(true)
        val submitting = mutableStateOf(false)
        ui.setContent { RodiTheme {
            val retry = failed.value
            val action = if (retry) "다시 시도" else "등록하기"
            RodiIllustratedEmptyState(
                painter = painterResource(if (retry) R.drawable.ic_chevron_left else R.drawable.ic_settings),
                imageSize = if (retry) 48.dp else 72.dp, imageWidth = if (retry) 48.dp else 96.dp,
                topPadding = if (retry) 20.dp else 40.dp, modifier = Modifier.padding(if (retry) 12.dp else 16.dp),
                title = if (retry) "연결 실패" else "등록한 코스가 없습니다",
                description = if (retry) "네트워크를 확인하세요" else null,
            ) {
                RodiButton(action, { tapped.add(action) },
                    modifier = Modifier.padding(horizontal = if (retry) 10.dp else 4.dp),
                    enabled = !submitting.value, fillMaxWidth = !retry,
                    height = if (retry) 48.dp else 56.dp, shape = RoundedCornerShape(if (retry) 4.dp else 12.dp),
                    contentPadding = PaddingValues(if (retry) 4.dp else 8.dp),
                    variant = if (retry) RodiButtonVariant.Secondary else RodiButtonVariant.Primary)
            }
        } }
        text("네트워크를 확인하세요").assertIsDisplayed()
        text("다시 시도").assertHeightIsEqualTo(48.dp).performClick()
        failed.value = false
        text("다시 시도").assertDoesNotExist()
        text("네트워크를 확인하세요").assertDoesNotExist()
        text("등록한 코스가 없습니다").assertIsDisplayed()
        text("등록하기").assertHeightIsEqualTo(56.dp).performClick()
        submitting.value = true
        text("등록하기").assertIsNotEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf("다시 시도", "등록하기"), tapped) }
    }

    @Test
    fun `작업 중 닫기 버튼과 이전 안내 문구가 사라지고 재시도 안내는 새 창의 닫기 동작만 보낸다`() {
        val phase = mutableStateOf("저장 전")
        ui.setContent { RodiTheme {
            val label = phase.value
            val busy = label == "저장 중"
            RodiDialog({ tapped.add(label) }, Modifier.width(if (busy) 240.dp else 300.dp),
                PaddingValues(if (busy) 8.dp else 24.dp), !busy, !busy) {
                Text(label)
            }
        } }
        text("저장 전").assertIsDisplayed()
        desc("닫기").performClick()
        phase.value = "저장 중"
        desc("닫기").assertDoesNotExist()
        text("저장 전").assertDoesNotExist()
        phase.value = "재시도"
        text("재시도").assertExists()
        desc("닫기").performClick()
        ui.runOnIdle { assertEquals(listOf("저장 전","재시도"),tapped) }
    }

    @Test
    fun `열린 메뉴 항목이 교체되면 이전 선택을 버리고 목록이 움직일 때 한 번만 닫는다`() {
        val selected = mutableStateOf("A")
        val open = mutableStateOf(true)
        val scrolled = mutableStateOf(false)
        val scroll = object : androidx.compose.foundation.gestures.ScrollableState {
            override val isScrollInProgress get() = scrolled.value
            override fun dispatchRawDelta(delta: Float) = 0f
            override suspend fun scroll(
                scrollPriority: androidx.compose.foundation.MutatePriority,
                block: suspend androidx.compose.foundation.gestures.ScrollScope.() -> Unit,
            ) = Unit
        }
        ui.setContent { RodiTheme {
            val key = selected.value
            val items = if (key == "A") listOf("수정", "삭제") else listOf("신고", "차단")
            RodiPopupMenu(open.value, items,
                { tapped.add(key + items[it]) }, { tapped.add(key + "닫기"); open.value = false },
                Modifier.padding(if (key == "A") 4.dp else 8.dp),
                if (key == "A") 110.dp else 140.dp, if (key == "A") null else scroll)
        } }
        text("수정").performClick()
        selected.value = "B"
        text("삭제").assertDoesNotExist()
        text("차단").performClick()
        scrolled.value = true
        ui.waitForIdle()
        text("차단").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("A수정", "B차단", "B닫기"), tapped) }
    }

}
