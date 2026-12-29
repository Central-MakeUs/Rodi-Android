package com.dororong.rodi.feature.mypage.myposts

import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel
import com.dororong.rodi.core.domain.model.member.MyReview
import com.dororong.rodi.core.domain.model.review.Review
import com.dororong.rodi.core.domain.usecase.member.GetMyReviewsUseCase
import com.dororong.rodi.core.domain.usecase.member.HasPracticeRecordsUseCase
import com.dororong.rodi.core.domain.model.place.CursorPage
import com.dororong.rodi.core.domain.usecase.review.DeleteReviewUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyPostPagingSafetyTest {
    private val dispatcher = StandardTestDispatcher()
    private val deleteReview = mockk<DeleteReviewUseCase>()
    private val getMyReviews = mockk<GetMyReviewsUseCase>()
    private val hasPracticeRecordsUseCase = mockk<HasPracticeRecordsUseCase>()

    @BeforeEach fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterEach fun tearDown() = Dispatchers.resetMain()

    private val row = MyReview(1, 10, "공원", "완료", true, false, true, Instant.EPOCH)
    private fun page(next: String?, vararg entries: MyReview, more: Boolean = true) =
        Result.success(CursorPage(entries.toList(), more, next, null))
    private fun model() = MyPostsViewModel(deleteReview, getMyReviews, hasPracticeRecordsUseCase)

    @Test
    fun `빈 페이지 뒤 조회 실패는 빈 결과와 구분하고 재시도는 중복 항목과 무효 커서를 제거한다`() = runTest(dispatcher) {
        coEvery { getMyReviews(null,20) } returns page("a")
        coEvery { getMyReviews("a",20) } returns Result.failure(java.io.IOException()) andThen page(null, row, row)
        val vm = model()
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.isLoading)
        assertEquals(true, !vm.uiState.value.errorMessage.isNullOrBlank())
        vm.clearError()
        assertEquals(null, vm.uiState.value.errorMessage)
        vm.loadInitial()
        advanceUntilIdle()
        assertEquals(listOf(1L), vm.uiState.value.posts.map { it.review.reviewId })
        assertEquals(false, vm.uiState.value.hasNext)
        vm.loadNextPage()
        advanceUntilIdle()
        coVerify(exactly = 2) { getMyReviews("a",20) }
        coVerify(exactly = 0) { hasPracticeRecordsUseCase() }
    }

    @Test
    fun `추가 요청이 실패하면 같은 커서로 재시도하고 중복 탭과 이전 커서로의 순환은 막는다`() = runTest(dispatcher) {
        coEvery { getMyReviews(null,20) } returns page("a",row)
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        var tries = 0
        coEvery { getMyReviews("a",20) } coAnswers {
            if (++tries == 1) {
                release.await()
                Result.failure(java.io.IOException())
            } else page("b", row, row.copy(reviewId = 2))
        }
        coEvery { getMyReviews("b",20) } returns page("a",row.copy(reviewId = 3))
        val vm = model()
        advanceUntilIdle()
        vm.loadNextPage()
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(true, vm.uiState.value.isLoadingMore)
        vm.loadNextPage()
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, tries)
        assertEquals(false, vm.uiState.value.isLoadingMore)
        assertEquals(true, vm.uiState.value.errorMessage != null)
        assertEquals(1, vm.uiState.value.posts.size)
        repeat(3) { vm.loadNextPage(); advanceUntilIdle() }
        assertEquals(listOf(1L, 2L, 3L), vm.uiState.value.posts.map { it.review.reviewId })
        assertEquals(false, vm.uiState.value.hasNext)
        assertEquals(null, vm.uiState.value.errorMessage)
        assertEquals(2, tries)
        coVerify(exactly = 1) { getMyReviews("b",20) }
    }

    @Test
    fun `초기 반복 커서 뒤 연습 이력 확인이 실패해도 무한 조회와 빈 이력 이동은 막는다`() = runTest(dispatcher) {
        coEvery { getMyReviews(null,20) } returns page("a")
        coEvery { getMyReviews("a",20) } returns page("a")
        coEvery { hasPracticeRecordsUseCase() } returns Result.failure(java.io.IOException())
        val vm = model()
        advanceUntilIdle()
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.hasPracticeRecords)
        assertEquals(false, vm.uiState.value.hasNext)
        assertEquals(false, vm.uiState.value.isLoading)
        coVerify(exactly = 1) { getMyReviews("a",20) }
        coVerify(exactly = 1) { hasPracticeRecordsUseCase() }
    }
}
