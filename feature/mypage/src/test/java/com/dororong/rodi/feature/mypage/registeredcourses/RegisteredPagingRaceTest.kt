package com.dororong.rodi.feature.mypage.registeredcourses

import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.core.domain.model.place.CursorPage
import com.dororong.rodi.core.domain.usecase.course.*
import io.mockk.*
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RegisteredPagingRaceTest {
    private val dispatcher = StandardTestDispatcher()
    private val get = mockk<GetMyRegisteredCoursesUseCase>()
    private val delete = mockk<DeleteRegisteredCourseUseCase>()
    private val a = RegisteredCourse(10, "언덕", CourseApprovalStatus.PENDING, Instant.EPOCH)
    private val b = a.copy(courseId = 11, name = "바다", approvalStatus = CourseApprovalStatus.APPROVED)
    private val first = CursorPage(listOf(a), true, "cursor", 2)
    private val last = CursorPage(listOf(b), false, null, 2)
    @BeforeEach fun setup() {
        Dispatchers.setMain(dispatcher)
        coEvery { get(null, null, 20) } returns Result.success(first)
        coEvery { get(CourseApprovalStatus.APPROVED, null, 20) } returns Result.success(last)
    }
    @AfterEach fun reset() = Dispatchers.resetMain()

    @Test
    fun `페이지 요청 중 필터를 바꿨다가 돌아오면 취소된 커서를 다시 사용할 수 있다`() = runTest(dispatcher) {
        var calls = 0
        coEvery { get(null, "cursor", 20) } coAnswers {
            if (++calls == 1) awaitCancellation()
            Result.success(last)
        }
        val vm = RegisteredCoursesViewModel(get, delete)
        advanceUntilIdle()
        vm.loadNextPage()
        runCurrent()
        assertTrue(vm.uiState.value.isLoadingMore)
        vm.selectFilter(RegisteredCourseFilter.APPROVED)
        advanceUntilIdle()
        assertEquals(listOf(b), vm.uiState.value.courses)
        vm.selectFilter(RegisteredCourseFilter.ALL)
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(listOf(a, b), vm.uiState.value.courses)
        assertFalse(vm.uiState.value.isLoadingMore)
        assertEquals(2, calls)
    }

    @Test
    fun `목록 갱신보다 이전의 페이지 응답이 늦게 오면 새 결과에 섞지 않는다`() = runTest(dispatcher) {
        val late = CompletableDeferred<CursorPage<RegisteredCourse>>()
        coEvery { get(null, "cursor", 20) } coAnswers { Result.success(late.await()) }
        val vm = RegisteredCoursesViewModel(get, delete)
        advanceUntilIdle()
        vm.loadNextPage()
        runCurrent()
        assertTrue(vm.uiState.value.isLoadingMore)
        coEvery { get(null, null, 20) } returns Result.success(CursorPage(emptyList(), false, null, 0))
        vm.loadInitial()
        runCurrent()
        assertTrue(vm.uiState.value.courses.isEmpty())
        late.complete(last)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.courses.isEmpty(), "이전 페이지가 목록 초기화 후 다시 나타남")
    }

    @Test
    fun `추가 로드 실패 시 기존 데이터를 유지하고 재시도는 같은 커서를 한 번만 쓴다`() = runTest(dispatcher) {
        coEvery { get(null, "cursor", 20) } returnsMany listOf(Result.failure(IllegalStateException()),
            Result.success(last.copy(hasNext = true, nextCursor = null)))
        val vm = RegisteredCoursesViewModel(get, delete)
        vm.loadNextPage()
        advanceUntilIdle()
        vm.selectFilter(RegisteredCourseFilter.ALL)
        vm.loadNextPage()
        vm.loadNextPage()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.appendErrorMessage)
        assertEquals(listOf(a), vm.uiState.value.courses)
        vm.retry()
        assertNull(vm.uiState.value.appendErrorMessage)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasNext)
        assertEquals(listOf(a, b), vm.uiState.value.courses)
        vm.loadNextPage()
        advanceUntilIdle()
        coVerify(exactly = 2) { get(null, "cursor", 20) }
    }

    @Test
    fun `삭제 확정은 한 번만 보내고 실패하면 재시도 전까지 항목을 보존한다`() = runTest(dispatcher) {
        coEvery { delete(a.courseId) } returnsMany listOf(Result.failure(IllegalStateException()), Result.success(Unit))
        val vm = RegisteredCoursesViewModel(get, delete)
        advanceUntilIdle()
        vm.delete(a)
        vm.delete(a)
        assertEquals(a.courseId, vm.uiState.value.deletingCourseId)
        advanceUntilIdle()
        coVerify(exactly = 1) { delete(a.courseId) }
        assertNotNull(vm.uiState.value.errorMessage)
        assertNull(vm.uiState.value.deletingCourseId)
        assertEquals(listOf(a), vm.uiState.value.courses)
        vm.clearError()
        assertNull(vm.uiState.value.errorMessage)
        vm.delete(a)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.courses.isEmpty())
    }
}
