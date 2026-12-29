package com.dororong.rodi.feature.home.detail

import com.dororong.rodi.feature.home.detail.reviewactions.ReviewActionsViewModel
import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.core.domain.usecase.review.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReportWindowRetryTest {
    private val dispatcher = StandardTestDispatcher()
    private val form = mockk<GetReportFormUseCase>()
    private val send = mockk<ReportReviewUseCase>()
    private val free = ReportFormOption("etc", "기타", 1, true, "설명", null)
    private val response = ReportForm("question", "사유", null, true, listOf(free))
    @BeforeEach fun setup() = Dispatchers.setMain(dispatcher)
    @AfterEach fun close() = Dispatchers.resetMain()

    @Test
    fun `실행 전 닫힌 창의 조회와 제출을 취소하고 다음 창에서는 선택 상태를 초기화한다`() = runTest(dispatcher) {
        coEvery { form() } returns Result.success(response)
        val vm = ReviewActionsViewModel(form, send, mockk(), mockk())
        vm.loadReportForm(11)
        vm.closeReport()
        advanceUntilIdle()
        coVerify(exactly = 0) { form() }
        vm.loadReportForm(12)
        advanceUntilIdle()
        vm.selectReportOption(free)
        vm.updateReportDetail("상세 내용")
        assertEquals("상세 내용", vm.uiState.value.reportDetail)
        vm.submitReport()
        vm.closeReport()
        vm.loadReportForm(13)
        advanceUntilIdle()
        coVerify(exactly = 0) { send(any(), any()) }
        assertEquals(13L, vm.uiState.value.reportReviewId)
        assertEquals("", vm.uiState.value.reportDetail)
        assertNull(vm.uiState.value.selectedOptionCode)
        assertFalse(vm.uiState.value.isReportSubmitting)
    }

    @Test
    fun `조회가 실패하면 같은 신고 대상을 다시 열 수 있고 접수 오류를 지워도 작성 내용은 유지된다`() = runTest(dispatcher) {
        coEvery { form() } returnsMany listOf(Result.failure(IllegalStateException()), Result.success(response))
        coEvery { send(41L, any()) } returns Result.failure(IllegalStateException())
        val vm = ReviewActionsViewModel(form, send, mockk(), mockk())
        vm.loadReportForm(41)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.reportErrorMessage)
        vm.loadReportForm(41)
        advanceUntilIdle()
        assertNull(vm.uiState.value.reportErrorMessage)
        vm.selectReportOption(free)
        vm.updateReportDetail("근거 기록")
        vm.submitReport()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.reportErrorMessage)
        vm.consumeReportError()
        assertNull(vm.uiState.value.reportErrorMessage)
        assertEquals("근거 기록", vm.uiState.value.reportDetail)
        assertFalse(vm.uiState.value.isReportSubmitted)
        coVerify(exactly = 1) { send(41L, ReportSubmission("etc", "근거 기록")) }
    }
}
