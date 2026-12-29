package com.dororong.rodi.feature.home.detail


import com.dororong.rodi.feature.home.detail.reviewactions.*
import com.dororong.rodi.feature.home.detail.coursereport.*
import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.core.domain.usecase.review.*
import com.dororong.rodi.core.domain.usecase.course.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReportTargetSafetyTest {
    private val dispatcher = StandardTestDispatcher()
    private val reviewForm = mockk<GetReportFormUseCase>()
    private val submitReview = mockk<ReportReviewUseCase>()
    private val courseForm = mockk<GetCourseReportFormUseCase>()
    private val submitCourse = mockk<ReportCourseUseCase>()
    private val spam = ReportFormOption("spam", "스팸", 1, false, null, null)
    private val other = ReportFormOption("text", "기타", 2, true, "상세", 4)
    private val report = ReportForm("question", "신고", null, true, listOf(spam, other))
    private val form = ReviewIssueForm("코스", listOf(
        ReviewIssueOption("closed", "폐쇄", false, null, null), ReviewIssueOption("text", "기타", true, "기타", 4)))
    @BeforeEach fun setup() = Dispatchers.setMain(dispatcher)
    @AfterEach fun close() = Dispatchers.resetMain()

    private fun reviews() = ReviewActionsViewModel(reviewForm, submitReview, mockk(), mockk())

    @Test
    fun `같은 코스의 신고 양식이 도착하기 전에는 제출을 막고 두 번 열어도 한 번만 읽는다`() = runTest(dispatcher) {
        val result = CompletableDeferred<Result<ReviewIssueForm>>()
        coEvery { courseForm() } coAnswers { result.await() }
        val vm = CourseReportViewModel(courseForm, submitCourse)
        vm.retry()
        vm.submit()
        vm.load(8L)
        runCurrent()
        vm.toggle("closed")
        vm.updateDetail("이전")
        vm.submit()
        vm.load(8L)
        result.complete(Result.success(form))
        advanceUntilIdle()
        vm.load(8L)
        vm.toggle("removed")
        vm.updateDetail("무시")
        assertEquals("", vm.uiState.value.detail)
        assertTrue(vm.uiState.value.selected.isEmpty())
        vm.toggle("text")
        vm.updateDetail("금지🚗중넘침")
        assertEquals("금지🚗중", vm.uiState.value.detail)
        coVerify(exactly = 1) { courseForm() }
        coVerify(exactly = 0) { submitCourse(any(), any()) }
    }

    @Test
    fun `이전 코스의 취소되지 않은 조회 실패는 새 코스의 양식을 지우거나 오류를 표시하지 않는다`() = runTest(dispatcher) {
        var count = 0
        val release = CompletableDeferred<Unit>()
        coEvery { courseForm() } coAnswers {
            if (++count == 1) {
                withContext(NonCancellable) { release.await() }
                Result.failure(java.io.IOException())
            } else Result.success(form)
        }
        val vm = CourseReportViewModel(courseForm, submitCourse)
        vm.load(1L)
        runCurrent()
        vm.load(2L)
        runCurrent()
        vm.toggle("closed")
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(2L, vm.uiState.value.courseId)
        assertEquals(form, vm.uiState.value.form)
        assertNull(vm.uiState.value.loadErrorMessage)
        assertEquals(listOf("closed"), vm.uiState.value.selected)
        assertTrue(vm.uiState.value.canSubmit)
    }

    @Test
    fun `이미 받은 후기 신고 양식은 다시 요청하지 않으며 제출 중 재전송과 공백 내용은 막는다`() = runTest(dispatcher) {
        val vm = reviews()
        coEvery { reviewForm() } returns Result.success(report)
        val saved = CompletableDeferred<Result<Unit>>()
        coEvery { submitReview(any(), any()) } coAnswers { saved.await() }
        vm.submitReport()
        vm.loadReportForm(18L)
        advanceUntilIdle()
        vm.loadReportForm(18L)
        vm.submitReport()
        vm.selectReportOption(other)
        vm.updateReportDetail("   ")
        vm.submitReport()
        advanceUntilIdle()
        coVerify(exactly = 0) { submitReview(any(), any()) }
        vm.updateReportDetail("내용🚗끝추가")
        vm.submitReport()
        runCurrent()
        vm.submitReport()
        saved.complete(Result.success(Unit))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isReportSubmitted)
        coVerify(exactly = 1) { submitReview(18L, ReportSubmission("text", "내용🚗끝")) }
        coVerify(exactly = 1) { reviewForm() }
    }

    @Test
    fun `먼저 연 후기의 늦은 신고 오류는 두 번째 후기 신고 화면에 나타나지 않는다`() = runTest(dispatcher) {
        val vm = reviews()
        var count = 0
        val release = CompletableDeferred<Result<ReportForm>>()
        coEvery { reviewForm() } coAnswers { if (++count == 1) release.await() else Result.success(report) }
        vm.loadReportForm(18L)
        runCurrent()
        vm.closeReport()
        vm.loadReportForm(19L)
        runCurrent()
        vm.selectReportOption(spam)
        release.complete(Result.failure(java.io.IOException()))
        advanceUntilIdle()
        assertEquals(19L, vm.uiState.value.reportReviewId)
        assertEquals("spam", vm.uiState.value.selectedOptionCode)
        assertNull(vm.uiState.value.reportErrorMessage)
    }

    @Test
    fun `이전 후기에서 접수한 신고가 늦게 성공해도 새 후기를 신고 완료로 표시하지 않는다`() = runTest(dispatcher) {
        val vm = reviews()
        val release = CompletableDeferred<Result<Unit>>()
        coEvery { reviewForm() } returns Result.success(report)
        coEvery { submitReview(18L, any()) } coAnswers { release.await() }
        vm.loadReportForm(18L)
        runCurrent()
        vm.selectReportOption(spam)
        vm.submitReport()
        runCurrent()
        vm.closeReport()
        vm.loadReportForm(19L)
        runCurrent()
        release.complete(Result.success(Unit))
        advanceUntilIdle()
        assertEquals(19L, vm.uiState.value.reportReviewId)
        coVerify(exactly = 0) { submitReview(19L, any()) }
        assertFalse(vm.uiState.value.isReportSubmitted)
    }

    @Test
    fun `같은 후기라도 닫은 창의 느린 응답이 다시 연 창의 양식을 덮지 않는다`() = runTest(dispatcher) {
        val vm = reviews()
        var count = 0
        val release = CompletableDeferred<Result<ReportForm>>()
        coEvery { reviewForm() } coAnswers { if (++count == 1) release.await() else Result.success(report) }
        vm.loadReportForm(7L)
        runCurrent()
        vm.closeReport()
        vm.loadReportForm(7L)
        runCurrent()
        vm.selectReportOption(spam)
        release.complete(Result.success(report.copy(options = listOf(other))))
        advanceUntilIdle()
        assertEquals(report, vm.uiState.value.reportForm)
        assertEquals("spam", vm.uiState.value.selectedOptionCode)
    }

}
