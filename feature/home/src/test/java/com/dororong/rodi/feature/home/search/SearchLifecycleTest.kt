package com.dororong.rodi.feature.home.search
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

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
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.search.*
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class SearchLifecycleTest {
    @get:Rule val ui = createComposeRule()
    private val state = MutableStateFlow(SearchUiState())
    private val vm by lazy {
        mockk<SearchViewModel>(relaxUnitFun = true) {
            every { uiState } returns state
            every { effect } returns emptyFlow()
        }
    }
    private val origin = GeoPoint(37.4, 127.0)
    private fun show() {
        ui.setContent { RodiTheme { SearchScreen(origin, {}, {}, { _, _ -> }, vm) } }
    }
    private fun text(s: String) = ui.onNodeWithText(s)

    @Test
    fun `최근 검색어 개별 삭제는 대상만 잠그고 전체 삭제 중에는 모든 삭제를 잠근다`() {
        show()
        text("최근 검색 내역이 없습니다").assertDoesNotExist()
        state.value = SearchUiState(isRecentSearchesLoading = false)
        text("최근 검색 내역이 없습니다").assertIsDisplayed()
        state.value = state.value.copy(recentSearches = listOf(
            RecentSearch(1, "중구", SearchTargetType.REGION),
            RecentSearch(7, "역", SearchTargetType.PLACE, 4L),
        ), deletingRecentSearchIds = setOf(1))
        val buttons = ui.onAllNodesWithContentDescription("최근 검색어 삭제")
        buttons[0].assertIsNotEnabled()
        buttons[1].performClick()
        text("전체삭제").performClick()
        state.value = state.value.copy(isDeletingAllRecentSearches = true)
        buttons[1].assertIsNotEnabled()
        text("전체삭제").assertIsNotEnabled()
        verify(exactly = 1) { vm.onIntent(SearchIntent.DeleteRecentSearchClicked(7)) }
        verify(exactly = 1) { vm.onIntent(SearchIntent.DeleteAllRecentSearchesClicked) }
        verify(exactly = 1) { vm.initialize(origin) }
    }

    @Test
    fun `검색 실패 후 재시도와 지역과 장소 선택을 구분하고 이전 검색 결과를 지운다`() {
        show()
        ui.onNodeWithContentDescription("지역 또는 장소 검색어 입력").performTextInput("중구")
        ui.waitForIdle()
        verify { vm.onIntent(SearchIntent.QueryChanged("중구")) }
        state.value = SearchUiState(query = "중구", resultState = SearchResultState.Loading)
        text("다시 시도").assertDoesNotExist()
        state.value = state.value.copy(resultState = SearchResultState.Error)
        text("다시 시도").performClick()
        val region = RegionOfficeLocation("중구", "서울 중구", origin, 9)
        val place = PlaceSuggestion(8L, "공원", "서울 중구")
        state.value = state.value.copy(resultState = SearchResultState.Content,
            regionSuggestions = listOf(region), places = listOf(place))
        text("서울 중구").performClick()
        text("공원").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(SearchIntent.RetryClicked) }
        verify(exactly = 1) { vm.onIntent(SearchIntent.RegionSuggestionClicked(region)) }
        verify(exactly = 1) { vm.onIntent(SearchIntent.PlaceSuggestionClicked(place)) }
        state.value = state.value.copy(resultState = SearchResultState.RegionEmpty)
        text("공원").assertDoesNotExist()
        text("추천할 수 있는 연습 코스를 찾지 못했어요.").assertExists()
        state.value = state.value.copy(query = "  구  ", resultState = SearchResultState.Empty)
        text("‘구’검색 결과가 없어요.").assertExists()
    }

    @Test
    fun `검색 기준을 바꾸면 새 원점으로 초기화하고 이전 화면의 응답이나 뒤로가기를 전달하지 않는다`() {
        val first = Channel<SearchEffect>(Channel.UNLIMITED)
        val second = Channel<SearchEffect>(Channel.UNLIMITED)
        val previous = vm
        every { previous.effect } returns first.receiveAsFlow()
        val replacement = mockk<SearchViewModel>(relaxUnitFun = true) {
            every { uiState } returns state
            every { effect } returns second.receiveAsFlow()
        }
        val downtown = GeoPoint(37.54, 127.03)
        val point = mutableStateOf(origin)
        val results = mutableListOf<String>()
        val recent = RecentSearch(7, "역", SearchTargetType.PLACE, 4L)
        state.value = SearchUiState(isRecentSearchesLoading = false, recentSearches = listOf(recent))
        ui.setContent { RodiTheme {
            val at = point.value
            SearchScreen(at, { results.add("back-" + at.lat) },
                { results.add("place-" + it) }, { region, _ -> results.add(region.regionKey) },
                if (at == origin) vm else replacement)
        } }
        text("역").performClick()
        verify(exactly = 1) { vm.onIntent(SearchIntent.RecentSearchClicked(recent)) }
        point.value = downtown
        ui.waitForIdle()
        text("역").performClick()
        verify(exactly = 1) { replacement.onIntent(SearchIntent.RecentSearchClicked(recent)) }
        verify(exactly = 1) { replacement.initialize(downtown) }
        ui.runOnIdle {
            first.trySend(SearchEffect.NavigatePlace(32)).getOrThrow()
            second.trySend(SearchEffect.NavigatePlace(33)).getOrThrow()
        }
        ui.onNodeWithContentDescription("뒤로가기").performClick()
        ui.runOnIdle { assertEquals(listOf("place-33", "back-37.54"), results) }
    }

    @Test
    fun `키보드 검색은 한 번만 실행하고 다음 페이지를 읽을 때도 기존 장소 선택을 보존한다`() {
        val place = PlaceSuggestion(4, "산책길", "서울 중구")
        state.value = SearchUiState(query = "산책", resultState = SearchResultState.Content, places = listOf(place))
        show()
        ui.onNodeWithContentDescription("지역 또는 장소 검색어 입력").performImeAction()
        verify(exactly = 1) { vm.onIntent(SearchIntent.ImeSearchSubmitted) }
        state.value = state.value.copy(isNextPageLoading = true)
        text("산책길").performClick()
        verify(exactly = 1) { vm.onIntent(SearchIntent.PlaceSuggestionClicked(place)) }
        state.value = state.value.copy(isNextPageLoading = false, places = listOf(place, PlaceSuggestion(8,"산책로","서울")))
        text("산책로").assertIsDisplayed()
        text("산책길").assertIsDisplayed()
    }

}
