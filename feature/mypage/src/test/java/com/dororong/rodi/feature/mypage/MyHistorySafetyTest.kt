package com.dororong.rodi.feature.mypage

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
import com.dororong.rodi.feature.mypage.practicerecords.*
import com.dororong.rodi.feature.mypage.savedcourses.*
import com.dororong.rodi.feature.mypage.drivinggoal.*
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.practice.PracticeStatus
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import io.mockk.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class MyHistorySafetyTest {
    @get:Rule val ui = createComposeRule()
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)

    @Test
    fun `연습 기록은 작성 가능 여부를 구분하고 삭제된 코스는 후기 작성을 막는다`() {
        val state = MutableStateFlow(PracticeRecordsUiState(isLoading = true))
        val vm = mockk<PracticeRecordsViewModel>(relaxUnitFun = true) { every { uiState } returns state }
        val targets = mutableListOf<Pair<Long, String>>()
        ui.setContent { RodiTheme {
            PracticeRecordsScreen({}, { id, name -> targets.add(id to name) }, viewModel = vm)
        } }
        text("아직 연습기록이 없어요!").assertDoesNotExist()
        state.value = PracticeRecordsUiState(initialError = "연결 실패")
        text("다시 시도").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.refresh() }
        state.value = PracticeRecordsUiState()
        text("아직 연습기록이 없어요!").assertExists()
        val record = PracticeRecord(1, 7, "강변", listOf(PracticeType.ROUNDABOUT), 2,
            Instant.EPOCH, false, PracticeStatus.VISITED)
        state.value = PracticeRecordsUiState(records = listOf(record))
        text("후기 작성").performClick()
        state.value = state.value.copy(records = listOf(record.copy(hasReview = true)))
        text("작성 완료").assertIsNotEnabled()
        state.value = state.value.copy(records = listOf(record.copy(practiceTypes = listOf(PracticeType.PARKING))))
        text("작성 불가").assertIsNotEnabled()
        state.value = state.value.copy(records = listOf(record.copy(isDeleted = true, visitedAt = null)))
        text("삭제된 코스").assertIsNotEnabled()
        ui.runOnIdle { assertEquals(listOf(7L to "강변"), targets) }
    }

    @Test
    fun `목표가 같으면 저장하지 않으며 전송 도중에는 뒤로 가기로 기록을 잃지 않는다`() {
        val state = MutableStateFlow(DrivingGoalUiState())
        val vm = mockk<DrivingGoalViewModel>(relaxUnitFun = true) {
            every { uiState } returns state
            every { effect } returns emptyFlow()
        }
        var exits = 0
        ui.setContent { RodiTheme { DrivingGoalScreen(onBack = { exits++ }, viewModel = vm) } }
        desc("저장").assertIsNotEnabled()
        state.value = DrivingGoalUiState("안전", "안전", isLoading = false)
        desc("저장").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("주차 연습")
        ui.waitForIdle()
        verify { vm.updateGoal("주차 연습") }
        state.value = state.value.copy(goal = "주차 연습")
        desc("저장").performClick()
        state.value = state.value.copy(isSaving = true)
        desc("저장").assertIsNotEnabled()
        desc("뒤로가기").performClick()
        ui.runOnIdle { assertEquals(0, exits) }
        verify(exactly = 1) { vm.save() }
        state.value = state.value.copy(isSaving = false, saveSucceeded = true)
        ui.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun `저장 목록에서 추가 페이지가 실패해도 먼저 받은 장소를 열 수 있다`() {
        val state = MutableStateFlow(SavedCoursesUiState())
        val vm = mockk<SavedCoursesViewModel>(relaxUnitFun = true) { every { uiState } returns state }
        val ids = mutableListOf<Long>()
        ui.setContent { RodiTheme { SavedCoursesScreen({}, { ids.add(it) }, viewModel = vm) } }
        text("다시 시도").assertDoesNotExist()
        state.value = SavedCoursesUiState(isLoading = false, initialError = "조회 오류")
        text("다시 시도").performClick()
        val course = PlaceSummary(9, PlaceType.COURSE, "시장 코스", "강변로", GeoPoint(37.4, 127.0),
            101, listOf(PracticeType.ROUNDABOUT), "주행 연습", 1200, null, null, false)
        state.value = SavedCoursesUiState(isLoading = false, totalCount = 11, places = listOf(course),
            hasNext = true, nextCursor = "page2")
        text("11개").assertExists()
        ui.waitForIdle()
        verify(exactly = 1) { vm.loadNextPage() }
        state.value = state.value.copy(nextPageError = "추가 조회 오류")
        text("다시 시도").performClick()
        text("시장 코스").performClick()
        ui.runOnIdle { assertEquals(listOf(9L), ids) }
        verify(exactly = 2) { vm.retry() }
    }
}
