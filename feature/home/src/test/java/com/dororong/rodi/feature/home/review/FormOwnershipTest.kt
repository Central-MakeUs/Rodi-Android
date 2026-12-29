package com.dororong.rodi.feature.home.review
import com.dororong.rodi.feature.home.review.components.ReviewWriteDetail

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import com.dororong.rodi.feature.home.review.components.ReviewWriteBasics
import com.dororong.rodi.feature.home.detail.coursereport.CourseReportContent
import com.dororong.rodi.feature.home.detail.coursereport.CourseReportUiState
import com.dororong.rodi.core.domain.model.review.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class FormOwnershipTest {
    @get:Rule val ui = createComposeRule()
    private val events = mutableListOf<String>()
    private fun text(value: String) = ui.onNodeWithText(value)
    private val form = ReviewIssueForm("신고 사유", listOf(
        ReviewIssueOption("ROAD", "진입 금지", false, null, null),
        ReviewIssueOption("OTHER", "다른 문제", true, null, 2),
    ))
    private fun record(id: Long, value: Any) { events.add("$id-$value") }

    @Test
    fun `신고 대상을 변경하면 새 선택 상태를 읽고 이전 대상의 제출이나 뒤로가기를 호출하지 않는다`() {
        val source = mutableStateOf(CourseReportUiState(courseId = 12, form = form))
        ui.setContent {
            RodiTheme {
                val current = source.value
                val id = requireNotNull(current.courseId)
                CourseReportContent(requireNotNull(current.form), current.selected, current.detail,
                    current.canSubmit, { record(id, "back") }, { record(id, it) },
                    { record(id, it) }, { record(id, "submit") })
            }
        }
        text("제출").assertIsNotEnabled()
        text("진입 금지").assertIsOff().performClick()
        source.value = source.value.copy(selected = listOf("ROAD"))
        text("진입 금지").assertIsOn()
        text("제출").assertIsEnabled().performClick()
        source.value = source.value.copy(courseId = 34L, selected = listOf("OTHER"))
        text("진입 금지").assertIsOff()
        text("다른 문제").assertIsOn()
        text("제출").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("🚙길")
        source.value = source.value.copy(detail = "🚙길")
        text("2/2").assertExists()
        text("제출").assertIsEnabled().performClick()
        ui.onNodeWithContentDescription("뒤로가기").performClick()
        ui.runOnIdle { assertEquals(listOf("12-ROAD", "12-submit", "34-🚙길", "34-submit", "34-back"), events) }
        for (invalid in listOf(source.value.copy(isLoading = true), source.value.copy(isSubmitted = true),
            source.value.copy(form = null), source.value.copy(form = form.copy(options = listOf(
                form.options.last().copy(textInputMaxLength = null)))))) {
            assertEquals(false, invalid.canSubmit)
        }
    }

    @Test
    fun `후기 대상을 바꿔도 추천 전용 코스에 이전 사유가 보이거나 이전 작성자가 호출되지 않는다`() {
        val source = mutableStateOf(ReviewWriteUiState(placeId = 7, placeName = "언덕", issueForm = form))
        ui.setContent {
            RodiTheme {
                val input = source.value
                val id = input.placeId
                ReviewWriteBasics(input, { record(id, it) }, { record(id, it) }, { record(id, it) },
                    { record(id, it) }, { record(id, it) }, { record(id, it) },
                    Modifier.verticalScroll(rememberScrollState()))
            }
        }
        text("진입 금지").assertDoesNotExist()
        text("별로에요").performClick()
        source.value = source.value.copy(isRecommended = false)
        text("다른 문제").assertIsOff().performClick()
        source.value = source.value.copy(courseIssues = listOf("OTHER"), courseIssueDetail = "도로")
        text("다른 문제").assertIsOn()
        text("2/2").assertExists()
        source.value = ReviewWriteUiState(placeId = 8, placeName = "바다", isRecommendOnly = true)
        text("도로").assertDoesNotExist()
        text("다른 문제").assertDoesNotExist()
        text("별로에요").performClick()
        text("추천해요").performClick()
        ui.runOnIdle { assertEquals(listOf("7-false", "7-OTHER", "8-true"), events) }
    }

    @Test
    fun `이전 양식에 문제 항목이 없으면 비추천에도 난이도와 주의사항을 입력한다`() {
        ui.setContent {
            RodiTheme {
                ReviewWriteBasics(ReviewWriteUiState(placeName = "공원", isRecommended = false),
                    {}, {}, {}, { record(3, it) })
            }
        }
        text("난이도").assertExists()
        text("혼잡도").assertExists()
        ui.onNode(hasSetTextAction()).performTextInput("우회")
        ui.runOnIdle { assertEquals(listOf("3-우회"), events) }
    }

    @Test
    fun `후기 새 작성과 수정의 연습 방법을 구분하고 제출 대기와 완료 뒤 중복 저장을 차단한다`() {
        val source = mutableStateOf(ReviewWriteUiState(placeId = 28, placeName = "언덕",
            isRecommended = true, difficulty = ReviewDifficulty.EASY, congestion = ReviewCongestion.NORMAL))
        ui.setContent { RodiTheme {
            val s = source.value
            val id = s.editingReviewId ?: s.placeId
            ReviewWriteContent(s, { record(id, "back") }, { record(id, "close") },
                { record(id, it) }, { record(id, it) }, { record(id, it) }, { record(id, it) },
                { record(id, it) }, { record(id, it) }, { record(id, it) }, { record(id, it) },
                { record(id, "next") }, { record(id, "submit") }, isEditing = s.editingReviewId != null)
        } }
        text("후기 남기기").assertExists()
        text("다음").assertIsEnabled().performClick()
        source.value = source.value.copy(step = ReviewWriteStep.Detail)
        text("완료").assertIsNotEnabled()
        text("혼자 연습").performClick()
        source.value = source.value.copy(practiceMethod = PracticeMethod.SOLO)
        ui.onNodeWithContentDescription("이전 단계").performClick()
        source.value = source.value.copy(editingReviewId = 77L)
        text("후기 수정").assertExists()
        text("레벨이 변경되면 해당 후기를 수정할 수 없어요.").assertExists()
        text("동승자와 연습").performClick()
        source.value = source.value.copy(practiceMethod = PracticeMethod.WITH_COMPANION)
        text("완료").assertIsEnabled().performClick()
        source.value = source.value.copy(isSubmitting = true)
        text("완료").assertIsNotEnabled().performClick()
        source.value = source.value.copy(isSubmitting = false, isSubmitted = true)
        text("완료").assertIsNotEnabled().performClick()
        ui.runOnIdle {
            assertEquals(listOf("28-next", "28-SOLO", "28-back", "77-WITH_COMPANION", "77-submit"), events)
        }
    }

    @Test
    fun `이모지를 포함한 후기 글자 수를 표시하고 편집 종료 시 수정 전용 안내를 없앤다`() {
        val source = mutableStateOf(ReviewWriteUiState(content = "바다🚗", editingReviewId = 18))
        ui.setContent { RodiTheme {
            val current = source.value
            if (current.editingReviewId != null)
                ReviewWriteDetail(current, { record(18, it) }, { record(18, it) }, true)
            else ReviewWriteDetail(current, { record(19, it) }, { record(19, it) })
        } }
        text("3").assertExists()
        text("레벨이 변경되면 해당 후기를 수정할 수 없어요.").assertExists()
        source.value = ReviewWriteUiState()
        text("바다🚗").assertDoesNotExist()
        text("레벨이 변경되면 해당 후기를 수정할 수 없어요.").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextInput("길")
        ui.runOnIdle { assertEquals(listOf("19-길"), events) }
    }

}
