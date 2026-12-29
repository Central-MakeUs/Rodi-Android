package com.dororong.rodi.feature.settings.blocked


import com.dororong.rodi.core.domain.usecase.member.UnblockMemberUseCase
import com.dororong.rodi.core.domain.usecase.member.GetBlockedMembersUseCase
import com.dororong.rodi.core.domain.model.place.CursorPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
class BlockedListRetryTest {
    private val dispatcher = StandardTestDispatcher()
    private val unblock = mockk<UnblockMemberUseCase>()
    private val getBlocked = mockk<GetBlockedMembersUseCase>()
    private val member = BlockedMember(1, "차단된 사용자", java.time.Instant.EPOCH)

    @BeforeEach fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterEach fun tearDown() = Dispatchers.resetMain()


    @Test
    fun `첫 조회 실패와 다음 화면 실패는 따로 복구하고 중복 페이지를 요청하지 않는다`() = runTest(dispatcher) {
        val waitForNext = CompletableDeferred<Result<CursorPage<BlockedMember>>>()
        coEvery { getBlocked(null, 20) } returns Result.failure(IllegalStateException())
        val vm = BlockedMembersViewModel(unblock, getBlocked)
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.initialError.isNullOrBlank())
        vm.loadNextPage()
        coEvery { getBlocked(null, 20) } returns Result.success(CursorPage(listOf(member), true, "B", 2))
        vm.loadInitial()
        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.initialError)
        coEvery { getBlocked("B", 20) } coAnswers { waitForNext.await() }
        vm.loadNextPage()
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(true, vm.uiState.value.isLoadingMore)
        vm.loadNextPage()
        waitForNext.complete(Result.failure(IllegalStateException()))
        advanceUntilIdle()
        assertEquals(listOf(member), vm.uiState.value.members)
        assertEquals(false, vm.uiState.value.nextPageError.isNullOrBlank())
        assertEquals(false, vm.uiState.value.isLoadingMore)
        coVerify(exactly = 1) { getBlocked("B", 20) }
        val other = member.copy(memberId = 2)
        coEvery { getBlocked("B", 20) } returns Result.success(CursorPage(listOf(member, other), false, "C", 2))
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(listOf(member, other), vm.uiState.value.members)
        assertEquals(null, vm.uiState.value.nextPageError)
        vm.loadNextPage()
        advanceUntilIdle()
        coVerify(exactly = 0) { getBlocked("C", 20) }
        coVerify(exactly = 2) { getBlocked("B", 20) }
    }

}
