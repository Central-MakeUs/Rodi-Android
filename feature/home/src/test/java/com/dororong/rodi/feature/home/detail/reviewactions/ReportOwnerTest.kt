package com.dororong.rodi.feature.home.detail.reviewactions

import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.core.domain.usecase.review.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReportOwnerTest {
    private val dispatcher = StandardTestDispatcher()
    private val form = mockk<GetReportFormUseCase>()
    private val submit = mockk<ReportReviewUseCase>()
    private val option = ReportFormOption("spam","스팸",1,false,null,null)
    private val formData = ReportForm("reason","신고",null,true,listOf(option))
    private fun create() = ReviewActionsViewModel(form,submit,mockk(),mockk())
    @BeforeEach fun start() = Dispatchers.setMain(dispatcher)
    @AfterEach fun finish() = Dispatchers.resetMain()

    @Test
    fun `신고 창을 닫으면 이전 양식 조회를 취소하고 같은 대상을 곧바로 다시 열 수 있다`() = runTest(dispatcher) {
        var calls = 0
        var stopped = false
        val pending = CompletableDeferred<Result<ReportForm>>()
        coEvery { form() } coAnswers {
            if (++calls == 1) try { pending.await() } finally { stopped = true }
            else Result.success(formData)
        }
        val vm = create()
        vm.loadReportForm(7)
        runCurrent()
        vm.closeReport()
        vm.loadReportForm(7)
        runCurrent()
        val cancelledBeforeResponse = stopped
        pending.complete(Result.success(formData.copy(title = "이전 양식")))
        advanceUntilIdle()
        assertEquals(formData, vm.uiState.value.reportForm)
        assertTrue(cancelledBeforeResponse)
    }

    @Test
    fun `취소를 무시하고 반환한 이전 양식도 새 대상의 상태를 덮지 않는다`() = runTest(dispatcher) {
        val pending = CompletableDeferred<Result<ReportForm>>()
        var calls = 0
        coEvery { form() } coAnswers {
            if (++calls == 1) withContext(NonCancellable) { pending.await() } else Result.success(formData)
        }
        val vm = create()
        vm.loadReportForm(1)
        runCurrent()
        vm.closeReport()
        vm.loadReportForm(2)
        runCurrent()
        pending.complete(Result.success(formData.copy(title = "오래된 양식")))
        advanceUntilIdle()
        assertEquals(2L, vm.uiState.value.reportReviewId)
        assertEquals(formData, vm.uiState.value.reportForm)
    }

    private fun lateSubmission(success: Boolean) = runTest(dispatcher) {
        val result = CompletableDeferred<Result<Unit>>()
        coEvery { form() } returns Result.success(formData)
        coEvery { submit(1L,any()) } coAnswers { result.await() }
        val vm = create()
        vm.loadReportForm(1)
        runCurrent()
        vm.selectReportOption(option)
        vm.submitReport()
        runCurrent()
        vm.closeReport()
        vm.loadReportForm(2)
        runCurrent()
        result.complete(if (success) Result.success(Unit) else Result.failure(IllegalStateException()))
        advanceUntilIdle()
        assertEquals(2L, vm.uiState.value.reportReviewId)
        assertFalse(vm.uiState.value.isReportSubmitted)
        assertNull(vm.uiState.value.reportErrorMessage)
        coVerify(exactly = 1) { submit(1L,any()) }
        coVerify(exactly = 0) { submit(2L,any()) }
    }

    @Test fun `늦은 접수 성공은 다른 신고 대상의 완료 상태를 바꾸지 않는다`() = lateSubmission(true)
    @Test fun `늦은 접수 실패는 다른 신고 대상에게 오류를 띄우지 않는다`() = lateSubmission(false)
}
