package com.dororong.rodi.feature.course.registration

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dororong.rodi.core.ui.theme.RodiTheme
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.feature.course.registration.content.CourseRegistrationSearchContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w320dp-h640dp")
class PlaceSearchTransitionsTest {
    @get:Rule val ui = createComposeRule()
    private val area = CourseLocationSuggestion("area", "중구", " 중구 ", GeoPoint(37.5, 127.0), CourseLocationKind.REGION)
    private val station = area.copy(id = "bus", title = "정류장", address = "", kind = CourseLocationKind.PLACE)
    private val keyword = mutableStateOf("")
    private val recent = mutableStateOf(false)
    private val loading = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val results = mutableStateOf(CourseLocationSearchResult())
    private val events = mutableListOf<String>()
    private fun show() = ui.setContent {
        RodiTheme {
            CourseRegistrationSearchContent(
                keyword.value, loading.value, recent.value, results.value, error.value,
                onBack = { events.add("back") }, onKeywordChanged = { keyword.value = it },
                onSubmit = { events.add("submit") }, onSelect = { events.add("select:$it") },
                onDeleteRecent = { events.add("drop:$it") }, onDeleteAll = { events.add("all") },
                onRetry = { events.add("retry") },
            )
        }
    }

    @Test
    fun `최근 검색 로딩 중에는 삭제할 수 없고 한 건 삭제는 해당 장소를 선택하지 않는다`() {
        results.value = CourseLocationSearchResult(recent = listOf(area, station))
        recent.value = true
        show()
        ui.onNodeWithText("전체삭제").assertDoesNotExist()
        ui.onNodeWithContentDescription("최근 검색어 삭제").assertDoesNotExist()
        recent.value = false
        ui.onAllNodesWithContentDescription("최근 검색어 삭제")[1].performClick()
        ui.onNodeWithContentDescription("최근 검색어 전체 삭제").performClick()
        results.value = CourseLocationSearchResult()
        ui.onNodeWithText("최근 검색 내역이 없습니다").assertIsDisplayed()
        ui.onNodeWithText("전체삭제").assertDoesNotExist()
        assertEquals(listOf("drop:bus", "all"), events)
    }

    @Test
    fun `통신 오류 후 재시도하는 동안 오래된 결과는 선택할 수 없으며 결과 없음과 오류를 구분한다`() {
        keyword.value = "학교"
        results.value = CourseLocationSearchResult(regions = listOf(area))
        error.value = "지연 발생"
        show()
        ui.onNodeWithContentDescription("중구").assertDoesNotExist()
        ui.onNodeWithText("다시 시도").performClick()
        loading.value = true
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
        ui.onNodeWithContentDescription("중구").assertDoesNotExist()
        ui.runOnIdle {
            error.value = null
            loading.value = false
            results.value = CourseLocationSearchResult()
        }
        ui.onNodeWithText("‘학교’ 검색 결과가 없어요.").assertIsDisplayed()
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun `지역과 장소가 섞여도 주소를 두 번 읽지 않고 각 행의 식별자를 보낸다`() {
        keyword.value = "중"
        results.value = CourseLocationSearchResult(regions = listOf(area), places = listOf(station))
        show()
        ui.onNodeWithContentDescription("중구").performClick()
        ui.onNodeWithContentDescription("정류장").performClick()
        ui.onNodeWithContentDescription("최근 검색어 삭제").assertDoesNotExist()
        results.value = CourseLocationSearchResult(regions = listOf(area))
        ui.onNodeWithContentDescription("정류장").assertDoesNotExist()
        ui.onNodeWithContentDescription("중구").assertIsDisplayed()
        assertEquals(listOf("select:area", "select:bus"), events)
    }
}
