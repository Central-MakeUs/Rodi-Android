package com.dororong.rodi.feature.home.review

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
import com.dororong.rodi.core.domain.model.practice.*
import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.core.domain.repository.PracticeRepository
import com.dororong.rodi.core.domain.usecase.practice.GetSkipReasonFormUseCase
import com.dororong.rodi.core.domain.usecase.practice.SubmitSkipReasonUseCase
import com.dororong.rodi.feature.home.review.notvisited.*
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class ReviewSafetyTest {
    @get:Rule val ui = createComposeRule()
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun close() = ui.onNodeWithContentDescription("닫기").performClick()
    private val other = SkipReasonOption("other", "기타", 2, true, null, 3)
    private val busy = SkipReasonOption("busy", "일정 변경", 1, false, null, null)
    private val form = SkipReasonForm("reason", "single", "사유", null, true, listOf(busy, other))
    private val repo by lazy { mockk<PracticeRepository>() }
    private val vm by lazy { PracticeSkipReasonViewModel(GetSkipReasonFormUseCase(repo), SubmitSkipReasonUseCase(repo)) }
    private var exits = 0

    @Test
    fun `미방문 사유 입력을 글자 단위로 제한하고 제출 처리 중 재요청을 차단한다`() {
        val pending = CompletableDeferred<Unit>()
        coEvery { repo.getSkipReasonForm() } returns form
        coEvery { repo.submitSkipReason(any(), any(), any()) } coAnswers { pending.await() }
        ui.setContent { RodiTheme { PracticeSkipReasonScreen(14, { exits++ }, vm) } }
        text("다음").assertIsNotEnabled()
        text("기타").performClick()
        text("다음").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("가나다라")
        ui.runOnIdle { assertEquals("가나다", vm.uiState.value.detail) }
        close()
        text("계속 작성").performClick()
        text("다음").performClick()
        text("제출 중").assertIsNotEnabled()
        ui.runOnIdle { vm.submit() }
        coVerify(exactly = 1) { repo.submitSkipReason(14L, "other", "가나다") }
        pending.complete(Unit)
        text("소중한 의견 감사해요!").assertExists()
        text("확인").performClick()
        ui.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun `네트워크 실패 후 재시도 시 사유를 바꾸면 이전 상세 내용은 전송되지 않는다`() {
        coEvery { repo.getSkipReasonForm() } throws PracticeException.Network("offline") andThen form
        coEvery { repo.submitSkipReason(6L, "busy", null) } throws IllegalStateException("stub") andThen Unit
        ui.runOnIdle {
            vm.submit()
            vm.load(6)
            assertEquals("네트워크 연결을 확인해주세요.", vm.uiState.value.errorMessage)
            vm.consumeError()
            vm.load(6)
            vm.load(6)
            vm.submit()
            vm.selectOption(other)
            vm.updateDetail(" ")
            vm.submit()
            vm.updateDetail("사정 변경")
            vm.selectOption(busy)
            assertEquals("", vm.uiState.value.detail)
            vm.submit()
            assertEquals(false, vm.uiState.value.isSubmitted)
            assertEquals("일시적인 오류가 발생했어요. 잠시 후 다시 시도해주세요.", vm.uiState.value.errorMessage)
            vm.submit()
            assertEquals(true, vm.uiState.value.isSubmitted)
            assertEquals(null, vm.uiState.value.errorMessage)
        }
        coVerify(exactly = 2) { repo.getSkipReasonForm() }
        coVerify(exactly = 2) { repo.submitSkipReason(6L, "busy", null) }
        coVerify(exactly = 0) { repo.submitSkipReason(6L, "other", any()) }
    }

    @Test
    fun `후기 편집 재시도는 원래 후기 번호를 유지하고 수정 도중 닫기에는 확인이 필요하다`() {
        val state = MutableStateFlow(ReviewWriteUiState(placeId = 2, editingReviewId = 71, isInitializing = true))
        val editor = mockk<ReviewWriteViewModel>(relaxUnitFun = true) { every { uiState } returns state }
        ui.setContent { RodiTheme {
            ReviewWriteScreen(2, "공원", 71, onClose = { exits++ }, onCompleted = {}, viewModel = editor)
        } }
        ui.waitForIdle()
        state.value = state.value.copy(isInitializing = false, initializationErrorMessage = "읽기 실패")
        text("다시 시도").performClick()
        ui.waitForIdle()
        verify(exactly = 2) { editor.startForReviewId(2L, "공원", 71L) }
        state.value = state.value.copy(initializationErrorMessage = null)
        text("다음").assertIsNotEnabled()
        state.value = state.value.copy(isRecommended = true, difficulty = ReviewDifficulty.EASY,
            congestion = ReviewCongestion.NORMAL)
        text("다음").performClick()
        state.value = state.value.copy(step = ReviewWriteStep.Detail)
        text("완료").assertIsNotEnabled()
        text("혼자 연습").performClick()
        state.value = state.value.copy(practiceMethod = PracticeMethod.SOLO, content = "기록")
        text("완료").performClick()
        state.value = state.value.copy(isSubmitting = true)
        text("완료").assertIsNotEnabled()
        verify(exactly = 1) { editor.submit() }
        verify(exactly = 1) { editor.selectPracticeMethod(PracticeMethod.SOLO) }
        state.value = state.value.copy(isSubmitting = false)
        close()
        text("계속 작성").performClick()
        verify(exactly = 0) { editor.discardDraft() }
        close()
        text("나가기").performClick()
        ui.runOnIdle { assertEquals(1, exits) }
        verify(exactly = 1) { editor.discardDraft() }
    }
}
