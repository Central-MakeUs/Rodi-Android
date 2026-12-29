package com.dororong.rodi.feature.course.registration


import com.dororong.rodi.core.domain.model.auth.AuthSession
import com.dororong.rodi.core.domain.model.course.CoursePoint
import com.dororong.rodi.core.domain.model.course.CourseDraft
import com.dororong.rodi.core.domain.model.course.CourseInputSpec
import com.dororong.rodi.core.domain.model.course.CourseLocationSearchResult
import com.dororong.rodi.core.domain.model.course.CourseLocationSuggestion
import com.dororong.rodi.core.domain.model.course.CourseLocationKind
import com.dororong.rodi.core.domain.model.course.CoursePracticeCategory
import com.dororong.rodi.core.domain.model.course.CoursePracticeType
import com.dororong.rodi.core.domain.model.course.CourseRegistrationForm
import com.dororong.rodi.core.domain.model.course.CourseRegistrationResult
import com.dororong.rodi.core.domain.model.course.CourseRegistrationSections
import com.dororong.rodi.core.domain.model.course.CourseApprovalStatus
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.course.RegistrationWaypointType
import com.dororong.rodi.core.domain.model.course.RegistrationWaypoint
import com.dororong.rodi.core.domain.model.course.RouteResult
import com.dororong.rodi.core.domain.repository.CourseDraftRepository
import com.dororong.rodi.core.domain.repository.CourseLocationRepository
import com.dororong.rodi.core.domain.repository.CourseRegistrationRepository
import com.dororong.rodi.core.domain.repository.CourseRegistrationRouteRepository
import com.dororong.rodi.core.domain.repository.MemberRepository
import com.dororong.rodi.core.domain.usecase.auth.GetAuthSessionUseCase
import com.dororong.rodi.core.domain.usecase.course.ClearCourseDraftUseCase
import com.dororong.rodi.core.domain.usecase.course.ClearCourseSearchHistoryUseCase
import com.dororong.rodi.core.domain.usecase.course.DeleteCourseSearchHistoryUseCase
import com.dororong.rodi.core.domain.usecase.course.GetCourseRegistrationFormUseCase
import com.dororong.rodi.core.domain.usecase.course.GetStrictCourseRouteUseCase
import com.dororong.rodi.core.domain.usecase.course.ObserveCourseDraftUseCase
import com.dororong.rodi.core.domain.usecase.course.ObserveCourseSearchHistoryUseCase
import com.dororong.rodi.core.domain.usecase.course.RegisterCourseUseCase
import com.dororong.rodi.core.domain.usecase.course.ResolveCourseLocationSelectionUseCase
import com.dororong.rodi.core.domain.usecase.course.ReverseGeocodeCourseLocationUseCase
import com.dororong.rodi.core.domain.usecase.course.SaveCourseDraftUseCase
import com.dororong.rodi.core.domain.usecase.course.SaveCourseSearchHistoryUseCase
import com.dororong.rodi.core.domain.usecase.course.SearchCourseLocationsUseCase
import com.dororong.rodi.core.domain.usecase.member.CompleteCourseTutorialUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CourseRegistrationViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val auth = mockk<GetAuthSessionUseCase>()
    private val member = mockk<MemberRepository>()
    private val draft = mockk<CourseDraftRepository>()
    private val location = mockk<CourseLocationRepository>()
    private val registration = mockk<CourseRegistrationRepository>()
    private val route = mockk<CourseRegistrationRouteRepository>()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { auth() } returns AuthSession(isLoggedIn = true, hasRecentKakaoLogin = true, isCourseTutorialCompleted = false)
        coEvery { member.completeCourseTutorial() } returns Unit
        every { draft.observe() } returns flowOf(null)
        every { location.observeRecent() } returns flowOf(emptyList())
        coEvery { registration.getRegistrationForm() } returns sampleForm()
        coEvery { draft.save(any()) } returns Unit
        coEvery { draft.clear() } returns Unit
        coEvery { location.saveRecent(any()) } returns Unit
        coEvery { location.resolveSelection(any()) } answers { arg(0) }
        coEvery { location.deleteRecent(any()) } returns Unit
        coEvery { location.clearRecent() } returns Unit
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `튜토리얼을 마치면 지도를 열고 등록 폼을 불러온다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()

        assertEquals(CourseRegistrationPage.Map, viewModel.uiState.value.page)
        assertTrue(viewModel.uiState.value.tutorialCompleted)
        assertEquals(CourseRegistrationFormLoadState.Ready, viewModel.uiState.value.formLoadState)
    }

    @Test
    fun `튜토리얼 완료 저장이 실패해도 사용자를 가두지 않고 지도로 넘어간다`() = runTest(dispatcher) {
        coEvery { member.completeCourseTutorial() } throws IllegalStateException("network")
        val viewModel = viewModel()
        advanceUntilIdle()
        val effects = mutableListOf<CourseRegistrationEffect>()
        val collector = launch { viewModel.effect.toList(effects) }

        viewModel.onIntent(CourseRegistrationIntent.TutorialPageChanged(2))
        coEvery { member.completeCourseTutorial() } throws IllegalStateException("network")
        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()

        // 완료 상태를 서버에 남기는 호출이 실패해도 튜토리얼에 가둬두지 않고 지도로 넘어간다 —
        // 다음에 다시 들어오면 서버가 여전히 미완료로 보고 있을 테니 그때 다시 시도된다.
        assertEquals(CourseRegistrationPage.Map, viewModel.uiState.value.page)
        assertEquals(CourseTutorialLoadState.Ready, viewModel.uiState.value.tutorialLoadState)
        assertEquals(emptyList<CourseRegistrationEffect>(), effects)
        collector.cancel()
    }

    @Test
    fun `폼에서 뒤로 가면 임시 저장을 유지한 채 지도로 돌아간다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapReady(true))
        coEvery { route.getStrictRoute(any(), any(), any()) } returns RouteResult(
            points = listOf(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0)),
            isRealRoute = true,
            totalDistanceMeters = 3200,
            snappedPoints = listOf(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0)),
        )
        stubReverseGeocode(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "서울 주소", null))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.6, 127.0), "도착", "서울 주소", null))
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.ContinueToFormClicked)
        assertEquals(CourseRegistrationPage.Form, viewModel.uiState.value.page)
        viewModel.onIntent(CourseRegistrationIntent.BackPressed)

        assertEquals(CourseRegistrationPage.Map, viewModel.uiState.value.page)
        assertNull(viewModel.uiState.value.dialog)
        assertEquals(
            listOf(RegistrationWaypointType.START, RegistrationWaypointType.DESTINATION),
            viewModel.uiState.value.waypoints.map(RegistrationWaypoint::type),
        )
    }

    @Test
    fun `서버의 maxWaypoints는 순차 지도 흐름의 경유지 수 제한이다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "주소", null))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.6, 127.0), "도착", "주소", null))
        repeat(5) { index ->
            viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Via))
            viewModel.onIntent(
                CourseRegistrationIntent.WaypointSelected(
                    point = GeoPoint(37.51 + index * 0.01, 126.91 + index * 0.01),
                    name = "경유$index",
                    address = "주소$index",
                    jibunAddress = null,
                ),
            )
        }

        assertEquals(4, viewModel.uiState.value.vias.size)
        assertEquals(6, viewModel.uiState.value.waypoints.size)
    }

    @Test
    fun `지점을 고르면 출발 경유 도착 순서를 지키고 직선 대체 경로는 거부한다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapReady(true))

        coEvery { route.getStrictRoute(any(), any(), any()) } returns RouteResult(
            points = listOf(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0)),
            isRealRoute = true,
            totalDistanceMeters = 3200,
            snappedPoints = listOf(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0)),
        )
        stubReverseGeocode(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "서울 주소", null))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.6, 127.0), "도착", "서울 주소", null))
        advanceUntilIdle()

        assertEquals(listOf(RegistrationWaypointType.START, RegistrationWaypointType.DESTINATION), viewModel.uiState.value.waypoints.map(RegistrationWaypoint::type))
        assertTrue(viewModel.uiState.value.canFinishMap)
    }

    @Test
    fun `확정 경로의 보정 좌표로 제출할 경유지 좌표를 바꾼다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapReady(true))
        val snappedStart = GeoPoint(37.5001, 126.9001)
        val snappedDestination = GeoPoint(37.6001, 127.0001)
        coEvery { route.getStrictRoute(any(), any(), any()) } returns RouteResult(
            points = listOf(snappedStart, snappedDestination),
            isRealRoute = true,
            totalDistanceMeters = 3200,
            snappedPoints = listOf(snappedStart, snappedDestination),
        )
        stubReverseGeocode(snappedStart, snappedDestination)

        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "서울 주소", null))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.6, 127.0), "도착", "서울 주소", null))
        advanceUntilIdle()

        assertEquals(snappedStart.lat, viewModel.uiState.value.waypoints.first().lat)
        assertEquals(snappedDestination.lng, viewModel.uiState.value.waypoints.last().lng)
    }

    @Test
    fun `검색은 300ms를 기다린 뒤 실행하고 결과를 고르면 경유지는 그대로 두고 지도만 옮긴다`() = runTest(dispatcher) {
        val suggestion = CourseLocationSuggestion("place-1", "강남역", "서울 강남구", GeoPoint(37.5, 127.0), CourseLocationKind.PLACE)
        coEvery { location.search("강남") } returns CourseLocationSearchResult(places = listOf(suggestion))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("강남"))
        advanceTimeBy(299)
        coVerify(exactly = 0) { location.search(any()) }
        advanceTimeBy(1)
        advanceUntilIdle()
        assertEquals(listOf(suggestion), viewModel.uiState.value.searchResult.places)

        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected("place-1"))
        advanceUntilIdle()
        assertEquals(suggestion.point, viewModel.uiState.value.mapCenter)
        assertTrue(viewModel.uiState.value.waypoints.isEmpty())
    }

    @Test
    fun `지역 검색 결과를 고르면 위치를 확정한 뒤 지도를 옮기고 기록을 저장한다`() = runTest(dispatcher) {
        val region = CourseLocationSuggestion(
            id = "region-1",
            title = "성북구",
            address = "서울 성북구",
            point = null,
            kind = CourseLocationKind.REGION,
        )
        val resolved = region.copy(point = GeoPoint(37.59, 127.02))
        coEvery { location.search("성북") } returns CourseLocationSearchResult(regions = listOf(region))
        coEvery { location.resolveSelection(region) } returns resolved
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("성북"))
        advanceTimeBy(300)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected(region.id))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSearchVisible)
        assertEquals(resolved.point, viewModel.uiState.value.mapCenter)
        coVerify(exactly = 1) { location.saveRecent(resolved) }
        assertTrue(viewModel.uiState.value.waypoints.isEmpty())
    }

    @Test
    fun `검색 결과 선택이 실패하면 검색과 지도 상태를 유지하고 기록을 저장하지 않는다`() = runTest(dispatcher) {
        val initialCenter = GeoPoint(37.5, 126.9)
        val suggestion = CourseLocationSuggestion(
            id = "place-unresolved",
            title = "장소",
            address = "서울",
            point = null,
            kind = CourseLocationKind.PLACE,
        )
        coEvery { location.search("장소") } returns CourseLocationSearchResult(places = listOf(suggestion))
        coEvery { location.resolveSelection(suggestion) } returns null
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapCenterChanged(initialCenter))
        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("장소"))
        advanceTimeBy(300)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected(suggestion.id))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSearchVisible)
        assertEquals(initialCenter, viewModel.uiState.value.mapCenter)
        coVerify(exactly = 0) { location.saveRecent(any()) }
    }

    @Test
    fun `이전 검색 결과 선택은 더 최근 선택을 덮어쓰지 않는다`() = runTest(dispatcher) {
        val first = CourseLocationSuggestion("first", "첫 장소", "서울", null, CourseLocationKind.PLACE)
        val second = CourseLocationSuggestion("second", "둘째 장소", "서울", null, CourseLocationKind.PLACE)
        val resolvedFirst = first.copy(point = GeoPoint(37.5, 126.9))
        val resolvedSecond = second.copy(point = GeoPoint(37.6, 127.0))
        val firstResolution = CompletableDeferred<CourseLocationSuggestion?>()
        coEvery { location.search("장소") } returns CourseLocationSearchResult(places = listOf(first, second))
        coEvery { location.resolveSelection(first) } coAnswers { firstResolution.await() }
        coEvery { location.resolveSelection(second) } returns resolvedSecond
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("장소"))
        advanceTimeBy(300)
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected(first.id))
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected(second.id))
        advanceUntilIdle()
        firstResolution.complete(resolvedFirst)
        advanceUntilIdle()

        assertEquals(resolvedSecond.point, viewModel.uiState.value.mapCenter)
        coVerify(exactly = 1) { location.saveRecent(resolvedSecond) }
        coVerify(exactly = 0) { location.saveRecent(resolvedFirst) }
    }

    @Test
    fun `검색을 닫으면 진행 중인 결과 확정을 무효로 한다`() = runTest(dispatcher) {
        val initialCenter = GeoPoint(37.5, 126.9)
        val suggestion = CourseLocationSuggestion("pending", "대기 장소", "서울", null, CourseLocationKind.PLACE)
        val resolved = suggestion.copy(point = GeoPoint(37.6, 127.0))
        val resolution = CompletableDeferred<CourseLocationSuggestion?>()
        coEvery { location.search("대기") } returns CourseLocationSearchResult(places = listOf(suggestion))
        coEvery { location.resolveSelection(suggestion) } coAnswers { resolution.await() }
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapCenterChanged(initialCenter))
        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("대기"))
        advanceTimeBy(300)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected(suggestion.id))
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchVisibilityChanged(false))
        resolution.complete(resolved)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSearchVisible)
        assertEquals(initialCenter, viewModel.uiState.value.mapCenter)
        coVerify(exactly = 0) { location.saveRecent(any()) }
    }

    @Test
    fun `지도를 누르면 주소를 찾고 선택한 경유지 역할로 확정한다`() = runTest(dispatcher) {
        val point = GeoPoint(37.51, 127.01)
        coEvery { location.reverseGeocode(point) } returns CourseLocationSuggestion(
            id = "map-point",
            title = "선택한 장소",
            address = "서울 강남구",
            point = point,
            kind = CourseLocationKind.PLACE,
        )
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.MapCenterChanged(point))
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapPointSelected(point))
        advanceUntilIdle()

        assertEquals(RegistrationWaypointType.START, viewModel.uiState.value.waypoints.single().type)
        assertEquals(point, GeoPoint(viewModel.uiState.value.waypoints.single().lat, viewModel.uiState.value.waypoints.single().lng))
        assertFalse(viewModel.uiState.value.isMapPointLoading)
        assertFalse(viewModel.uiState.value.isPendingAddressLoading)
    }

    @Test
    fun `핀 수정을 초기화하고 확정해도 원래 주소를 유지한다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "원래 주소", null))
        viewModel.onIntent(CourseRegistrationIntent.PinEditStarted(0))
        viewModel.onIntent(CourseRegistrationIntent.TemporaryPinMoved(GeoPoint(37.51, 126.91)))
        viewModel.onIntent(CourseRegistrationIntent.PinEditReset)
        viewModel.onIntent(CourseRegistrationIntent.PinEditCommitted)
        advanceUntilIdle()

        assertEquals(37.5, viewModel.uiState.value.waypoints.single().lat)
        assertEquals("원래 주소", viewModel.uiState.value.waypoints.single().address)
        coVerify { draft.save(match { it.waypoints.single().lat == 37.5 }) }
    }

    @Test
    fun `핀 수정 중 카메라가 움직여도 임시 핀을 고르지 않는다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        val original = GeoPoint(37.5, 126.9)
        val moved = GeoPoint(37.51, 126.91)
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(original, "출발", "원래 주소", null))
        viewModel.onIntent(CourseRegistrationIntent.PinEditStarted(0))
        viewModel.onIntent(CourseRegistrationIntent.MapCenterChanged(moved))

        assertEquals(moved, viewModel.uiState.value.mapCenter)
        assertNull(viewModel.uiState.value.temporaryPin)
        assertEquals(original.lat, viewModel.uiState.value.waypoints.single().lat)
        assertEquals(original.lng, viewModel.uiState.value.waypoints.single().lng)
    }

    @Test
    fun `현재 위치는 지도만 옮기고 경유지를 확정하지 않는다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        val point = GeoPoint(37.55, 126.98)

        viewModel.onIntent(CourseRegistrationIntent.CurrentLocationSelected(point))

        assertEquals(point, viewModel.uiState.value.mapCenter)
        assertTrue(viewModel.uiState.value.waypoints.isEmpty())
    }

    @Test
    fun `연습 유형 선택 수는 서버 폼 제한을 넘지 않는다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.PracticeTypeToggled("parking"))
        viewModel.onIntent(CourseRegistrationIntent.PracticeTypeToggled("turn"))
        viewModel.onIntent(CourseRegistrationIntent.PracticeTypeToggled("lane"))
        advanceUntilIdle()

        assertEquals(listOf("parking"), viewModel.uiState.value.selectedPracticeTypeCodes)
        assertFalse(viewModel.uiState.value.selectedPracticeTypeCodes.size > sampleForm().practiceTypeMaxSelect)
    }

    @Test
    fun `나가기를 확정하면 임시 저장을 지우고 다이얼로그를 닫는다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "주소", null))
        viewModel.onIntent(CourseRegistrationIntent.ExitRequested)
        viewModel.onIntent(CourseRegistrationIntent.ExitConfirmed)
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.value.dialog)
        coVerify { draft.clear() }
    }

    @Test
    fun `코스 등록은 임시 저장 삭제가 끝난 뒤에 성공을 보여준다`() = runTest(dispatcher) {
        val startPoint = GeoPoint(37.5, 126.9)
        val destinationPoint = GeoPoint(37.6, 127.0)
        val routeResult = RouteResult(
            points = listOf(startPoint, destinationPoint),
            isRealRoute = true,
            totalDistanceMeters = 3200,
            snappedPoints = listOf(startPoint, destinationPoint),
        )
        val clearStarted = CompletableDeferred<Unit>()
        val releaseClear = CompletableDeferred<Unit>()
        val saveStarted = CompletableDeferred<Unit>()
        val saveCancelled = CompletableDeferred<Unit>()
        coEvery { auth.invoke() } returns AuthSession(
            isLoggedIn = true,
            hasRecentKakaoLogin = true,
            isCourseTutorialCompleted = true,
        )
        coEvery { route.getStrictRoute(any(), any(), any()) } returns routeResult
        stubReverseGeocode(startPoint, destinationPoint)
        coEvery { registration.registerCourse(any()) } returns CourseRegistrationResult(1L, CourseApprovalStatus.PENDING)
        coEvery { draft.save(match { it.description == "연습 코스" }) } coAnswers {
            saveStarted.complete(Unit)
            try {
                awaitCancellation()
            } catch (error: CancellationException) {
                saveCancelled.complete(Unit)
                throw error
            }
        }
        coEvery { draft.clear() } coAnswers {
            clearStarted.complete(Unit)
            releaseClear.await()
        }

        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.MapReady(true))
        viewModel.onIntent(
            CourseRegistrationIntent.WaypointSelected(
                point = startPoint,
                name = "출발",
                address = "주소",
                jibunAddress = null,
            ),
        )
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(
            CourseRegistrationIntent.WaypointSelected(
                point = destinationPoint,
                name = "도착",
                address = "주소",
                jibunAddress = null,
            ),
        )
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.PracticeTypeToggled("parking"))
        viewModel.onIntent(CourseRegistrationIntent.ContinueToFormClicked)
        viewModel.onIntent(CourseRegistrationIntent.DescriptionChanged("연습 코스"))
        runCurrent()
        assertTrue(saveStarted.isCompleted)

        viewModel.onIntent(CourseRegistrationIntent.SubmitClicked)
        runCurrent()

        assertTrue(saveCancelled.isCompleted)
        assertTrue(clearStarted.isCompleted)
        assertTrue(viewModel.uiState.value.isSubmitting)
        assertNull(viewModel.uiState.value.registrationResult)
        assertNull(viewModel.uiState.value.dialog)

        viewModel.onIntent(CourseRegistrationIntent.DescriptionChanged("제출 중 수정"))
        runCurrent()
        coVerify(exactly = 0) { draft.save(match { it.description == "제출 중 수정" }) }

        releaseClear.complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSubmitting)
        assertEquals(CourseRegistrationDialog.Success, viewModel.uiState.value.dialog)
        coVerify(exactly = 1) { draft.clear() }
    }

    @Test
    fun `경유지가 있는 임시 저장을 복원해도 지도를 보여주기 전에 현재 위치를 요청한다`() = runTest {
        val startPoint = GeoPoint(37.5, 126.9)
        val sampleDraft = CourseDraft(
            waypoints = listOf(RegistrationWaypoint(RegistrationWaypointType.START, "출발", "주소", lat = startPoint.lat, lng = startPoint.lng)),
            selectedPracticeTypeCodes = emptyList(),
            caution = "",
            description = "",
        )
        coEvery { auth.invoke() } returns AuthSession(isLoggedIn = true, hasRecentKakaoLogin = true, isCourseTutorialCompleted = true)
        coEvery { draft.observe() } returns flowOf(sampleDraft)
        coEvery { registration.getRegistrationForm() } returns sampleForm()

        val viewModel = viewModel()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.mapCenter)
        assertEquals(InitialLocationState.Requesting, viewModel.uiState.value.initialLocationState)
    }

    @Test
    fun `임시 저장이 없으면 튜토리얼 완료 후 초기 위치를 요청한다`() = runTest {
        coEvery { auth.invoke() } returns AuthSession(isLoggedIn = true, hasRecentKakaoLogin = true, isCourseTutorialCompleted = false)
        coEvery { draft.observe() } returns flowOf(null)
        coEvery { registration.getRegistrationForm() } returns sampleForm()
        coEvery { member.completeCourseTutorial() } returns Unit
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()

        assertEquals(CourseRegistrationPage.Map, viewModel.uiState.value.page)
        assertEquals(InitialLocationState.Requesting, viewModel.uiState.value.initialLocationState)
    }

    @Test
    fun `출발지와 같은 좌표를 도착지로 고르면 스낵바로 거부한다`() = runTest {
        val startPoint = GeoPoint(37.5, 126.9)
        coEvery { auth.invoke() } returns AuthSession(isLoggedIn = true, hasRecentKakaoLogin = true, isCourseTutorialCompleted = true)
        coEvery { draft.observe() } returns flowOf(null)
        coEvery { registration.getRegistrationForm() } returns sampleForm()
        val viewModel = viewModel()
        advanceUntilIdle()
        val effects = mutableListOf<CourseRegistrationEffect>()
        val collector = launch { viewModel.effect.toList(effects) }
        // selectWaypoint()의 tryEmit은 코루틴 dispatch 없이 즉시 실행되는 동기 호출이라,
        // collector가 실제로 구독을 시작하기 전에 onIntent를 부르면 replay=0 SharedFlow가
        // 구독자 없는 emit을 그냥 흘려보낸다. runCurrent()로 collector를 먼저 진짜 돌려둔다.
        runCurrent()

        // 1. 출발지 선택
        viewModel.onIntent(
            CourseRegistrationIntent.WaypointSelected(
                point = startPoint,
                name = "출발",
                address = "주소",
                jibunAddress = null,
            ),
        )
        // 2. 같은 좌표로 도착지 선택 시도
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(
            CourseRegistrationIntent.WaypointSelected(
                point = startPoint,
                name = "도착(동일)",
                address = "주소",
                jibunAddress = null,
            ),
        )
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.waypoints.size)
        assertEquals(RegistrationWaypointType.START, viewModel.uiState.value.waypoints[0].type)
        assertEquals(
            listOf(CourseRegistrationEffect.ShowSnackbar("출발지와 다른 위치를 선택해주세요.")),
            effects,
        )
        collector.cancel()
    }

    @Test
    fun `출발지와 다른 좌표를 도착지로 고르면 받아들인다`() = runTest {
        val startPoint = GeoPoint(37.5, 126.9)
        val destPoint = GeoPoint(37.6, 127.0)
        coEvery { auth.invoke() } returns AuthSession(isLoggedIn = true, hasRecentKakaoLogin = true, isCourseTutorialCompleted = true)
        coEvery { draft.observe() } returns flowOf(null)
        coEvery { registration.getRegistrationForm() } returns sampleForm()
        val viewModel = viewModel()
        advanceUntilIdle()

        // 1. 출발지 선택
        viewModel.onIntent(
            CourseRegistrationIntent.WaypointSelected(
                point = startPoint,
                name = "출발",
                address = "주소",
                jibunAddress = null,
            ),
        )
        // 2. 다른 좌표로 도착지 선택
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(
            CourseRegistrationIntent.WaypointSelected(
                point = destPoint,
                name = "도착(다름)",
                address = "주소",
                jibunAddress = null,
            ),
        )
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.waypoints.size)
        assertEquals(RegistrationWaypointType.START, viewModel.uiState.value.waypoints[0].type)
        assertEquals(RegistrationWaypointType.DESTINATION, viewModel.uiState.value.waypoints[1].type)
    }

    @Test
    fun `출발지 없이 도착지를 고르면 선택 역할을 출발지로 되돌린다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.6, 127.0), "도착", "주소", null))
        advanceUntilIdle()

        assertEquals(RegistrationWaypointType.DESTINATION, viewModel.uiState.value.waypoints.single().type)
        assertEquals(CourseWaypointRole.Start, viewModel.uiState.value.selectedWaypointRole)
    }

    @Test
    fun `출발지 다음 도착지를 고르면 선택 역할이 도착지로 남는다`() = runTest(dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "주소", null))
        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.6, 127.0), "도착", "주소", null))
        advanceUntilIdle()

        assertEquals(CourseWaypointRole.Destination, viewModel.uiState.value.selectedWaypointRole)
    }

    @Test
    fun `경유지를 확정하면 줌을 유지하고 검색 결과를 고르면 줌을 초기화한다`() = runTest(dispatcher) {
        val suggestion = CourseLocationSuggestion("place-1", "강남역", "서울 강남구", GeoPoint(37.5, 127.0), CourseLocationKind.PLACE)
        coEvery { location.search("강남") } returns CourseLocationSearchResult(places = listOf(suggestion))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "주소", null))
        assertTrue(viewModel.uiState.value.mapCenterKeepsZoom)

        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("강남"))
        advanceTimeBy(300)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected("place-1"))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.mapCenterKeepsZoom)
    }

    @Test
    fun `핀 수정에 들어가면 줌을 유지한다`() = runTest(dispatcher) {
        val suggestion = CourseLocationSuggestion("place-1", "강남역", "서울 강남구", GeoPoint(37.5, 127.0), CourseLocationKind.PLACE)
        coEvery { location.search("강남") } returns CourseLocationSearchResult(places = listOf(suggestion))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        viewModel.onIntent(CourseRegistrationIntent.WaypointSelected(GeoPoint(37.5, 126.9), "출발", "주소", null))
        // 검색 결과 선택으로 줌 유지 플래그를 false로 만들어둔 뒤, beginPinEdit가 같은 자리
        // 재중심으로 인식해 스스로 true로 되돌리는지 확인한다.
        viewModel.onIntent(CourseRegistrationIntent.SearchKeywordChanged("강남"))
        advanceTimeBy(300)
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.SearchSuggestionSelected("place-1"))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.mapCenterKeepsZoom)

        viewModel.onIntent(CourseRegistrationIntent.PinEditStarted(0))

        assertTrue(viewModel.uiState.value.mapCenterKeepsZoom)
    }

    @Test
    fun `카테고리를 바꿔도 이전에 고른 연습 유형을 유지한다`() = runTest(dispatcher) {
        coEvery { registration.getRegistrationForm() } returns twoCategoryForm()
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.CategorySelected("basic"))
        viewModel.onIntent(CourseRegistrationIntent.PracticeTypeToggled("straight"))
        viewModel.onIntent(CourseRegistrationIntent.CategorySelected("parking"))
        advanceUntilIdle()

        assertEquals("parking", viewModel.uiState.value.selectedCategoryCode)
        assertEquals(listOf("straight"), viewModel.uiState.value.selectedPracticeTypeCodes)
    }

    @Test
    fun `같은 카테고리를 다시 골라도 선택을 해제하지 않는다`() = runTest(dispatcher) {
        coEvery { registration.getRegistrationForm() } returns twoCategoryForm()
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()

        viewModel.onIntent(CourseRegistrationIntent.CategorySelected("basic"))
        viewModel.onIntent(CourseRegistrationIntent.CategorySelected("basic"))
        advanceUntilIdle()

        assertEquals("basic", viewModel.uiState.value.selectedCategoryCode)
    }

    @Test
    fun `폼을 불러오면 항상 카테고리 하나를 선택한다`() = runTest(dispatcher) {
        coEvery { registration.getRegistrationForm() } returns twoCategoryForm()
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()

        assertEquals("basic", viewModel.uiState.value.selectedCategoryCode)
    }

    private fun twoCategoryForm() = CourseRegistrationForm(
        maxWaypoints = 4,
        sections = CourseRegistrationSections("코스 정보", "연습 카테고리", "연습 유형", "주의사항", "설명"),
        practiceTypeMaxSelect = 3,
        practiceTypeMaxSelectExceededMessage = "최대 3개까지 선택할 수 있어요.",
        categories = listOf(
            CoursePracticeCategory(
                code = "basic",
                label = "기초 주행",
                order = 1,
                practiceTypes = listOf(CoursePracticeType("straight", "직선주행", 1)),
            ),
            CoursePracticeCategory(
                code = "parking",
                label = "주차",
                order = 2,
                practiceTypes = listOf(CoursePracticeType("parallel", "평행주차", 1)),
            ),
        ),
        cautionInput = CourseInputSpec(false, maxLength = 100, placeholder = "주의사항"),
        descriptionInput = CourseInputSpec(true, minLength = 1, maxLength = 200, placeholder = "설명"),
    )

    @Test
    fun `로그아웃된 진입은 초안을 읽기 전에 로그인으로 돌려보낸다`() = runTest(dispatcher) {
        coEvery { auth() } returns AuthSession(false, false)
        val vm = viewModel()
        val effects = mutableListOf<CourseRegistrationEffect>()
        val collector = launch { vm.effect.toList(effects) }
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isAuthResolved)
        assertFalse(vm.uiState.value.isLoggedIn)
        assertEquals(listOf(CourseRegistrationEffect.LoginRequired), effects)
        io.mockk.verify(exactly = 0) { draft.observe() }
        coVerify(exactly = 0) { registration.getRegistrationForm() }
        collector.cancel()
    }

    @Test
    fun `세션과 양식과 지도 실패를 순서대로 재시도할 때 이미 성공한 요청은 반복하지 않는다`() = runTest(dispatcher) {
        coEvery { auth() } throws IllegalStateException("offline") andThen AuthSession(true, true, true)
        coEvery { registration.getRegistrationForm() } throws IllegalStateException("temporary") andThen sampleForm()
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(CourseTutorialLoadState.Error, vm.uiState.value.tutorialLoadState)
        vm.onIntent(CourseRegistrationIntent.RetryClicked)
        advanceUntilIdle()
        assertEquals(CourseRegistrationFormLoadState.Error, vm.uiState.value.formLoadState)
        vm.onIntent(CourseRegistrationIntent.RetryClicked)
        advanceUntilIdle()
        assertEquals(CourseRegistrationFormLoadState.Ready, vm.uiState.value.formLoadState)
        vm.onIntent(CourseRegistrationIntent.MapReady(false))
        val token = vm.uiState.value.mapRetryToken
        vm.onIntent(CourseRegistrationIntent.RetryClicked)
        assertEquals(token + 1, vm.uiState.value.mapRetryToken)
        assertEquals(CourseMapLoadState.Loading, vm.uiState.value.mapLoadState)
        coVerify(exactly = 2) { auth() }
        coVerify(exactly = 2) { registration.getRegistrationForm() }
    }

    @Test
    fun `뒤로 가기는 튜토리얼 한 장과 검색과 핀 수정부터 닫고 초안 유무에 따라 나가기를 결정한다`() = runTest(dispatcher) {
        val vm = viewModel()
        val effects = mutableListOf<CourseRegistrationEffect>()
        val collector = launch { vm.effect.toList(effects) }
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.TutorialPageChanged(1))
        vm.onIntent(CourseRegistrationIntent.BackPressed)
        assertEquals(0, vm.uiState.value.tutorialPage)
        vm.onIntent(CourseRegistrationIntent.BackPressed)
        vm.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.SearchVisibilityChanged(true))
        vm.onIntent(CourseRegistrationIntent.BackPressed)
        assertFalse(vm.uiState.value.isSearchVisible)
        vm.onIntent(CourseRegistrationIntent.BackPressed)
        advanceUntilIdle()
        assertEquals(2, effects.count { it == CourseRegistrationEffect.Exit })
        val origin = GeoPoint(37.5, 127.0)
        stubReverseGeocode(origin)
        vm.onIntent(CourseRegistrationIntent.WaypointSelected(origin, "출발", "길", null))
        vm.onIntent(CourseRegistrationIntent.PinEditStarted(0))
        assertEquals(0, vm.uiState.value.editingWaypointIndex)
        vm.onIntent(CourseRegistrationIntent.BackPressed)
        assertNull(vm.uiState.value.editingWaypointIndex)
        vm.onIntent(CourseRegistrationIntent.BackPressed)
        assertEquals(CourseRegistrationDialog.Exit, vm.uiState.value.dialog)
        vm.onIntent(CourseRegistrationIntent.DialogDismissed)
        assertNull(vm.uiState.value.dialog)
        collector.cancel()
    }

    private val a = GeoPoint(37.5, 127.0)
    private val b = GeoPoint(37.6, 127.1)
    private val via = GeoPoint(37.55, 127.05)
    private fun restoredCourse(): CourseRegistrationViewModel {
        coEvery { auth() } returns AuthSession(true, true, true)
        every { draft.observe() } returns flowOf(CourseDraft(listOf(
            RegistrationWaypoint(RegistrationWaypointType.START, "출발", "출발로", lat = a.lat, lng = a.lng),
            RegistrationWaypoint(RegistrationWaypointType.VIA, "회전", "회전로", lat = via.lat, lng = via.lng),
            RegistrationWaypoint(RegistrationWaypointType.DESTINATION, "도착", "도착로", lat = b.lat, lng = b.lng),
        ), listOf("turn"), "  서행  ", "좌회전하고 우회전하는 코스입니다"))
        coEvery { route.getStrictRoute(any(), any(), any()) } answers {
            val points = listOf(arg<CoursePoint>(0)) + arg<List<CoursePoint>>(1) + arg<CoursePoint>(2)
            val geo = points.map { GeoPoint(it.lat, it.lng) }
            RouteResult(points = geo, isRealRoute = true, totalDistanceMeters = 1400, snappedPoints = geo)
        }
        stubReverseGeocode(a, via, b)
        return viewModel()
    }

    @Test
    fun `초안 이어 쓰기에서 잘못된 인덱스와 양 끝점은 삭제되지 않고 경유지만 제거된다`() = runTest(dispatcher) {
        val vm = restoredCourse()
        advanceUntilIdle()
        assertEquals(CourseRegistrationDialog.ResumeDraft, vm.uiState.value.dialog)
        vm.onIntent(CourseRegistrationIntent.DraftContinueClicked)
        advanceUntilIdle()
        assertNull(vm.uiState.value.dialog)
        val prior = vm.uiState.value.waypoints
        for (index in listOf(-1, 0, 2, 3)) {
            vm.onIntent(CourseRegistrationIntent.WaypointRemoved(index))
            advanceUntilIdle()
            assertEquals(prior, vm.uiState.value.waypoints)
        }
        vm.onIntent(CourseRegistrationIntent.WaypointRemoved(1))
        advanceUntilIdle()
        assertEquals(prior.filterNot { it.type == RegistrationWaypointType.VIA }, vm.uiState.value.waypoints)
        assertEquals(listOf(a, b), vm.uiState.value.route?.snappedPoints)
    }

    @Test
    fun `기존 초안을 버리면 이전 좌표와 소개가 남지 않으며 위치 실패 후 새 중심을 반영한다`() = runTest(dispatcher) {
        val vm = restoredCourse()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.DraftDiscardClicked)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isDraftMeaningful)
        assertNull(vm.uiState.value.route)
        assertTrue(vm.uiState.value.waypoints.isEmpty())
        coVerify(exactly = 1) { draft.clear() }
        vm.onIntent(CourseRegistrationIntent.LocationUnavailable)
        assertEquals(InitialLocationState.Unavailable, vm.uiState.value.initialLocationState)
        vm.onIntent(CourseRegistrationIntent.MapCenterChanged(a))
        advanceUntilIdle()
        assertEquals(InitialLocationState.Resolved, vm.uiState.value.initialLocationState)
        assertEquals(a, vm.uiState.value.mapCenter)
        vm.onIntent(CourseRegistrationIntent.ContinueToFormClicked)
        assertEquals(CourseRegistrationPage.Map, vm.uiState.value.page)
    }

    @Test
    fun `핀 미리보기는 저장된 경유지를 유지하고 확정할 때만 새 주소와 경로를 저장한다`() = runTest(dispatcher) {
        val vm = restoredCourse()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.DraftContinueClicked)
        vm.onIntent(CourseRegistrationIntent.PinEditStarted(1))
        val point = GeoPoint(37.54, 127.09)
        stubReverseGeocode(point)
        vm.onIntent(CourseRegistrationIntent.MapCenterChanged(point))
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.MapPointSelected(point))
        advanceUntilIdle()
        assertEquals(point, vm.uiState.value.temporaryPin)
        assertEquals(via.lat, vm.uiState.value.vias.single().lat)
        assertEquals(listOf(a, point, b), vm.uiState.value.route?.snappedPoints)
        vm.onIntent(CourseRegistrationIntent.PinEditCommitted)
        advanceUntilIdle()
        assertEquals(point.lat, vm.uiState.value.vias.single().lat)
        assertEquals("서울 도로명 주소", vm.uiState.value.vias.single().address)
        assertNull(vm.uiState.value.editingWaypointIndex)
        coVerify { draft.save(match { it.waypoints[1].lat == point.lat }) }
    }

    @Test
    fun `검색 즉시 제출은 예약 검색과 중복되지 않고 실패 후에도 이력 삭제를 처리한다`() = runTest(dispatcher) {
        coEvery { location.search("공원") } throws IllegalStateException("network")
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.SearchVisibilityChanged(true))
        vm.onIntent(CourseRegistrationIntent.SearchSubmitted)
        vm.onIntent(CourseRegistrationIntent.SearchKeywordChanged("공원"))
        vm.onIntent(CourseRegistrationIntent.SearchSubmitted)
        advanceUntilIdle()
        coVerify(exactly = 1) { location.search("공원") }
        assertFalse(vm.uiState.value.isSearchLoading)
        assertTrue(!vm.uiState.value.searchError.isNullOrBlank())
        vm.onIntent(CourseRegistrationIntent.RecentSearchDeleteClicked("old"))
        vm.onIntent(CourseRegistrationIntent.DeleteAllRecentSearchesClicked)
        advanceUntilIdle()
        coVerify(exactly = 1) { location.deleteRecent("old") }
        coVerify(exactly = 1) { location.clearRecent() }
    }

    @Test
    fun `코스 등록 실패는 초안을 유지하고 재전송 중 중복을 거부하며 성공 뒤에만 삭제한다`() = runTest(dispatcher) {
        val pending = CompletableDeferred<CourseRegistrationResult>()
        var attempts = 0
        coEvery { registration.registerCourse(any()) } coAnswers {
            attempts++
            if (attempts == 1) error("offline")
            pending.await()
        }
        val vm = restoredCourse()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.DraftContinueClicked)
        vm.onIntent(CourseRegistrationIntent.MapReady(true))
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.ContinueToFormClicked)
        vm.onIntent(CourseRegistrationIntent.PracticeTypeToggled("turn"))
        vm.onIntent(CourseRegistrationIntent.SubmitClicked)
        assertTrue(vm.uiState.value.hasAttemptedSubmit)
        coVerify(exactly = 0) { registration.registerCourse(any()) }
        vm.onIntent(CourseRegistrationIntent.PracticeTypeToggled("turn"))
        vm.onIntent(CourseRegistrationIntent.CautionChanged("  서행  "))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canSubmit)
        vm.onIntent(CourseRegistrationIntent.SubmitClicked)
        advanceUntilIdle()
        assertTrue(!vm.uiState.value.submissionError.isNullOrBlank())
        assertTrue(vm.uiState.value.isDraftMeaningful)
        coVerify(exactly = 0) { draft.clear() }
        vm.onIntent(CourseRegistrationIntent.SubmitClicked)
        runCurrent()
        assertTrue(vm.uiState.value.isSubmitting)
        vm.onIntent(CourseRegistrationIntent.SubmitClicked)
        runCurrent()
        assertEquals(2, attempts)
        pending.complete(CourseRegistrationResult(77L, CourseApprovalStatus.PENDING))
        advanceUntilIdle()
        assertEquals(CourseRegistrationDialog.Success, vm.uiState.value.dialog)
        assertEquals(77L, vm.uiState.value.registrationResult?.courseId)
        coVerify(exactly = 2) { registration.registerCourse(match { it.caution == "서행" && it.distanceMeters == 1400 }) }
        coVerify(exactly = 1) { draft.clear() }
        vm.onIntent(CourseRegistrationIntent.SuccessConfirmed)
        assertNull(vm.uiState.value.dialog)
    }


    @Test
    fun `임시 핀이 미리 받은 주소와 다르면 다시 조회하며 불완전한 주소나 통신 실패로 기존 경유지를 덮지 않는다`() = runTest(dispatcher) {
        val vm = restoredCourse()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.DraftContinueClicked)
        vm.onIntent(CourseRegistrationIntent.PinEditStarted(1))
        vm.onIntent(CourseRegistrationIntent.MapCenterChanged(via))
        advanceUntilIdle()
        val previous = vm.uiState.value.waypoints
        val target = GeoPoint(37.5301, 127.081)
        val response = CourseLocationSuggestion("pin", "새 주소", "서쪽 도로", target, CourseLocationKind.PLACE)
        vm.onIntent(CourseRegistrationIntent.TemporaryPinMoved(target))
        advanceUntilIdle()
        assertEquals(target, vm.uiState.value.temporaryPin)
        for (invalid in listOf(null, response.copy(point = null), response.copy(address = " "))) {
            coEvery { location.reverseGeocode(target) } returns invalid
            vm.onIntent(CourseRegistrationIntent.PinEditCommitted)
            advanceUntilIdle()
            assertEquals(previous, vm.uiState.value.waypoints)
            assertEquals(1, vm.uiState.value.editingWaypointIndex)
            assertFalse(vm.uiState.value.isMapPointLoading)
        }
        coEvery { location.reverseGeocode(target) } throws java.io.IOException("지연")
        vm.onIntent(CourseRegistrationIntent.PinEditCommitted)
        advanceUntilIdle()
        assertEquals(previous, vm.uiState.value.waypoints)
        assertFalse(vm.uiState.value.isMapPointLoading)
        val delayed = CompletableDeferred<CourseLocationSuggestion>()
        coEvery { location.reverseGeocode(target) } coAnswers { delayed.await() }
        vm.onIntent(CourseRegistrationIntent.PinEditCommitted)
        runCurrent()
        assertTrue(vm.uiState.value.isMapPointLoading)
        vm.onIntent(CourseRegistrationIntent.PinEditCommitted)
        runCurrent()
        coVerify(exactly = 5) { location.reverseGeocode(target) }
        delayed.complete(response)
        advanceUntilIdle()
        // 확정이 끝나면 다시 계산한 경로의 세 지점을 별도로 조회한다.
        coVerify(exactly = 6) { location.reverseGeocode(target) }
        assertEquals(target.lat, vm.uiState.value.vias.single().lat)
        assertEquals("서쪽 도로", vm.uiState.value.vias.single().address)
        assertFalse(vm.uiState.value.isMapPointLoading)
        assertEquals(null, vm.uiState.value.editingWaypointIndex)
    }

    @Test
    fun `경로 미리보기가 실패하거나 직선 대체 결과를 받으면 이전 실제 경로를 유지한다`() = runTest(dispatcher) {
        val vm = restoredCourse()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.DraftContinueClicked)
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.PinEditStarted(1))
        vm.onIntent(CourseRegistrationIntent.MapCenterChanged(via))
        advanceUntilIdle()
        val original = requireNotNull(vm.uiState.value.route)
        val before = vm.uiState.value.waypoints
        coEvery { route.getStrictRoute(any(), any(), any()) } throws java.io.IOException("offline")
        vm.onIntent(CourseRegistrationIntent.TemporaryPinMoved(GeoPoint(37.535, 127.081)))
        advanceUntilIdle()
        assertEquals(original, vm.uiState.value.route)
        assertFalse(vm.uiState.value.isRouteLoading)
        for ((index, bad) in listOf(original.copy(isRealRoute = false), original.copy(totalDistanceMeters = 0)).withIndex()) {
            coEvery { route.getStrictRoute(any(), any(), any()) } returns bad
            val candidate = GeoPoint(37.54 + index * 0.01, 127.081)
            vm.onIntent(CourseRegistrationIntent.TemporaryPinMoved(candidate))
            advanceUntilIdle()
            assertEquals(candidate, vm.uiState.value.temporaryPin)
            assertEquals(original, vm.uiState.value.route)
            assertEquals(before, vm.uiState.value.waypoints)
            assertFalse(vm.uiState.value.isRouteLoading)
        }
    }



    @Test
    fun `목록 범위를 벗어난 검색 결과와 좌표나 주소가 빠진 선택은 지도와 최근 이력을 변경하지 않는다`() = runTest(dispatcher) {
        val initial = GeoPoint(37.25, 127.3)
        val item = CourseLocationSuggestion("0", "중심", "중심로", GeoPoint(37.0, 127.1), CourseLocationKind.PLACE)
        val entries = (1..21).map { item.copy(id = "p$it") }
        val regions = (1..5).map { item.copy(id = "r$it", kind = CourseLocationKind.REGION) }
        coEvery { location.search("중심") } returns CourseLocationSearchResult(regions = regions, places = entries)
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.MapCenterChanged(initial))
        vm.onIntent(CourseRegistrationIntent.SearchKeywordChanged(" 중심 "))
        vm.onIntent(CourseRegistrationIntent.SearchSubmitted)
        advanceUntilIdle()
        assertEquals(regions.take(4), vm.uiState.value.searchResult.regions)
        assertEquals(entries.take(20), vm.uiState.value.searchResult.places)
        for (id in listOf("r5", "p21")) vm.onIntent(CourseRegistrationIntent.SearchSuggestionSelected(id))
        advanceUntilIdle()
        coVerify(exactly = 0) { location.resolveSelection(any()) }
        for (bad in listOf(item.copy(point = null), item.copy(address = " "))) {
            coEvery { location.resolveSelection(entries[1]) } returns bad
            vm.onIntent(CourseRegistrationIntent.SearchSuggestionSelected("p2"))
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isSearchVisible)
            assertFalse(vm.uiState.value.isMapPointLoading)
            assertEquals(initial, vm.uiState.value.mapCenter)
        }
        coEvery { location.resolveSelection(entries.first()) } throws IllegalArgumentException("invalid")
        vm.onIntent(CourseRegistrationIntent.SearchSuggestionSelected("p1"))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isMapPointLoading)
        assertEquals(initial, vm.uiState.value.mapCenter)
        coVerify(exactly = 0) { location.saveRecent(any()) }
    }

    @Test
    fun `검색 취소와 빈 입력을 반복해도 예약 검색과 사라진 핀의 수정이 남지 않는다`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.SearchKeywordChanged("이전"))
        vm.onIntent(CourseRegistrationIntent.SearchKeywordChanged("  "))
        vm.onIntent(CourseRegistrationIntent.SearchSubmitted)
        vm.onIntent(CourseRegistrationIntent.SearchVisibilityChanged(false))
        advanceUntilIdle()
        coVerify(exactly = 0) { location.search(any()) }
        assertFalse(vm.uiState.value.isSearchLoading)
        val before = vm.uiState.value
        for (action in listOf(CourseRegistrationIntent.PinEditStarted(0), CourseRegistrationIntent.PinEditStarted(-1),
            CourseRegistrationIntent.TemporaryPinMoved(GeoPoint(37.5,127.0)), CourseRegistrationIntent.PinEditReset,
            CourseRegistrationIntent.PinEditDiscarded, CourseRegistrationIntent.PinEditCommitted)) {
            vm.onIntent(action)
            advanceUntilIdle()
            assertEquals(before.waypoints, vm.uiState.value.waypoints)
            assertEquals(before.mapCenter, vm.uiState.value.mapCenter)
            assertNull(vm.uiState.value.temporaryPin)
            assertNull(vm.uiState.value.editingWaypointIndex)
        }
    }


    @Test
    fun `직선 대체와 영 거리와 보정점 누락 및 주소 오류를 구분하고 수정 후에만 경로를 확정한다`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.MapReady(true))
        val effects = mutableListOf<CourseRegistrationEffect>()
        val recorder = launch { vm.effect.toList(effects) }
        runCurrent()
        val valid = RouteResult(listOf(a,b), isRealRoute = true, totalDistanceMeters = 1400, snappedPoints = listOf(a,b))
        vm.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Start))
        vm.onIntent(CourseRegistrationIntent.WaypointSelected(a, "출발", "출발로", null))
        fun choose() {
            vm.onIntent(CourseRegistrationIntent.WaypointRoleSelected(CourseWaypointRole.Destination))
            vm.onIntent(CourseRegistrationIntent.WaypointSelected(b, "도착", "도착로", null))
        }
        for (invalid in listOf(valid.copy(isRealRoute = false), valid.copy(totalDistanceMeters = 0),
            valid.copy(snappedPoints = listOf(a)))) {
            coEvery { route.getStrictRoute(any(), any(), any()) } returns invalid
            choose()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.canFinishMap)
            assertFalse(vm.uiState.value.isRouteLoading)
            assertNull(vm.uiState.value.route)
            assertEquals(CourseRegistrationEffect.ShowSnackbar("일시적인 오류가 발생했어요. 잠시 후 다시 시도해주세요."), effects.last())
            effects.clear()
        }
        coEvery { route.getStrictRoute(any(), any(), any()) } returns valid
        stubReverseGeocode(a)
        for (bad in listOf(null, CourseLocationSuggestion("b", "교차로", " ", b, CourseLocationKind.PLACE))) {
            coEvery { location.reverseGeocode(b) } returns bad
            choose()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.canFinishMap)
            assertEquals(listOf("출발로","도착로"), vm.uiState.value.waypoints.map { it.address })
            assertEquals(CourseRegistrationEffect.ShowSnackbar("선택한 위치의 주소를 다시 확인하지 못했어요."), effects.last())
            effects.clear()
        }
        coEvery { location.reverseGeocode(b) } returns CourseLocationSuggestion("b", "", "학교 앞", b, CourseLocationKind.PLACE)
        choose()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canFinishMap)
        assertEquals("도착", vm.uiState.value.waypoints.last().name)
        assertEquals("학교 앞", vm.uiState.value.waypoints.last().address)
        assertEquals(valid, vm.uiState.value.route)
        recorder.cancel()
    }

    @Test
    fun `검색 이력을 기록하는 도중 닫으면 늦게 끝난 저장이 지도와 검색어를 바꾸지 않는다`() = runTest(dispatcher) {
        val item = CourseLocationSuggestion("id", "체육관", "신호로", a, CourseLocationKind.PLACE)
        coEvery { location.search("체육") } returns CourseLocationSearchResult(places = listOf(item))
        val pending = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { location.saveRecent(item) } coAnswers {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { pending.await() }
        }
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.SearchKeywordChanged("체육"))
        vm.onIntent(CourseRegistrationIntent.SearchSubmitted)
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.SearchSuggestionSelected("id"))
        runCurrent()
        assertTrue(vm.uiState.value.isMapPointLoading)
        coVerify(exactly = 1) { location.saveRecent(item) }
        vm.onIntent(CourseRegistrationIntent.SearchVisibilityChanged(false))
        runCurrent()
        val closed = vm.uiState.value
        pending.complete(Unit)
        advanceUntilIdle()
        assertEquals(closed.mapCenterGeneration, vm.uiState.value.mapCenterGeneration)
        assertEquals(closed.searchKeyword, vm.uiState.value.searchKeyword)
        assertEquals(closed.mapCenter, vm.uiState.value.mapCenter)
        assertFalse(vm.uiState.value.isMapPointLoading)
        assertFalse(vm.uiState.value.isSearchVisible)
    }

    @Test
    fun `주소를 받지 못한 상태에서 위치 선택을 눌러도 출발지와 도착지를 생성하지 않는다`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        val answer = kotlinx.coroutines.CompletableDeferred<CourseLocationSuggestion?>()
        coEvery { location.reverseGeocode(a) } coAnswers { answer.await() }
        vm.onIntent(CourseRegistrationIntent.MapCenterChanged(a))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isPendingAddressLoading)
        vm.onIntent(CourseRegistrationIntent.MapPointSelected(a))
        assertTrue(vm.uiState.value.waypoints.isEmpty())
        answer.complete(CourseLocationSuggestion("p", "길", " ", a, CourseLocationKind.PLACE))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isPendingAddressLoading)
        assertNull(vm.uiState.value.pendingSuggestion)
        val effects = mutableListOf<CourseRegistrationEffect>()
        val recorder = launch { vm.effect.toList(effects) }
        runCurrent()
        vm.onIntent(CourseRegistrationIntent.MapPointSelected(a))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.waypoints.isEmpty())
        assertEquals(CourseRegistrationEffect.ShowSnackbar("주소를 확인할 수 없습니다"), effects.single())
        recorder.cancel()
    }

    private fun viewModel(): CourseRegistrationViewModel = CourseRegistrationViewModel(
        getAuthSession = auth,
        completeCourseTutorial = CompleteCourseTutorialUseCase(member),
        observeCourseDraft = ObserveCourseDraftUseCase(draft),
        saveCourseDraft = SaveCourseDraftUseCase(draft),
        clearCourseDraft = ClearCourseDraftUseCase(draft),
        observeSearchHistory = ObserveCourseSearchHistoryUseCase(location),
        saveSearchHistory = SaveCourseSearchHistoryUseCase(location),
        deleteSearchHistory = DeleteCourseSearchHistoryUseCase(location),
        clearSearchHistory = ClearCourseSearchHistoryUseCase(location),
        searchLocations = SearchCourseLocationsUseCase(location),
        resolveLocationSelection = ResolveCourseLocationSelectionUseCase(location),
        reverseGeocode = ReverseGeocodeCourseLocationUseCase(location),
        getRegistrationForm = GetCourseRegistrationFormUseCase(registration),
        registerCourse = RegisterCourseUseCase(registration),
        getStrictCourseRoute = GetStrictCourseRouteUseCase(route),
    )

    private fun stubReverseGeocode(vararg points: GeoPoint) {
        points.forEach { point ->
            coEvery { location.reverseGeocode(point) } returns CourseLocationSuggestion(
                id = "route-${point.lat}-${point.lng}",
                title = "도로 위 위치",
                address = "서울 도로명 주소",
                point = point,
                kind = CourseLocationKind.PLACE,
            )
        }
    }

    private fun sampleForm() = CourseRegistrationForm(
        maxWaypoints = 4,
        sections = CourseRegistrationSections("코스 정보", "연습 카테고리", "연습 유형", "주의사항", "설명"),
        practiceTypeMaxSelect = 1,
        practiceTypeMaxSelectExceededMessage = "하나만 선택해 주세요.",
        categories = listOf(
            CoursePracticeCategory(
                code = "basic",
                label = "기본",
                order = 1,
                practiceTypes = listOf(
                    CoursePracticeType("parking", "주차", 1),
                    CoursePracticeType("turn", "회전", 2),
                    CoursePracticeType("lane", "차선 변경", 3),
                ),
            ),
        ),
        cautionInput = CourseInputSpec(false, maxLength = 100, placeholder = "주의사항"),
        descriptionInput = CourseInputSpec(true, minLength = 1, maxLength = 200, placeholder = "설명"),
    )

    @Test
    fun `양식을 기다리는 중 받은 입력은 유지하고 아직 확인하지 못한 유형과 폐기된 코드는 저장하지 않는다`() = runTest(dispatcher) {
        val form = CompletableDeferred<CourseRegistrationForm>()
        coEvery { registration.getRegistrationForm() } coAnswers { form.await() }
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        assertEquals(CourseRegistrationFormLoadState.Loading, vm.uiState.value.formLoadState)
        vm.onIntent(CourseRegistrationIntent.CategorySelected("old"))
        vm.onIntent(CourseRegistrationIntent.PracticeTypeToggled("turn"))
        vm.onIntent(CourseRegistrationIntent.CautionChanged("천천히"))
        vm.onIntent(CourseRegistrationIntent.DescriptionChanged("공원 옆 도로"))
        vm.onIntent(CourseRegistrationIntent.SubmitClicked)
        runCurrent()
        assertNull(vm.uiState.value.selectedCategoryCode)
        assertTrue(vm.uiState.value.selectedPracticeTypeCodes.isEmpty())
        assertFalse(vm.uiState.value.canSubmit)

        form.complete(sampleForm())
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.CategorySelected("old"))
        vm.onIntent(CourseRegistrationIntent.PracticeTypeToggled("retired"))
        assertEquals("basic", vm.uiState.value.selectedCategoryCode)
        assertTrue(vm.uiState.value.selectedPracticeTypeCodes.isEmpty())
        vm.onIntent(CourseRegistrationIntent.PracticeTypeToggled("turn"))
        advanceUntilIdle()
        assertEquals(listOf("turn"), vm.uiState.value.selectedPracticeTypeCodes)
        assertEquals("천천히", vm.uiState.value.caution)
        assertEquals("공원 옆 도로", vm.uiState.value.description)
        assertFalse(vm.uiState.value.canSubmit)
        coVerify(exactly = 0) { registration.registerCourse(any()) }
        coVerify(exactly = 1) { registration.getRegistrationForm() }
    }

    @Test
    fun `등록 가능한 연습 유형이 없는 양식에서는 임의 항목을 선택하거나 등록할 수 없다`() = runTest(dispatcher) {
        coEvery { registration.getRegistrationForm() } returns sampleForm().copy(categories = emptyList())
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.TutorialCompleted)
        advanceUntilIdle()
        vm.onIntent(CourseRegistrationIntent.CategorySelected("basic"))
        vm.onIntent(CourseRegistrationIntent.PracticeTypeToggled("parking"))
        assertEquals(emptyList<CoursePracticeCategory>(), vm.uiState.value.registrationForm?.categories)
        assertNull(vm.uiState.value.selectedCategoryCode)
        assertTrue(vm.uiState.value.selectedPracticeTypeCodes.isEmpty())
        assertFalse(vm.uiState.value.canSubmit)
        vm.onIntent(CourseRegistrationIntent.SubmitClicked)
        advanceUntilIdle()
        coVerify(exactly = 0) { registration.registerCourse(any()) }
    }

}
