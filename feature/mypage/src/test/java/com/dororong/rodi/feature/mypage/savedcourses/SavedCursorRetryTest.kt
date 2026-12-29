package com.dororong.rodi.feature.mypage.savedcourses

import com.dororong.rodi.core.domain.model.place.CursorPage
import com.dororong.rodi.core.domain.model.place.PlaceSummary
import com.dororong.rodi.core.domain.model.place.PlaceType
import com.dororong.rodi.core.domain.usecase.place.GetSavedPlacesUseCase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SavedCursorRetryTest {
    private fun place(key: Long, hidden: Boolean = false) = mockk<PlaceSummary> {
        every { id } returns key
        every { type } returns PlaceType.COURSE
        every { isDeleted } returns hidden
    }

    @Test
    fun `숨김 페이지가 두 커서를 순환하면 기존 목록을 보존하고 원래 커서부터 재시도한다`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runTest(dispatcher) {
                val load = mockk<GetSavedPlacesUseCase>()
                val calls = mutableListOf<String?>()
                val first = place(1)
                val hidden = place(2, true)
                val last = place(3)
                coEvery { load(any(), 20) } coAnswers {
                    calls += firstArg<String?>()
                    Result.success(when (calls.size) {
                        1 -> CursorPage(listOf(first), true, "A", 3)
                        2 -> CursorPage(listOf(hidden), true, "B", 3)
                        3 -> CursorPage(emptyList(), true, "A", 3)
                        else -> CursorPage(listOf(last), false, null, 3)
                    })
                }
                val vm = SavedCoursesViewModel(load)
                advanceUntilIdle()
                vm.loadNextPage()
                advanceUntilIdle()
                assertEquals(listOf(null, "A", "B"), calls)
                assertEquals(listOf(1L), vm.uiState.value.places.map { it.id })
                assertNotNull(vm.uiState.value.nextPageError)
                assertFalse(vm.uiState.value.isNextPageLoading)
                vm.retry()
                advanceUntilIdle()
                assertEquals(listOf(null, "A", "B", "A"), calls)
                assertEquals(listOf(1L, 3L), vm.uiState.value.places.map { it.id })
                assertNull(vm.uiState.value.nextPageError)
                assertFalse(vm.uiState.value.hasNext)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
