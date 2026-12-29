package com.dororong.rodi.feature.mypage.practicerecords


import com.dororong.rodi.core.domain.model.place.PracticeType
import com.dororong.rodi.core.domain.model.place.CursorPage
import com.dororong.rodi.core.domain.model.practice.PracticeStatus
import com.dororong.rodi.core.domain.usecase.member.GetPracticeRecordsUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PracticePageRetryTest {
    private val dispatcher = StandardTestDispatcher()
    private val getPracticeRecords = mockk<GetPracticeRecordsUseCase>()
    private val first = PracticeRecord(1, 1, "장소", listOf(PracticeType.ROUNDABOUT), 1, Instant.EPOCH, false, PracticeStatus.VISITED)

    @BeforeEach fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { getPracticeRecords(any(), any()) } returns Result.success(CursorPage(emptyList(), false, null, 0))
    }
    @AfterEach fun tearDown() = Dispatchers.resetMain()


    @Test
    fun `연습기록의 추가 조회를 한 번만 요청하고 실패하면 기존 기록과 전체 개수를 보존한다`() = runTest(dispatcher) {
        val delayed = kotlinx.coroutines.CompletableDeferred<Result<CursorPage<PracticeRecord>>>()
        coEvery { getPracticeRecords(null, 20) } returns Result.success(CursorPage(listOf(first), true, "B", 2))
        coEvery { getPracticeRecords("B", 20) } coAnswers { delayed.await() }
        val vm = PracticeRecordsViewModel(getPracticeRecords)
        vm.loadNextPage()
        advanceUntilIdle()
        vm.loadNextPage()
        vm.loadNextPage()
        advanceUntilIdle()
        vm.loadNextPage()
        assertTrue(vm.uiState.value.isLoadingMore)
        delayed.complete(Result.failure(IllegalArgumentException()))
        advanceUntilIdle()
        coVerify(exactly = 1) { getPracticeRecords("B", 20) }
        assertEquals(listOf(first), vm.uiState.value.records)
        assertEquals(false, vm.uiState.value.nextPageError.isNullOrBlank())
        assertEquals(false, vm.uiState.value.isLoadingMore)
        val second = first.copy(practiceId = 2)
        coEvery { getPracticeRecords("B", 20) } returns Result.success(CursorPage(listOf(second), true, "B", null))
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(listOf(first, second), vm.uiState.value.records)
        assertEquals(null, vm.uiState.value.nextPageError)
        assertEquals(2L, vm.uiState.value.totalCount)
        vm.loadNextPage()
        advanceUntilIdle()
        coVerify(exactly = 2) { getPracticeRecords("B", 20) }
        coEvery { getPracticeRecords(null, 20) } returns Result.success(CursorPage(listOf(second), true, null, 1))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf(second), vm.uiState.value.records)
        assertEquals(false, vm.uiState.value.hasNextPage)
    }

}
