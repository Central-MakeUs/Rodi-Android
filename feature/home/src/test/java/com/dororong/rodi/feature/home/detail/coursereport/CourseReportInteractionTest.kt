package com.dororong.rodi.feature.home.detail.coursereport

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dororong.rodi.core.ui.theme.RodiTheme
import com.dororong.rodi.core.domain.model.review.ReviewIssueForm
import com.dororong.rodi.core.domain.model.review.ReviewIssueOption
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class CourseReportInteractionTest {
    @get:Rule val ui = createComposeRule()
    private var closes = 0
    private val course = mutableStateOf(42L)
    private val state = MutableStateFlow(CourseReportUiState(isLoading = true))
    private val form = ReviewIssueForm("문제", listOf(
        ReviewIssueOption("BLOCK", "공사", false, null, null),
        ReviewIssueOption("OTHER", "기타", true, "사유", 2),
    ))
    private val model by lazy { mockk<CourseReportViewModel>(relaxUnitFun = true) {
        every { uiState } returns state
    } }
    private fun show() = ui.setContent {
        RodiTheme { CourseReportScreen(course.value, { closes++ }, viewModel = model) }
    }
    private fun text(s: String) = ui.onNodeWithText(s)

    @Test
    fun `신고 양식 오류는 재시도와 닫기를 분리하고 코스가 바뀔 때만 새 양식을 요청한다`() {
        show()
        text("제출").assertDoesNotExist()
        state.value = CourseReportUiState(loadErrorMessage = "불러오지 못했습니다")
        text("다시 시도").performClick()
        verify(exactly = 1) { model.retry() }
        assertEquals(0, closes)
        state.value = CourseReportUiState(form = form)
        text("제출").assertIsNotEnabled()
        course.value = 94L
        ui.waitForIdle()
        verify(exactly = 1) { model.load(42L) }
        verify(exactly = 1) { model.load(94L) }
        state.value = CourseReportUiState(loadErrorMessage = "다시 실패")
        text("닫기").performClick()
        ui.runOnIdle { assertEquals(1, closes) }
        verify(exactly = 1) { model.close() }
    }

    @Test
    fun `양식에서 사라진 항목과 직접 입력 길이를 검사하고 제출 중 재클릭과 이탈을 막는다`() {
        val ready = CourseReportUiState(courseId = 42, form = form)
        state.value = ready
        show()
        text("기타").performClick()
        verify(exactly = 1) { model.toggle("OTHER") }
        for (invalid in listOf(ready.copy(selected = listOf("UNKNOWN")),
            ready.copy(selected = listOf("OTHER"), detail = " "),
            ready.copy(selected = listOf("OTHER"), detail = "세글자"))) {
            state.value = invalid
            text("제출").assertIsNotEnabled()
        }
        val valid = ready.copy(selected = listOf("OTHER"), detail = "좁음")
        state.value = valid
        text("제출").assertIsEnabled().performClick()
        state.value = valid.copy(isSubmitting = true)
        text("제출").assertIsNotEnabled().performClick()
        ui.onNodeWithContentDescription("뒤로가기").performClick()
        verify(exactly = 0) { model.close() }
        verify(exactly = 1) { model.submit() }
        assertEquals(0, closes)
        state.value = valid.copy(errorMessage = "저장 실패")
        text("저장 실패").assertExists()
        verify(exactly = 1) { model.consumeError() }
        text("제출").performClick()
        verify(exactly = 2) { model.submit() }
        state.value = valid.copy(isSubmitted = true)
        text("신고가 접수되었습니다.").assertIsDisplayed()
        text("확인").performClick()
        ui.runOnIdle { assertEquals(1, closes) }
    }
}
