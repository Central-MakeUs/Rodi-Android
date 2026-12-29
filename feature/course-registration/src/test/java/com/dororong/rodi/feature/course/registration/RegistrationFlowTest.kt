package com.dororong.rodi.feature.course.registration

import com.dororong.rodi.feature.course.registration.content.CourseRegistrationTutorialContent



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
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.feature.course.registration.content.CourseRegistrationMapContent
import com.dororong.rodi.feature.course.registration.content.CourseRegistrationFormContent
import com.dororong.rodi.feature.course.registration.CourseRegistrationIntent as Event
import com.dororong.rodi.feature.course.registration.CourseWaypointRole as Role

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class RegistrationFlowTest {
    @get:Rule val ui = createComposeRule()
    private val events = mutableListOf<Event>()
    private val start = RegistrationWaypoint(RegistrationWaypointType.START, "공원", "", lat = 37.5, lng = 127.0)
    private val end = RegistrationWaypoint(RegistrationWaypointType.DESTINATION, "시장", "시장로", lat = 37.6, lng = 127.1)
    private val via = RegistrationWaypoint(RegistrationWaypointType.VIA, "학교", "학교로", lat = 37.55, lng = 127.05)
    private val point = GeoPoint(37.5, 127.0)
    private val next = GeoPoint(37.5, 127.1)
    private var backs = 0
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)
    private fun expect(vararg expected: Event) = ui.runOnIdle {
        assertEquals(expected.toList(), events.toList())
        events.clear()
    }

    private data class MapState(
        val points: List<RegistrationWaypoint> = emptyList(),
        val role: Role = Role.Start,
        val center: GeoPoint? = null,
        val pending: Boolean = false,
        val edit: Int? = null,
        val temporary: GeoPoint? = null,
        val search: Boolean = false,
        val loading: Boolean = false,
        val ready: Boolean = false,
        val keyword: String = "",
        val suggestions: CourseLocationSearchResult = CourseLocationSearchResult(),
        val searchBusy: Boolean = false,
        val searchError: String? = null,
        val locating: Boolean = false,
        val formLoading: Boolean = false,
        val initial: InitialLocationState = InitialLocationState.NotRequested,
        val state: CourseMapLoadState = CourseMapLoadState.Ready,
    )
    private val map = mutableStateOf(MapState())
    private fun showMap() {
        ui.setContent {
            // 지도 SDK의 네이티브 뷰만 미리보기로 교체하고 선택·편집 패널은 실제 구현을 쓴다.
            CompositionLocalProvider(LocalInspectionMode provides true) {
                RodiTheme {
                    val s = map.value
                    CourseRegistrationMapContent(
                        mapLoadState = s.state, mapRetryToken = 0, mapCenter = s.center,
                        mapCenterGeneration = 0L, waypoints = s.points, route = null,
                        isRouteLoading = s.loading, selectedWaypointRole = s.role, editingWaypointIndex = s.edit,
                        temporaryPin = s.temporary, isSearchVisible = s.search, searchKeyword = s.keyword,
                        searchLoading = s.searchBusy, searchResult = s.suggestions, searchError = s.searchError,
                        isMapPointLoading = s.locating, isFormLoading = s.formLoading, initialLocationState = s.initial,
                        canFinish = s.ready, onIntent = { events.add(it) }, onBack = { backs++ },
                        maxVias = 1, isPendingAddressLoading = s.pending,
                        pendingSuggestion = s.center?.let {
                            CourseLocationSuggestion("test", "회관", "회관로", it, CourseLocationKind.PLACE)
                        },
                    )
                }
            }
        }
    }

    @Test
    fun `주소 확인 전과 출발지와 같은 좌표에서는 도착지를 확정할 수 없다`() {
        showMap()
        text("출발지 선택").assertIsNotEnabled()
        text("완료").assertIsNotEnabled()
        desc("경유지 추가/선택").assertIsNotEnabled()
        map.value = MapState(center = point)
        text("출발지 선택").assertIsEnabled().performClick()
        expect(Event.MapPointSelected(point))
        map.value = MapState(listOf(start), Role.Destination, point)
        text("도착지 선택").assertIsNotEnabled()
        map.value = map.value.copy(center = next, pending = true)
        text("도착지 선택").assertIsNotEnabled()
        text("위치를 확인하고 있어요").assertExists()
        map.value = map.value.copy(pending = false)
        text("도착지 선택").assertIsEnabled().performClick()
        expect(Event.MapPointSelected(next))
    }

    @Test
    fun `경유지 추가 한도와 경로 계산 중 보호를 지키고 삭제는 원본 인덱스를 전달한다`() {
        map.value = MapState(listOf(start, end), Role.Destination, next, loading = true)
        showMap()
        text("경유지 추가").assertIsNotEnabled()
        map.value = map.value.copy(loading = false)
        text("경유지 추가").performClick()
        expect(Event.WaypointRoleSelected(Role.Via))
        map.value = map.value.copy(role = Role.Via)
        text("경유지 선택").performClick()
        desc("경유지 삭제").performClick()
        expect(Event.MapPointSelected(next), Event.WaypointRoleSelected(Role.Destination))
        map.value = MapState(listOf(start, via, end), Role.Destination, next, ready = true)
        text("경유지 추가").assertIsNotEnabled()
        desc("경유지 추가/선택").assertIsNotEnabled()
        desc("경유지 삭제").performClick()
        text("완료").performClick()
        expect(Event.WaypointRemoved(1), Event.ContinueToFormClicked)
    }

    @Test
    fun `검색을 열기 전에 출발지와 도착지와 경유지 역할을 확정하고 검색만 닫는다`() {
        showMap()
        desc("도착지 입력 선택").performClick()
        expect(Event.WaypointRoleSelected(Role.Destination), Event.SearchVisibilityChanged(true))
        desc("출발지 입력 선택").performClick()
        expect(Event.WaypointRoleSelected(Role.Start), Event.SearchVisibilityChanged(true))
        map.value = MapState(listOf(start, via, end))
        desc("경유지 1 학교 선택").performClick()
        expect(Event.WaypointRoleSelected(Role.Via), Event.SearchVisibilityChanged(true))
        map.value = map.value.copy(search = true)
        desc("검색 닫기").performClick()
        expect(Event.SearchVisibilityChanged(false))
        assertEquals(0, backs)
    }

    @Test
    fun `핀 수정은 원래 좌표로 완료할 수 없고 변경한 핀만 초기화하거나 확정한다`() {
        map.value = MapState(listOf(start, end), edit = 0, center = next, temporary = point)
        showMap()
        text("핀 수정하기").assertExists()
        text("완료").assertIsNotEnabled()
        desc("핀 수정 위치 검색").performClick()
        text("출발지 선택").performClick()
        expect(Event.SearchVisibilityChanged(true), Event.MapPointSelected(next))
        map.value = map.value.copy(temporary = next)
        text("다시하기").performClick()
        text("완료").performClick()
        expect(Event.PinEditReset, Event.PinEditCommitted)
    }

    @Test
    fun `지도 로드 실패를 재시도하고 화면을 나갈 수 있다`() {
        map.value = MapState(state = CourseMapLoadState.Error)
        showMap()
        text("다시 시도").performClick()
        expect(Event.RetryClicked)
        map.value = MapState()
        desc("코스 등록 나가기").performClick()
        ui.runOnIdle { assertEquals(1, backs) }
    }

    private val form = CourseRegistrationForm(
        3, CourseRegistrationSections("기본", "분류", "연습", "주의", "소개"), 1, "한 개만",
        listOf(CoursePracticeCategory("park", "주차", 1, listOf(CoursePracticeType("side", "평행", 1)))),
        CourseInputSpec(false, maxLength = 4, placeholder = "주의사항"),
        CourseInputSpec(true, minLength = 10, maxLength = 15, placeholder = "코스설명"),
    )
    private val category = mutableStateOf<String?>(null)
    private val saving = mutableStateOf(false)
    private val valid = mutableStateOf(false)
    private val load = mutableStateOf(CourseRegistrationFormLoadState.Ready)
    private fun showForm() {
        ui.setContent {
            RodiTheme {
                CourseRegistrationFormContent(
                    loadState = load.value, form = form, waypoints = listOf(start, end), route = null,
                    selectedCategoryCode = category.value, selectedPracticeTypeCodes = emptyList(),
                    caution = "", description = if (valid.value) "공원에서 시장까지 운전" else "",
                    isSubmitting = saving.value, showValidationErrors = true, canSubmit = valid.value,
                    error = null, onIntent = { events.add(it) }, onBack = { backs++ },
                )
            }
        }
    }

    @Test
    fun `필수항목 미입력과 전송 중에는 완료가 잠기고 유효한 입력만 제출한다`() {
        showForm()
        text("완료").assertIsNotEnabled()
        text("주차").performScrollTo().performClick()
        expect(Event.CategorySelected("park"))
        category.value = "park"
        text("평행").performScrollTo().performClick()
        expect(Event.PracticeTypeToggled("side"))
        desc("주의").performScrollTo().performTextInput("사거리주의")
        expect(Event.CautionChanged("사거리주"))
        text("최소 10자 이상 입력해주세요").performScrollTo().assertIsDisplayed()
        valid.value = true
        text("완료").assertIsEnabled().performClick()
        expect(Event.SubmitClicked)
        saving.value = true
        text("완료").assertIsNotEnabled()
        expect()
    }

    @Test
    fun `양식 로드 실패 시 재시도하고 로딩 중에는 제출을 숨긴다`() {
        load.value = CourseRegistrationFormLoadState.Error
        showForm()
        text("다시 시도").performClick()
        expect(Event.RetryClicked)
        load.value = CourseRegistrationFormLoadState.Loading
        text("완료").assertDoesNotExist()
        desc("지도 선택으로 돌아가기").performClick()
        ui.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `모든 경유지와 스냅 좌표가 일치하는 실제 주행 경로만 지도 완료와 등록을 허용한다`() {
        val stops = listOf(start.copy(address = "공원로"), via, end)
        val line = stops.map { GeoPoint(it.lat, it.lng) }
        val route = RouteResult(points = line, isRealRoute = true, totalDistanceMeters = 1000, snappedPoints = line)
        val state = CourseRegistrationUiState(mapLoadState = CourseMapLoadState.Ready,
            waypoints = stops, route = route, registrationForm = form,
            selectedPracticeTypeCodes = listOf("side"), description = "12345 67890")
        assertEquals(true, state.canFinishMap)
        assertEquals(true, state.canSubmit)
        val withoutStart = stops.map { if (it == stops.first()) via else it }
        for ((index, invalid) in listOf(
            state.copy(route = null), state.copy(route = route.copy(isRealRoute = false)),
            state.copy(route = route.copy(totalDistanceMeters = 0)), state.copy(waypoints = listOf(end)),
            state.copy(waypoints = withoutStart), state.copy(waypoints = stops.dropLast(1)),
            state.copy(route = route.copy(snappedPoints = line.dropLast(1))), state.copy(waypoints = listOf(start, via, end)),
            state.copy(waypoints = listOf(stops.first(), via.copy(name = " "), end)),
        ).withIndex()) {
            assertEquals("지도 조건 $index", false, invalid.canFinishMap)
            assertEquals("제출 조건 $index", false, invalid.canSubmit)
        }
        for (busy in listOf(state.copy(isRouteLoading = true), state.copy(isMapPointLoading = true),
            state.copy(isSearchVisible = true), state.copy(editingWaypointIndex = 0),
            state.copy(mapLoadState = CourseMapLoadState.Error))) {
            assertEquals(false, busy.canFinishMap)
        }
        val expanded = form.copy(categories = form.categories.map {
            it.copy(practiceTypes = it.practiceTypes + CoursePracticeType("reverse", "후진", 2))
        })
        for (invalid in listOf(state.copy(selectedPracticeTypeCodes = listOf("side", "side")),
            state.copy(registrationForm = expanded, selectedPracticeTypeCodes = listOf("side","reverse")),
            state.copy(selectedPracticeTypeCodes = listOf("removed")), state.copy(caution = "12345"),
            state.copy(description = "12345 6789  "), state.copy(registrationForm = null), state.copy(isSubmitting = true))) {
            assertEquals(false, invalid.canSubmit)
        }
        assertEquals(true, state.copy(caution = "1234", description = "123456789🚙").canSubmit)
        assertEquals(false, state.copy(description = "12345678🚙").canSubmit)
    }


    @Test
    fun `검색 제안의 삭제와 선택을 구분하고 실패 후 재시도는 새 검색을 한 번만 요청한다`() {
        val hall = CourseLocationSuggestion("h", "회관", "회관로", point, CourseLocationKind.PLACE)
        map.value = MapState(search = true, suggestions = CourseLocationSearchResult(recent = listOf(hall)))
        showMap()
        desc("최근 검색어 삭제").performClick()
        desc("최근 검색어 전체 삭제").performClick()
        expect(Event.RecentSearchDeleteClicked("h"), Event.DeleteAllRecentSearchesClicked)
        ui.onNode(hasSetTextAction()).performTextInput("회관")
        expect(Event.SearchKeywordChanged("회관"))
        map.value = map.value.copy(keyword = "회관")
        ui.onNode(hasSetTextAction()).performImeAction()
        expect(Event.SearchSubmitted)
        map.value = map.value.copy(searchError = "응답 없음")
        text("다시 시도").performClick()
        expect(Event.SearchSubmitted)
        map.value = map.value.copy(searchBusy = true)
        text("다시 시도").assertDoesNotExist()
        map.value = map.value.copy(searchBusy = false, searchError = null,
            suggestions = CourseLocationSearchResult(places = listOf(hall)))
        desc("회관, 회관로").performClick()
        expect(Event.SearchSuggestionSelected("h"))
    }

    @Test
    fun `편집 위치나 주소가 갱신되면 이전 지점 선택과 중복 완료를 막는다`() {
        map.value = MapState(listOf(start, via, end), edit = 1, center = next, locating = true)
        showMap()
        text("경유지 선택").assertIsNotEnabled()
        text("완료").assertIsNotEnabled()
        map.value = map.value.copy(locating = false, pending = true)
        text("경유지 선택").assertIsNotEnabled()
        map.value = map.value.copy(pending = false)
        text("경유지 선택").performClick()
        expect(Event.MapPointSelected(next))
        map.value = map.value.copy(edit = 2, center = point)
        text("경유지 선택").assertDoesNotExist()
        text("도착지 선택").performClick()
        expect(Event.MapPointSelected(point))
        map.value = map.value.copy(temporary = point, locating = true)
        text("다시하기").assertIsNotEnabled()
        text("완료").assertIsNotEnabled()
        map.value = map.value.copy(formLoading = true, locating = false)
        text("완료").assertDoesNotExist()
        text("다시하기").assertDoesNotExist()
        expect()
    }

    @Test
    fun `위치 없이 지도를 열면 선택을 막고 좌표가 있어도 시작과 도착의 경도가 같다는 이유만으로 막지 않는다`() {
        map.value = MapState(initial = InitialLocationState.Unavailable)
        showMap()
        text("출발지 선택").assertIsNotEnabled()
        val north = GeoPoint(point.lat + 0.001, point.lng)
        map.value = MapState(listOf(start), Role.Destination, north)
        text("도착지 선택").assertIsEnabled().performClick()
        expect(Event.MapPointSelected(north))
    }


    @Test
    fun `설명 마지막 장에서 실패 복구 후에만 완료를 허용하고 처리 중에는 중복 완료를 숨긴다`() {
        val step = mutableStateOf(2)
        val error = mutableStateOf(true)
        val busy = mutableStateOf(false)
        val actions = mutableListOf<String>()
        ui.setContent { RodiTheme {
            val p = step.value
            CourseRegistrationTutorialContent(p, busy.value, { step.value = it },
                { actions.add("back-" + p) }, { actions.add("done-" + p) },
                isError = error.value, onRetry = { actions.add("retry-" + p) })
        } }
        desc("튜토리얼 완료").assertDoesNotExist()
        text("다시 시도").performClick()
        error.value = false
        desc("튜토리얼 완료").performClick()
        busy.value = true
        desc("튜토리얼 완료").assertDoesNotExist()
        busy.value = false
        step.value = 1
        ui.mainClock.advanceTimeBy(1500)
        desc("튜토리얼 완료").assertDoesNotExist()
        desc("이전").performClick()
        ui.runOnIdle { assertEquals(listOf("retry-2","done-2","back-1"), actions) }
    }


    @Test
    fun `재시도 후 다른 초안을 열면 새 주소가 확인되기 전에는 이전 지점을 제출할 수 없다`() {
        val owner = mutableStateOf(1)
        val requests = mutableListOf<Pair<Int, Event>>()
        val closed = mutableListOf<Int>()
        val address = mutableStateOf<CourseLocationSuggestion?>(null)
        val route = mutableStateOf<RouteResult?>(null)
        map.value = MapState(state = CourseMapLoadState.Error)
        ui.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                RodiTheme {
                    val draft = owner.value
                    val s = map.value
                    CourseRegistrationMapContent(
                        mapLoadState = s.state, mapRetryToken = draft - 1, mapCenter = s.center,
                        mapCenterGeneration = draft.toLong(), mapCenterKeepsZoom = draft > 1,
                        waypoints = s.points, route = route.value, isRouteLoading = s.loading,
                        selectedWaypointRole = s.role, editingWaypointIndex = s.edit, temporaryPin = s.temporary,
                        isSearchVisible = s.search, searchKeyword = s.keyword, searchLoading = s.searchBusy,
                        recentSearchLoading = s.search && s.keyword.isEmpty(), searchResult = s.suggestions,
                        searchError = s.searchError, isMapPointLoading = s.locating, isFormLoading = s.formLoading,
                        initialLocationState = s.initial, canFinish = s.ready,
                        onIntent = { requests.add(draft to it) }, onBack = { closed.add(draft) },
                        maxVias = if (draft == 1) 4 else 1,
                        isPendingAddressLoading = s.pending, pendingSuggestion = address.value,
                    )
                }
            }
        }
        text("다시 시도").performClick()
        map.value = MapState(center = point)
        address.value = CourseLocationSuggestion("a", "공원", "산책로", point, CourseLocationKind.PLACE)
        text("출발지 선택").performClick()
        ui.runOnIdle {
            owner.value = 2
            map.value = MapState(points = listOf(start), role = Role.Destination, center = next)
            address.value = null
        }
        text("출발지 선택").assertDoesNotExist()
        text("도착지 선택").assertIsNotEnabled()
        address.value = CourseLocationSuggestion("b", "역", "역로", next, CourseLocationKind.PLACE)
        text("도착지 선택").performClick()
        ui.runOnIdle {
            val terminal = end.copy(lat = next.lat, lng = next.lng)
            map.value = map.value.copy(points = listOf(start, terminal), ready = true)
            route.value = RouteResult(listOf(point, next), true, 9000, listOf(point, next))
        }
        text("완료").performClick()
        desc("코스 등록 나가기").performClick()
        ui.runOnIdle {
            assertEquals(listOf(1 to Event.RetryClicked, 1 to Event.MapPointSelected(point),
                2 to Event.MapPointSelected(next), 2 to Event.ContinueToFormClicked), requests)
            assertEquals(listOf(2), closed)
        }
    }

}
