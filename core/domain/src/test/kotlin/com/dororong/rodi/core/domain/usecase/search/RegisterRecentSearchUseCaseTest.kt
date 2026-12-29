package com.dororong.rodi.core.domain.usecase.search

import com.dororong.rodi.core.domain.model.search.RecentSearchRegistration
import com.dororong.rodi.core.domain.model.search.SearchTargetType
import com.dororong.rodi.core.domain.model.search.normalizeSearchKeyword
import com.dororong.rodi.core.domain.repository.RecentSearchRepository
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RegisterRecentSearchUseCaseTest {
    private val repository = mockk<RecentSearchRepository>(relaxed = true)
    private val register = RegisterRecentSearchUseCase(repository)
    private val other = SearchTargetType.entries.first { it != SearchTargetType.PLACE }

    @Test
    fun `검색어 앞뒤 공백을 지우고 저장한다`() = runTest {
        assertTrue(register(RecentSearchRegistration(SearchTargetType.PLACE, "  한강 ", 7)).isSuccess)
        coVerify(exactly = 1) { repository.registerRecentSearch(RecentSearchRegistration(SearchTargetType.PLACE, "한강", 7)) }
    }

    @Test
    fun `비었거나 100자를 넘는 검색어와 번호 없는 장소는 저장하지 않는다`() = runTest {
        assertEquals("검색어는 1~100자여야 합니다.", register(RecentSearchRegistration(other, "  ")).exceptionOrNull()?.message)
        assertEquals("검색어는 1~100자여야 합니다.", register(RecentSearchRegistration(other, "가".repeat(101))).exceptionOrNull()?.message)
        assertEquals(
            "장소 검색어에는 placeId가 필요합니다.",
            register(RecentSearchRegistration(SearchTargetType.PLACE, "한강")).exceptionOrNull()?.message,
        )
        coVerify(exactly = 0) { repository.registerRecentSearch(any()) }
    }

    @Test
    fun `100자 검색어와 번호 없는 일반 검색어는 저장한다`() = runTest {
        assertTrue(register(RecentSearchRegistration(other, "가".repeat(100))).isSuccess)
        coVerify(exactly = 1) { repository.registerRecentSearch(any()) }
    }

    @Test
    fun `장소를 찾을 때 쓰는 검색어는 공백을 뺀 1자부터 50자까지만 받는다`() {
        assertEquals("한강", " 한강 ".normalizeSearchKeyword())
        assertEquals(50, "가".repeat(50).normalizeSearchKeyword().length)
        listOf(" ", "가".repeat(51)).forEach { assertThrows(IllegalArgumentException::class.java) { it.normalizeSearchKeyword() } }
    }
}
