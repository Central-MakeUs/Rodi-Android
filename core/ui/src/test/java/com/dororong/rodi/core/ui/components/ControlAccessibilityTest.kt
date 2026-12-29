package com.dororong.rodi.core.ui.components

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
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dororong.rodi.core.ui.R
import com.dororong.rodi.core.ui.components.button.*
import com.dororong.rodi.core.ui.components.dialog.*
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class ControlAccessibilityTest {
    @get:Rule val ui = createComposeRule()
    private val events = mutableListOf<String>()
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)

    @Test
    fun `큰 글자에서는 두 동작이 겹치지 않고 완료된 뒤에는 새 항목의 확인만 전달된다`() {
        var scale by mutableStateOf(1f)
        var item by mutableStateOf(1)
        var saving by mutableStateOf(false)
        ui.setContent { RodiTheme {
            val id = item
            val single = id == 2
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                RodiAlertDialog(
                    confirmText = if (single) "완료" else "삭제", onConfirm = { events.add("ok$id") },
                    onDismissRequest = { events.add("close$id") },
                    title = if (single) null else "삭제 확인", description = if (single) null else "정말 삭제하시겠습니까?",
                    descriptionMaxLines = 3, dismissText = if (single) null else "보류",
                    onDismiss = if (single) null else { { events.add("cancel$id") } },
                    enabled = !saving, dismissible = !saving, showCloseButton = single,
                    titleContent = if (single) { { Text("저장했어요") } } else null,
                )
            }
        } }
        val normal = text("보류").getUnclippedBoundsInRoot()
        assertTrue(normal.right <= text("삭제").getUnclippedBoundsInRoot().left)
        text("보류").performClick()
        scale = 1.5f
        val large = text("보류").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(large.bottom <= text("삭제").assertIsDisplayed().getUnclippedBoundsInRoot().top)
        text("삭제").performClick()
        saving = true
        text("삭제").assertIsNotEnabled().performClick()
        text("보류").assertIsNotEnabled().performClick()
        ui.runOnIdle { saving = false; item = 2 }
        text("삭제 확인").assertDoesNotExist()
        text("보류").assertDoesNotExist()
        text("저장했어요").assertIsDisplayed()
        text("완료").performClick()
        desc("닫기").performClick()
        ui.runOnIdle { assertEquals(listOf("cancel1", "ok1", "ok2", "close2"), events) }
    }

    @Test
    fun `기본 취소는 닫기로 전달되고 작성 중 이탈에서 계속 작성과 나가기는 다른 동작이다`() {
        var editing by mutableStateOf(false)
        ui.setContent { RodiTheme {
            if (!editing) RodiAlertDialog("동의", { events.add("agree") }, { events.add("close") }, dismissText = "다음에")
            else RodiUnsavedChangesDialog({ events.add("continue") }, { events.add("exit") })
        } }
        text("다음에").performClick()
        editing = true
        text("계속 작성").performClick()
        text("나가기").performClick()
        ui.runOnIdle { assertEquals(listOf("close", "continue", "exit"), events) }
    }

    @Test
    fun `일러스트가 있는 빈 목록에서 저장 중에는 버튼과 아이콘 모두 비활성이고 상태 변경 후 새 요청만 받는다`() {
        var busy by mutableStateOf(true)
        var empty by mutableStateOf(true)
        ui.setContent { RodiTheme {
            val disabled = busy
            val icon = painterResource(R.drawable.ic_settings)
            if (empty) RodiIllustratedEmptyState(icon, 64.dp, "등록 코스 없음", description = "코스를 추가하세요",
                topPadding = 20.dp, imageWidth = 72.dp) {
                RodiButton("추가", { events.add("add") }, variant = RodiButtonVariant.Secondary, enabled = !disabled,
                    fillMaxWidth = false, height = 52.dp, contentPadding = PaddingValues(6.dp), shape = RoundedCornerShape(12.dp))
                RodiIconButton(icon, { events.add("settings") }, modifier = Modifier.padding(16.dp), iconSize = 20.dp,
                    touchSize = 48.dp, layoutSize = 24.dp, rippleRadius = 26.dp,
                    contentDescription = "설정 이동", tint = Color.Black, enabled = !disabled)
            } else RodiTextEmptyState("검색 결과 없음", description = null, topPadding = 16.dp) {
                RodiButton("다시 검색", { events.add("search") })
            }
        } }
        text("추가").assertIsNotEnabled().performClick()
        desc("설정 이동").assertIsNotEnabled().performClick()
        busy = false
        text("추가").assertIsEnabled().performClick()
        desc("설정 이동").assertIsEnabled().performClick()
        empty = false
        text("코스를 추가하세요").assertDoesNotExist()
        desc("설정 이동").assertDoesNotExist()
        text("다시 검색").performClick()
        ui.runOnIdle { assertEquals(listOf("add", "settings", "search"), events) }
    }

    @Test
    fun `하단 탭은 항상 하나만 선택되어 있고 등록과 마이와 홈의 콜백이 섞이지 않는다`() {
        var tab by mutableStateOf(RodiBottomNavigationDestination.Home)
        ui.setContent { RodiTheme {
            val origin = tab
            RodiBottomNavigation(origin, { events.add("$origin-home") }, { events.add("$origin-my") },
                onRegisterClick = { events.add("$origin-add") })
        } }
        for ((current, label, next) in listOf(Triple(RodiBottomNavigationDestination.Home, "홈", "등록"),
            Triple(RodiBottomNavigationDestination.Register, "등록", "마이"), Triple(RodiBottomNavigationDestination.My, "마이", "홈"))) {
            tab = current
            text(label).assertIsSelected()
            ui.onAllNodes(isSelected()).assertCountEquals(1)
            text(next).assertIsNotSelected().performClick()
        }
        ui.runOnIdle { assertEquals(listOf("Home-add", "Register-my", "My-home"), events) }
    }
}
