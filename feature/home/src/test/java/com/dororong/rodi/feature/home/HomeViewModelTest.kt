package com.dororong.rodi.feature.home

import com.dororong.rodi.feature.home.map.expandedForMarkers
import app.cash.turbine.test
import com.dororong.rodi.core.domain.model.auth.AccountRestoreResult
import com.dororong.rodi.core.domain.model.auth.AuthSession
import com.dororong.rodi.core.domain.model.auth.LoginResult
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.driving.DrivingSession
import com.dororong.rodi.core.domain.model.driving.DrivingSessionStatus
import com.dororong.rodi.core.domain.model.course.RouteResult
import com.dororong.rodi.core.domain.model.navi.NaviApp
import com.dororong.rodi.core.domain.model.place.CursorPage
import com.dororong.rodi.core.domain.model.place.PlaceDetail
import com.dororong.rodi.core.domain.model.place.PlaceException
import com.dororong.rodi.core.domain.model.place.PlaceCoordinate
import com.dororong.rodi.core.domain.model.place.PlaceMarkerClusters
import com.dororong.rodi.core.domain.model.place.PlaceSummary
import com.dororong.rodi.core.domain.model.place.PlaceType
import com.dororong.rodi.core.domain.model.place.PlaceViewportQuery
import com.dororong.rodi.core.domain.model.place.PracticeType
import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel
import com.dororong.rodi.core.domain.model.practice.Practice
import com.dororong.rodi.core.domain.model.practice.ActivePracticeSession
import com.dororong.rodi.core.domain.model.practice.PracticeVisitResult
import com.dororong.rodi.core.domain.usecase.auth.GetAuthSessionUseCase
import com.dororong.rodi.core.domain.usecase.auth.LoginWithKakaoUseCase
import com.dororong.rodi.core.domain.usecase.auth.RestoreWithKakaoUseCase
import com.dororong.rodi.core.domain.usecase.course.GetRouteUseCase
import com.dororong.rodi.core.domain.usecase.driving.ObserveDrivingSessionUseCase
import com.dororong.rodi.core.domain.usecase.navi.GetNaviAlwaysUseCase
import com.dororong.rodi.core.domain.usecase.navi.SetNaviAlwaysUseCase
import com.dororong.rodi.core.domain.usecase.place.GetPlaceFilterUseCase
import com.dororong.rodi.core.domain.usecase.place.SetPlaceFilterUseCase
import com.dororong.rodi.core.domain.usecase.place.GetPlaceDetailUseCase
import com.dororong.rodi.core.domain.usecase.place.GetPlacesUseCase
import com.dororong.rodi.core.domain.usecase.place.RefreshPlaceClustersUseCase
import com.dororong.rodi.core.domain.usecase.place.RefreshPlacesUseCase
import com.dororong.rodi.core.domain.usecase.place.SetPlaceBookmarkUseCase
import com.dororong.rodi.core.domain.usecase.entry.GetNotificationPermissionRequestedUseCase
import com.dororong.rodi.core.domain.usecase.entry.MarkNotificationPermissionRequestedUseCase
import com.dororong.rodi.core.domain.usecase.practice.ClearActivePracticeSessionUseCase
import com.dororong.rodi.core.domain.usecase.practice.GetActivePracticeSessionUseCase
import com.dororong.rodi.core.domain.usecase.practice.RecordPracticeVisitUseCase
import com.dororong.rodi.core.domain.usecase.practice.RegisterPracticeUseCase
import com.dororong.rodi.core.domain.usecase.practice.SaveActivePracticeSessionUseCase
import com.dororong.rodi.feature.home.search.RegionOfficeLocationResolver
import com.dororong.rodi.feature.home.filter.FilterCategory
import com.dororong.rodi.feature.home.filter.FilterPracticeOption
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `첫 화면 영역은 목록을 한 번 불러오고 같은 영역은 무시한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val page = CursorPage(listOf(summary(1)), hasNext = false, nextCursor = null, totalCount = 1)
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(page)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ViewportSettled(query()))
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()

        assertEquals(page.items, vm.uiState.value.places)
        assertEquals(HomeListState.Content, vm.uiState.value.listState)
        coVerify(exactly = 1) { deps.getPlaces(query(), null, 20) }
    }

    @Test
    fun `지역 검색은 부분 목록을 열고 고른 지역을 유지한다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()
        val region = requireNotNull(RegionOfficeLocationResolver.find("서울 중구"))

        vm.effect.test {
            vm.onIntent(HomeIntent.RegionSearchRequested(region, listOf(summary(1))))

            assertEquals(HomeEffect.MoveToRegion(region), awaitItem())
        }

        assertEquals(HomeSurfaceState.PartialList, vm.uiState.value.surfaceState)
        assertEquals("서울 중구", vm.uiState.value.searchKeyword)
        assertEquals(region, vm.uiState.value.regionSearch)
        assertEquals(HomeListState.Content, vm.uiState.value.listState)
        assertEquals(listOf(1L), vm.uiState.value.places.map(PlaceSummary::id))
    }

    @Test
    fun `지도에서 연 상세는 검색창을 비워 둔다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 41L)
        coEvery { deps.getDetail(41L) } returns Result.success(place)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(41L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        assertNull(vm.uiState.value.searchKeyword)
    }

    @Test
    fun `지도에서 상세를 열면 불러오기 전에 기존 검색어를 지운다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 43L)
        coEvery { deps.getDetail(43L) } returns Result.success(place)
        val vm = deps.viewModel()
        val region = requireNotNull(RegionOfficeLocationResolver.find("서울 중구"))
        vm.onIntent(HomeIntent.RegionSearchRequested(region, listOf(summary(1))))

        vm.onIntent(HomeIntent.PlaceClicked(43L, HomeDetailOrigin.Map))
        runCurrent()

        assertNull(vm.uiState.value.searchKeyword)
    }

    @Test
    fun `목록에서 연 상세는 검색창에 장소 이름을 둔다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 42L)
        coEvery { deps.getDetail(42L) } returns Result.success(place)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(42L, HomeDetailOrigin.List))
        advanceUntilIdle()

        assertEquals(place.name, vm.uiState.value.searchKeyword)
    }

    @Test
    fun `다음 페이지는 중복 id를 뺀다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val firstPage = CursorPage(listOf(summary(1), summary(2)), true, "next", 3)
        val nextPage = CursorPage(listOf(summary(2), summary(3)), false, null, null)
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(firstPage)
        coEvery { deps.refreshPlaces(query(), "next", 20) } returns Result.success(nextPage)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.ListEndReached)
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L, 3L), vm.uiState.value.places.map { it.id })
        assertFalse(vm.uiState.value.hasNextPage)
    }

    @Test
    fun `첫 페이지 응답만 목록 세대를 올리고 조회 중과 페이지 추가는 올리지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val initialPage = CursorPage(listOf(summary(1)), false, null, 1)
        val response = CompletableDeferred<Result<CursorPage<PlaceSummary>>>()
        val changedPage = CursorPage(listOf(summary(10), summary(11)), true, "next", 3)
        val nextPage = CursorPage(listOf(summary(12)), false, null, null)
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(initialPage)
        coEvery { deps.getPlaces(query(2.0), null, 20) } coAnswers { response.await() }
        coEvery { deps.refreshPlaces(query(2.0), "next", 20) } returns Result.success(nextPage)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()
        val initialGeneration = vm.uiState.value.placeListGeneration

        vm.onIntent(HomeIntent.ResearchClicked(query(2.0)))
        runCurrent()
        assertEquals(initialGeneration, vm.uiState.value.placeListGeneration)

        response.complete(Result.success(changedPage))
        advanceUntilIdle()
        assertEquals(initialGeneration + 1, vm.uiState.value.placeListGeneration)
        assertEquals(changedPage.items, vm.uiState.value.places)

        vm.onIntent(HomeIntent.ListEndReached)
        advanceUntilIdle()
        assertEquals(initialGeneration + 1, vm.uiState.value.placeListGeneration)
        assertEquals(listOf(10L, 11L, 12L), vm.uiState.value.places.map(PlaceSummary::id))
        coVerify(exactly = 1) { deps.getPlaces(query(2.0), null, 20) }
        coVerify(exactly = 0) { deps.refreshPlaces(any(), null, any()) }
    }

    @Test
    fun `새 화면 영역 결과가 먼저 보낸 요청보다 우선한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val older = CompletableDeferred<Result<CursorPage<PlaceSummary>>>()
        coEvery { deps.getPlaces(query(), null, 20) } coAnswers { withContext(NonCancellable) { older.await() } }
        coEvery { deps.getPlaces(query(2.0), null, 20) } returns Result.success(
            CursorPage(listOf(summary(2)), false, null, 1),
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ViewportSettled(query()))
        runCurrent()
        vm.onIntent(HomeIntent.ResearchClicked(query(2.0)))
        advanceUntilIdle()
        older.complete(Result.success(CursorPage(listOf(summary(1)), false, null, 1)))
        advanceUntilIdle()

        assertEquals(listOf(2L), vm.uiState.value.places.map { it.id })
        assertEquals(query(2.0), vm.uiState.value.searchedQuery)
        assertEquals(1, vm.uiState.value.placeListGeneration)
    }

    @Test
    fun `이전 영역의 늦은 다음 페이지는 새 첫 페이지에 섞이지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val olderPage = CompletableDeferred<Result<CursorPage<PlaceSummary>>>()
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(CursorPage(listOf(summary(1)), true, "next", 2))
        coEvery { deps.refreshPlaces(query(), "next", 20) } coAnswers {
            withContext(NonCancellable) { olderPage.await() }
        }
        coEvery { deps.getPlaces(query(2.0), null, 20) } returns Result.success(CursorPage(listOf(summary(2)), false, null, 1))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.ListEndReached)
        runCurrent()

        vm.onIntent(HomeIntent.ResearchClicked(query(2.0)))
        runCurrent()
        olderPage.complete(Result.success(CursorPage(listOf(summary(3)), true, "stale", null)))
        advanceUntilIdle()

        assertEquals(listOf(2L), vm.uiState.value.places.map(PlaceSummary::id))
        assertEquals(query(2.0), vm.uiState.value.searchedQuery)
        assertFalse(vm.uiState.value.hasNextPage)
        assertFalse(vm.uiState.value.isNextPageLoading)
        assertNull(vm.uiState.value.nextCursor)
        coVerify(exactly = 1) { deps.refreshPlaces(query(), "next", 20) }
    }

    @Test
    fun `성공한 빈 목록과 첫 로드 실패를 구분한다`() = runTest(dispatcher) {
        val emptyDeps = Dependencies()
        val emptyPage = CursorPage<PlaceSummary>(emptyList(), false, null, 0)
        coEvery { emptyDeps.getPlaces(query(), null, 20) } returns Result.success(emptyPage)
        val emptyVm = emptyDeps.viewModel()
        emptyVm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()
        assertEquals(HomeListState.Empty, emptyVm.uiState.value.listState)

        val failedDeps = Dependencies()
        coEvery { failedDeps.getPlaces(query(), null, 20) } returns Result.failure(IllegalStateException("failure"))
        val failedVm = failedDeps.viewModel()
        failedVm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()
        assertEquals(HomeListState.InitialError, failedVm.uiState.value.listState)
        assertEquals(0, failedVm.uiState.value.placeListGeneration)
    }

    @Test
    fun `검색을 다시 요청하면 실패한 같은 영역을 다시 조회한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val page = CursorPage(listOf(summary(1)), false, null, 1)
        coEvery { deps.getPlaces(query(), null, 20) } returnsMany listOf(
            Result.failure(IllegalStateException("failure")),
            Result.success(page),
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()
        assertEquals(HomeListState.InitialError, vm.uiState.value.listState)

        vm.onIntent(HomeIntent.ProgrammaticSearchRequested(query()))
        advanceUntilIdle()

        assertEquals(HomeListState.Content, vm.uiState.value.listState)
        assertEquals(page.items, vm.uiState.value.places)
        coVerify(exactly = 2) { deps.getPlaces(query(), null, 20) }
    }

    @Test
    fun `갱신이 실패해도 이전 성공 데이터를 유지한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(
            CursorPage(listOf(summary(1)), false, null, 1),
        )
        coEvery { deps.getPlaces(query(2.0), null, 20) } returns Result.failure(IllegalStateException("failure"))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.ResearchClicked(query(2.0)))
        advanceUntilIdle()

        assertEquals(listOf(1L), vm.uiState.value.places.map { it.id })
        assertEquals(HomeListState.Content, vm.uiState.value.listState)
    }

    @Test
    fun `목록과 클러스터 조회가 함께 실패하면 오류를 한 번 알리고 지도 재검색을 허용한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val pageResult = CompletableDeferred<Result<CursorPage<PlaceSummary>>>()
        val clusterResult = CompletableDeferred<Result<PlaceMarkerClusters>>()
        coEvery { deps.getPlaces(query(), null, 20) } coAnswers { pageResult.await() }
        coEvery { deps.refreshClusters(query().expandedForMarkers()) } coAnswers { clusterResult.await() }
        val vm = deps.viewModel()

        vm.effect.test {
            vm.onIntent(HomeIntent.ViewportSettled(query()))
            runCurrent()
            coVerify(exactly = 1) { deps.getPlaces(query(), null, 20) }
            coVerify(exactly = 1) { deps.refreshClusters(query().expandedForMarkers()) }
            assertTrue(vm.uiState.value.isMarkersLoading)

            pageResult.complete(Result.failure(PlaceException.Network("목록을 불러오지 못했어요.")))
            clusterResult.complete(Result.failure(PlaceException.Network("지도를 불러오지 못했어요.")))
            advanceUntilIdle()

            assertEquals(HomeListState.InitialError, vm.uiState.value.listState)
            assertFalse(vm.uiState.value.isMarkersLoading)
            assertTrue(vm.uiState.value.isMapSearchDirty)
            assertEquals(HomeEffect.ShowSnackbar("목록을 불러오지 못했어요."), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `목록은 성공하고 클러스터만 실패하면 목록을 유지하고 지도 오류를 한 번 알린다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val page = CursorPage(listOf(summary(1)), false, null, 1)
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(page)
        coEvery { deps.refreshClusters(query().expandedForMarkers()) } returns Result.failure(PlaceException.Network("지도를 불러오지 못했어요."))
        val vm = deps.viewModel()

        vm.effect.test {
            vm.onIntent(HomeIntent.ViewportSettled(query()))
            advanceUntilIdle()

            assertEquals(HomeEffect.ShowSnackbar("지도를 불러오지 못했어요."), awaitItem())
            expectNoEvents()
        }

        assertEquals(page.items, vm.uiState.value.places)
        assertEquals(HomeListState.Content, vm.uiState.value.listState)
        assertFalse(vm.uiState.value.isMarkersLoading)
        assertTrue(vm.uiState.value.isMapSearchDirty)
        coVerify(exactly = 1) { deps.getPlaces(query(), null, 20) }
        coVerify(exactly = 1) { deps.refreshClusters(query().expandedForMarkers()) }
    }

    @Test
    fun `지도를 움직이면 다시 검색이 성공할 때까지 재검색 필요 상태를 유지한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val page = CursorPage(listOf(summary(1)), false, null, 1)
        coEvery { deps.getPlaces(query(), null, 20) } returnsMany listOf(
            Result.failure(IllegalStateException("offline")),
            Result.success(page),
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.MapGestured)
        vm.onIntent(HomeIntent.ResearchClicked(query()))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isMapSearchDirty)

        vm.onIntent(HomeIntent.ResearchClicked(query()))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isMapSearchDirty)
    }

    @Test
    fun `지도 화면에서 재검색하면 부분 목록을 연다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val page = CursorPage(listOf(summary(1)), false, null, 1)
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(page)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ResearchClicked(query()))

        assertEquals(HomeSurfaceState.PartialList, vm.uiState.value.surfaceState)
        advanceUntilIdle()
        assertEquals(HomeListState.Content, vm.uiState.value.listState)
    }

    @Test
    fun `지도와 부분 목록과 전체 목록 사이를 순서대로 오간다`() {
        val vm = Dependencies().viewModel()

        vm.onIntent(HomeIntent.ListOpenClicked)
        assertEquals(HomeSurfaceState.PartialList, vm.uiState.value.surfaceState)
        vm.onIntent(HomeIntent.ListSheetSettled(HomeSurfaceState.FullList))
        assertEquals(HomeSurfaceState.FullList, vm.uiState.value.surfaceState)
        vm.onIntent(HomeIntent.ListCollapseRequested)
        assertEquals(HomeSurfaceState.PartialList, vm.uiState.value.surfaceState)
        vm.onIntent(HomeIntent.ListCollapseRequested)
        assertEquals(HomeSurfaceState.Navigation, vm.uiState.value.surfaceState)
    }

    @Test
    fun `후기가 바뀔 때마다 새로고침 효과를 보낸다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()

        vm.effect.test {
            vm.onIntent(HomeIntent.ReviewUpdated)
            vm.onIntent(HomeIntent.ReviewUpdated)

            assertEquals(HomeEffect.RefreshReviews, awaitItem())
            assertEquals(HomeEffect.RefreshReviews, awaitItem())
        }
    }

    @Test
    fun `전체 목록에서 곧바로 숨김으로 끌면 지도 상태가 된다`() {
        val vm = Dependencies().viewModel()

        vm.onIntent(HomeIntent.ListSheetSettled(HomeSurfaceState.FullList))
        vm.onIntent(HomeIntent.ListSheetSettled(HomeSurfaceState.Navigation))

        assertEquals(HomeSurfaceState.Navigation, vm.uiState.value.surfaceState)
    }

    @Test
    fun `늦게 도착한 목록 시트 정착 이벤트는 열린 상세를 덮지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 40L)
        coEvery { deps.getDetail(40L) } returns Result.success(place)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(40L, HomeDetailOrigin.List))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.ListSheetSettled(HomeSurfaceState.Navigation))

        assertEquals(HomeSurfaceState.Detail, vm.uiState.value.surfaceState)
        assertEquals(40L, vm.uiState.value.selectedPlaceId)
        assertEquals(place, vm.uiState.value.selectedPlace)
        assertFalse(vm.uiState.value.isDetailLoading)
    }

    @Test
    fun `재가입 대기 계정으로 로그인하면 둘러보기를 유지하고 보호된 동작을 재개하지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        val rejoinAt = Instant.parse("2026-09-20T03:00:00Z")
        coEvery { deps.loginWithKakao("credential") } returns
            Result.success(LoginResult.WithdrawalLocked(reRegisterableAt = rejoinAt))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(10L, HomeDetailOrigin.Map))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingAction)
        assertFalse(vm.uiState.value.isLoginInProgress)
        assertFalse(vm.uiState.value.hasPendingRestore)
        assertEquals(rejoinAt, vm.uiState.value.withdrawalLockedUntil)
        coVerify(exactly = 0) { deps.getDetail(any()) }
        coVerify(exactly = 0) { deps.restoreWithKakao(any()) }

        vm.onIntent(HomeIntent.WithdrawalLockedDismissed)
        assertNull(vm.uiState.value.withdrawalLockedUntil)
    }

    @Test
    fun `복구 중 유예 기간이 끝났으면 복구 창을 닫고 동작을 재개하지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        val rejoinAt = Instant.parse("2026-09-20T03:00:00Z")
        coEvery { deps.loginWithKakao("credential") } returns Result.success(
            LoginResult.WithdrawalPending(withdrawalRequestedAt = null, recoverableUntil = null),
        )
        coEvery { deps.restoreWithKakao("credential") } returns
            Result.success(AccountRestoreResult.WithdrawalLocked(reRegisterableAt = rejoinAt))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(10L, HomeDetailOrigin.Map))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.AccountRestoreClicked)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.hasPendingRestore)
        assertFalse(vm.uiState.value.isRestoreInProgress)
        assertNull(vm.uiState.value.pendingAction)
        assertEquals(rejoinAt, vm.uiState.value.withdrawalLockedUntil)
        coVerify(exactly = 0) { deps.getDetail(any()) }

        vm.onIntent(HomeIntent.AccountRestoreClicked)
        advanceUntilIdle()
        coVerify(exactly = 1) { deps.restoreWithKakao(any()) }
    }

    @Test
    fun `재가입 대기 계정의 날짜를 쓸 수 없으면 날짜를 불러오지 못했다는 문구를 보여준다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns
            Result.success(LoginResult.WithdrawalLocked(reRegisterableAt = null))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.MyPageClicked)
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
            advanceUntilIdle()

            assertEquals(HomeEffect.ShowSnackbar("재가입 가능 날짜를 불러오지 못했어요."), awaitItem())
            assertNull(vm.uiState.value.pendingAction)
            assertNull(vm.uiState.value.withdrawalLockedUntil)
            expectNoEvents()
        }
    }

    @Test
    fun `로그인 후 둘러보기 중이던 상세 열기를 정확히 한 번 재개한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns Result.success(LoginResult.Success(isOnboarded = true, nickname = "로디"))
        coEvery { deps.authSession() } returnsMany listOf(
            AuthSession(false, false),
            AuthSession(true, true),
        )
        coEvery { deps.getDetail(10L) } returns Result.success(HomePreviewData.courseDetail.copy(id = 10L))
        coEvery { deps.getRoute(any<PlaceDetail>()) } returns
            Result.failure(IllegalStateException("route unavailable"))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(10L, HomeDetailOrigin.Map))
        advanceUntilIdle()
        assertEquals(PendingHomeAction.OpenDetail(10L, HomeDetailOrigin.Map), vm.uiState.value.pendingAction)

        vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingAction)
        assertEquals(10L, vm.uiState.value.selectedPlaceId)
        coVerify(exactly = 1) { deps.getDetail(10L) }
    }

    @Test
    fun `검색은 로그인 흐름을 열고 기존 회원 로그인 후 검색으로 이동한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns Result.success(LoginResult.Success(isOnboarded = true, nickname = "로디"))
        val vm = deps.viewModel()
        val origin = GeoPoint(37.5, 126.9)

        vm.onIntent(HomeIntent.SearchClicked(origin))
        advanceUntilIdle()
        assertEquals(PendingHomeAction.OpenSearch(origin), vm.uiState.value.pendingAction)

        vm.effect.test {
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
            advanceUntilIdle()

            assertEquals(HomeEffect.NavigateSearch(origin), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `둘러보기 중 코스 등록은 기존 로그인 확인을 거쳐 로그인 후 재개한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns Result.success(LoginResult.Success(isOnboarded = true, nickname = "로디"))
        coEvery { deps.authSession() } returnsMany listOf(
            AuthSession(false, false),
            AuthSession(true, true),
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.RegisterClicked)
        advanceUntilIdle()

        assertEquals(PendingHomeAction.OpenCourseRegistration, vm.uiState.value.pendingAction)
        vm.effect.test {
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
            advanceUntilIdle()

            assertEquals(HomeEffect.NavigateCourseRegistration, awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `온보딩을 마치지 않은 둘러보기 사용자는 대기 동작을 재개하지 않고 가입으로 이동한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns
            Result.success(LoginResult.Success(isOnboarded = false, nickname = "로디"))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.MyPageClicked)
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
            advanceUntilIdle()

            assertEquals(HomeEffect.NavigateGuestSignUp, awaitItem())
            assertNull(vm.uiState.value.pendingAction)
            expectNoEvents()
        }
    }

    @Test
    fun `탈퇴 유예 계정은 복구를 누르면 보관한 인증 정보로 한 번 복구한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns Result.success(
            LoginResult.WithdrawalPending(
                withdrawalRequestedAt = Instant.parse("2026-07-13T00:00:00Z"),
                recoverableUntil = Instant.parse("2026-07-16T00:00:00Z"),
            ),
        )
        coEvery { deps.restoreWithKakao("credential") } returns Result.success(
            AccountRestoreResult.Restored(isOnboarded = true, nickname = "로디"),
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.MyPageClicked)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
        advanceUntilIdle()

        assertTrue(vm.uiState.value.hasPendingRestore)
        vm.onIntent(HomeIntent.AccountRestoreClicked)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.hasPendingRestore)
        assertNull(vm.uiState.value.pendingAction)
        coVerify(exactly = 1) { deps.restoreWithKakao("credential") }
    }

    @Test
    fun `온보딩을 마치지 않은 계정을 복구하면 가입으로 이동한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("credential") } returns Result.success(
            LoginResult.WithdrawalPending(withdrawalRequestedAt = null, recoverableUntil = null),
        )
        coEvery { deps.restoreWithKakao("credential") } returns Result.success(
            AccountRestoreResult.Restored(isOnboarded = false, nickname = "로디"),
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.MyPageClicked)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.KakaoLoginSucceeded("credential"))
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.AccountRestoreClicked)
            advanceUntilIdle()

            assertEquals(HomeEffect.NavigateGuestSignUp, awaitItem())
            assertNull(vm.uiState.value.pendingAction)
            expectNoEvents()
        }
    }

    @Test
    fun `목록에서 끌어 닫으면 코스 상세를 지우고 항상 지도로 돌아간다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.courseDetail.copy(id = 30L)
        val route = RouteResult(
            points = listOf(GeoPoint(37.5, 126.9), GeoPoint(37.6, 127.0)),
            isRealRoute = true,
        )
        coEvery { deps.getDetail(30L) } returns Result.success(place)
        coEvery { deps.getRoute(place) } returns Result.success(route)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(30L, HomeDetailOrigin.List))
        advanceUntilIdle()
        assertEquals(route, vm.uiState.value.selectedRoute)

        vm.onIntent(HomeIntent.DetailDragDismissed)

        assertEquals(HomeSurfaceState.Navigation, vm.uiState.value.surfaceState)
        assertNull(vm.uiState.value.selectedPlaceId)
        assertNull(vm.uiState.value.selectedPlace)
        assertNull(vm.uiState.value.selectedRoute)
        assertNull(vm.uiState.value.detailOrigin)
        assertFalse(vm.uiState.value.isDetailLoading)
        assertFalse(vm.uiState.value.isRouting)
        assertFalse(vm.uiState.value.isBookmarkUpdating)
    }

    @Test
    fun `끌어 닫으면 주차장 상세 로딩을 취소하고 선택을 지운다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val detailResult = CompletableDeferred<Result<PlaceDetail>>()
        var detailRequestCancelled = false
        coEvery { deps.getDetail(31L) } coAnswers {
            try {
                detailResult.await()
            } catch (error: CancellationException) {
                detailRequestCancelled = true
                throw error
            }
        }
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.PlaceClicked(31L, HomeDetailOrigin.List))
        runCurrent()
        assertTrue(vm.uiState.value.isDetailLoading)

        vm.onIntent(HomeIntent.DetailDragDismissed)
        runCurrent()

        assertEquals(HomeSurfaceState.Navigation, vm.uiState.value.surfaceState)
        assertNull(vm.uiState.value.selectedPlaceId)
        assertNull(vm.uiState.value.selectedPlace)
        assertNull(vm.uiState.value.detailOrigin)
        assertFalse(vm.uiState.value.isDetailLoading)
        assertTrue(detailRequestCancelled)
    }

    @Test
    fun `끌어 닫으면 주차장 북마크 갱신 상태를 지운다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 32L, isBookmarked = false)
        val bookmarkResult = CompletableDeferred<Result<Unit>>()
        coEvery { deps.getDetail(32L) } returns Result.success(place)
        coEvery { deps.setBookmark(place, true) } coAnswers { bookmarkResult.await() }
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(32L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.BookmarkClicked)
        runCurrent()
        assertTrue(vm.uiState.value.isBookmarkUpdating)

        vm.onIntent(HomeIntent.DetailDragDismissed)

        assertEquals(HomeSurfaceState.Navigation, vm.uiState.value.surfaceState)
        assertNull(vm.uiState.value.selectedPlaceId)
        assertNull(vm.uiState.value.selectedPlace)
        assertFalse(vm.uiState.value.isBookmarkUpdating)

        bookmarkResult.complete(Result.success(Unit))
        advanceUntilIdle()
        assertNull(vm.uiState.value.selectedPlace)
    }

    @Test
    fun `목록에서 일반적으로 닫으면 부분 목록으로 돌아간다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 33L)
        coEvery { deps.getDetail(33L) } returns Result.success(place)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(33L, HomeDetailOrigin.List))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.DetailDismissed)

        assertEquals(HomeSurfaceState.PartialList, vm.uiState.value.surfaceState)
        assertNull(vm.uiState.value.selectedPlaceId)
        assertNull(vm.uiState.value.selectedPlace)
        assertNull(vm.uiState.value.detailOrigin)
    }

    @Test
    fun `북마크 상태는 서버가 성공한 뒤에만 바뀐다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 20L, isBookmarked = false, bookmarkCount = 4)
        coEvery { deps.getDetail(20L) } returns Result.success(place)
        coEvery { deps.setBookmark(place, true) } returns Result.success(Unit)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(20L, HomeDetailOrigin.List))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.BookmarkClicked)
        advanceUntilIdle()

        assertTrue(requireNotNull(vm.uiState.value.selectedPlace).isBookmarked)
        assertEquals(5, vm.uiState.value.selectedPlace?.bookmarkCount)
    }

    @Test
    fun `북마크가 실패하면 화면 상태를 유지한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 20L, isBookmarked = false, bookmarkCount = 4)
        coEvery { deps.getDetail(20L) } returns Result.success(place)
        coEvery { deps.setBookmark(place, true) } returns Result.failure(IllegalStateException("failure"))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(20L, HomeDetailOrigin.List))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.BookmarkClicked)
        advanceUntilIdle()

        assertFalse(requireNotNull(vm.uiState.value.selectedPlace).isBookmarked)
        assertEquals(4, vm.uiState.value.selectedPlace?.bookmarkCount)
    }

    @Test
    fun `필터는 여러 카테고리의 태그를 함께 유지하고 한 번에 저장한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.setPlaceFilter(any()) } returns Result.success(Unit)
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.ALL))
        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.URBAN_BASICS))
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.INTERSECTION))
        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.PARKING))
        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.URBAN_BASICS))
        vm.onIntent(HomeIntent.FilterApplyClicked)
        advanceUntilIdle()

        assertEquals(
            setOf(
                PracticeType.STRAIGHT,
                PracticeType.LEFT_RIGHT_TURN,
                PracticeType.LANE_CHANGE,
                PracticeType.INTERSECTION,
                PracticeType.PARKING,
            ),
            vm.uiState.value.selectedFilterPracticeTypes,
        )
        assertFalse(vm.uiState.value.isFilterSheetVisible)
        coVerify {
            deps.setPlaceFilter(
                setOf(
                    PracticeType.STRAIGHT,
                    PracticeType.LEFT_RIGHT_TURN,
                    PracticeType.LANE_CHANGE,
                    PracticeType.INTERSECTION,
                    PracticeType.PARKING,
                ),
            )
        }
    }

    @Test
    fun `활성 카테고리를 다시 누르면 카테고리만 해제하고 고른 연습 유형은 유지한다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.BASIC_DRIVING))

        assertNull(vm.uiState.value.activeFilterCategory)
        assertEquals(setOf(PracticeType.STRAIGHT), vm.uiState.value.selectedFilterPracticeTypes)
    }

    @Test
    fun `주차를 두 번 누르면 태그를 빼고 활성 카테고리를 해제한다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.PARKING))
        assertEquals(FilterCategory.PARKING, vm.uiState.value.activeFilterCategory)
        assertEquals(setOf(PracticeType.PARKING), vm.uiState.value.selectedFilterPracticeTypes)

        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.PARKING))

        assertNull(vm.uiState.value.activeFilterCategory)
        assertTrue(vm.uiState.value.selectedFilterPracticeTypes.isEmpty())
    }

    @Test
    fun `주차에서 다른 카테고리로 옮기면 태그는 유지하고 새 카테고리만 활성화한다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.PARKING))
        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.ROAD_FLOW))
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.MERGING))

        assertEquals(FilterCategory.ROAD_FLOW, vm.uiState.value.activeFilterCategory)
        assertEquals(
            setOf(PracticeType.PARKING, PracticeType.MERGING),
            vm.uiState.value.selectedFilterPracticeTypes,
        )
    }

    @Test
    fun `초기화하면 기본 주행 카테고리를 활성화하고 필터 태그를 모두 지운다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.PARKING))
        vm.onIntent(HomeIntent.FilterCategorySelected(FilterCategory.ROAD_FLOW))
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.MERGING))
        vm.onIntent(HomeIntent.FilterResetClicked)

        assertEquals(FilterCategory.BASIC_DRIVING, vm.uiState.value.activeFilterCategory)
        assertTrue(vm.uiState.value.selectedFilterPracticeTypes.isEmpty())
    }

    @Test
    fun `필터 저장 중에는 중복 적용과 초기화와 닫기를 무시한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val saveResult = CompletableDeferred<Result<Unit>>()
        coEvery { deps.setPlaceFilter(setOf(PracticeType.STRAIGHT)) } coAnswers { saveResult.await() }
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        vm.onIntent(HomeIntent.FilterApplyClicked)
        runCurrent()
        vm.onIntent(HomeIntent.FilterApplyClicked)
        vm.onIntent(HomeIntent.FilterResetClicked)
        vm.onIntent(HomeIntent.FilterDismissed)

        assertTrue(vm.uiState.value.isFilterSaving)
        assertTrue(vm.uiState.value.isFilterSheetVisible)
        assertEquals(setOf(PracticeType.STRAIGHT), vm.uiState.value.selectedFilterPracticeTypes)
        assertTrue(vm.uiState.value.appliedFilterPracticeTypes.isEmpty())
        coVerify(exactly = 1) { deps.setPlaceFilter(setOf(PracticeType.STRAIGHT)) }

        saveResult.complete(Result.success(Unit))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isFilterSaving)
        assertFalse(vm.uiState.value.isFilterSheetVisible)
        assertEquals(setOf(PracticeType.STRAIGHT), vm.uiState.value.appliedFilterPracticeTypes)
    }

    @Test
    fun `빈 목록에서 더 많은 코스 둘러보기를 누르면 적용한 필터를 풀고 저장한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.getPlaceFilter() } returns Result.success(setOf(PracticeType.PARKING))
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.EmptyListBrowseMoreClicked)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.appliedFilterPracticeTypes.isEmpty())
        assertTrue(vm.uiState.value.selectedFilterPracticeTypes.isEmpty())
        coVerify(exactly = 1) { deps.setPlaceFilter(emptySet()) }
    }

    @Test
    fun `적용한 필터가 없으면 더 많은 코스 둘러보기는 저장하지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.EmptyListBrowseMoreClicked)
        advanceUntilIdle()

        coVerify(exactly = 0) { deps.setPlaceFilter(any()) }
    }

    @Test
    fun `필터 시트를 닫으면 저장하지 않은 변경을 버리고 적용 필터를 복원한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val saved = setOf(PracticeType.PARKING)
        coEvery { deps.getPlaceFilter() } returns Result.success(saved)
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        assertEquals(saved + PracticeType.STRAIGHT, vm.uiState.value.selectedFilterPracticeTypes)
        assertEquals(saved, vm.uiState.value.appliedFilterPracticeTypes)
        vm.onIntent(HomeIntent.FilterDismissed)

        assertFalse(vm.uiState.value.isFilterSheetVisible)
        assertEquals(saved, vm.uiState.value.selectedFilterPracticeTypes)
        vm.onIntent(HomeIntent.FilterOpened)
        assertEquals(saved, vm.uiState.value.selectedFilterPracticeTypes)
        coVerify(exactly = 0) { deps.setPlaceFilter(any()) }
    }

    @Test
    fun `필터 저장이 실패하면 적용 상태를 유지하고 같은 선택을 재시도한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val selected = setOf(PracticeType.STRAIGHT)
        coEvery { deps.setPlaceFilter(selected) } returnsMany listOf(
            Result.failure(IllegalStateException("저장 실패")),
            Result.success(Unit),
        )
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.FilterOpened)
            vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
            vm.onIntent(HomeIntent.FilterApplyClicked)
            advanceUntilIdle()

            assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
            assertTrue(vm.uiState.value.isFilterSheetVisible)
            assertFalse(vm.uiState.value.isFilterSaving)
            assertTrue(vm.uiState.value.appliedFilterPracticeTypes.isEmpty())
            assertEquals(selected, vm.uiState.value.selectedFilterPracticeTypes)

            vm.onIntent(HomeIntent.FilterApplyClicked)
            advanceUntilIdle()

            expectNoEvents()
        }
        assertFalse(vm.uiState.value.isFilterSheetVisible)
        assertEquals(selected, vm.uiState.value.appliedFilterPracticeTypes)
        coVerify(exactly = 2) { deps.setPlaceFilter(selected) }
    }

    @Test
    fun `저장 필터를 복원한 뒤 처음 목록과 클러스터를 같은 조건으로 조회한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val saved = setOf(PracticeType.PARKING, PracticeType.MERGING)
        val restoredQuery = query().copy(practiceTypes = saved)
        val filters = CompletableDeferred<Result<Set<PracticeType>>>()
        coEvery { deps.getPlaceFilter() } coAnswers { filters.await() }
        coEvery { deps.getPlaces(restoredQuery, null, 20) } returns Result.success(CursorPage(listOf(summary(1)), false, null, 1))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.ViewportSettled(query()))
        runCurrent()
        coVerify(exactly = 0) { deps.getPlaces(any(), any(), any()) }
        coVerify(exactly = 0) { deps.refreshClusters(any()) }

        filters.complete(Result.success(saved))
        advanceUntilIdle()

        assertEquals(saved, vm.uiState.value.appliedFilterPracticeTypes)
        assertEquals(saved, vm.uiState.value.selectedFilterPracticeTypes)
        assertEquals(restoredQuery, vm.uiState.value.searchedQuery)
        coVerify(exactly = 1) { deps.getPlaces(restoredQuery, null, 20) }
        coVerify(exactly = 1) { deps.refreshClusters(restoredQuery.expandedForMarkers()) }
    }

    @Test
    fun `새 필터 조회가 실패하면 이전 필터의 목록을 대신 보여주지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val filtered = query().copy(practiceTypes = setOf(PracticeType.STRAIGHT))
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(CursorPage(listOf(summary(1)), false, null, 1))
        coEvery { deps.getPlaces(filtered, null, 20) } returns Result.failure(IllegalStateException("오프라인"))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        vm.onIntent(HomeIntent.FilterApplyClicked)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.places.isEmpty())
        assertEquals(HomeListState.InitialError, vm.uiState.value.listState)
        assertEquals(filtered.practiceTypes, vm.uiState.value.appliedFilterPracticeTypes)
        assertFalse(vm.uiState.value.hasNextPage)
        assertNull(vm.uiState.value.nextCursor)
        coVerify(exactly = 1) { deps.getPlaces(filtered, null, 20) }
        coVerify(exactly = 1) { deps.refreshClusters(filtered.expandedForMarkers()) }
    }

    @Test
    fun `목록 조회가 실패해도 마커는 받은 필터 기준으로 유지하거나 비운다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val straight = query().copy(practiceTypes = setOf(PracticeType.STRAIGHT))
        val unfilteredMarkers = PlaceMarkerClusters(listOf(coordinate(1)), emptyList())
        val straightMarkers = PlaceMarkerClusters(listOf(coordinate(2)), emptyList())
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(CursorPage(listOf(summary(1)), false, null, 1))
        coEvery { deps.getPlaces(straight, null, 20) } returns Result.failure(IllegalStateException("오프라인"))
        coEvery { deps.refreshClusters(query().expandedForMarkers()) } returnsMany listOf(
            Result.success(unfilteredMarkers),
            Result.failure(PlaceException.Network("지도를 불러오지 못했어요.")),
        )
        coEvery { deps.refreshClusters(straight.expandedForMarkers()) } returns Result.success(straightMarkers)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        vm.onIntent(HomeIntent.FilterApplyClicked)
        advanceUntilIdle()
        assertEquals(straightMarkers, vm.uiState.value.markerClusters)

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        vm.onIntent(HomeIntent.FilterApplyClicked)
        advanceUntilIdle()

        assertNull(vm.uiState.value.markerClusters)
        assertTrue(vm.uiState.value.coordinates.isEmpty())
    }

    @Test
    fun `이전 지도 영역의 늦은 클러스터 응답은 새 영역 마커를 덮지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val older = CompletableDeferred<Result<PlaceMarkerClusters>>()
        val recentMarkers = PlaceMarkerClusters(listOf(coordinate(2)), emptyList())
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(CursorPage(listOf(summary(1)), false, null, 1))
        coEvery { deps.getPlaces(query(2.0), null, 20) } returns Result.success(CursorPage(listOf(summary(2)), false, null, 1))
        coEvery { deps.refreshClusters(query().expandedForMarkers()) } coAnswers { withContext(NonCancellable) { older.await() } }
        coEvery { deps.refreshClusters(query(2.0).expandedForMarkers()) } returns Result.success(recentMarkers)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        runCurrent()

        vm.onIntent(HomeIntent.ResearchClicked(query(2.0)))
        runCurrent()
        assertEquals(recentMarkers, vm.uiState.value.markerClusters)
        older.complete(Result.success(PlaceMarkerClusters(listOf(coordinate(1)), emptyList())))
        advanceUntilIdle()

        assertEquals(recentMarkers, vm.uiState.value.markerClusters)
        assertEquals(listOf(2L), vm.uiState.value.coordinates.map(PlaceCoordinate::id))
        assertFalse(vm.uiState.value.isMarkersLoading)
        assertEquals(query(2.0), vm.uiState.value.searchedQuery)
    }

    @Test
    fun `필터를 적용하면 목록과 클러스터와 다음 페이지에 같은 연습 유형을 보낸다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val filtered = query().copy(practiceTypes = setOf(PracticeType.STRAIGHT))
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(CursorPage(listOf(summary(1)), false, null, 1))
        coEvery { deps.getPlaces(filtered, null, 20) } returns Result.success(CursorPage(listOf(summary(2)), true, "next", 2))
        coEvery { deps.refreshPlaces(filtered, "next", 20) } returns Result.success(CursorPage(listOf(summary(3)), false, null, null))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.ViewportSettled(query()))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.FilterOpened)
        vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
        vm.onIntent(HomeIntent.FilterApplyClicked)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.ListEndReached)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isFilterSheetVisible)
        assertEquals(setOf(PracticeType.STRAIGHT), vm.uiState.value.appliedFilterPracticeTypes)
        assertEquals(filtered, vm.uiState.value.searchedQuery)
        assertEquals(listOf(2L, 3L), vm.uiState.value.places.map { it.id })
        coVerify(exactly = 1) { deps.getPlaces(filtered, null, 20) }
        coVerify(exactly = 1) { deps.refreshClusters(filtered.expandedForMarkers()) }
        coVerify(exactly = 1) { deps.refreshPlaces(filtered, "next", 20) }
        coVerify(exactly = 0) { deps.refreshPlaces(any(), null, any()) }
    }

    @Test
    fun `둘러보기 사용자도 로그인 없이 필터를 저장하고 적용한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        val vm = deps.viewModel()
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.FilterOpened)
            vm.onIntent(HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.STRAIGHT))
            vm.onIntent(HomeIntent.FilterApplyClicked)
            advanceUntilIdle()

            expectNoEvents()
        }
        assertNull(vm.uiState.value.pendingAction)
        assertEquals(setOf(PracticeType.STRAIGHT), vm.uiState.value.appliedFilterPracticeTypes)
        assertFalse(vm.uiState.value.isFilterSheetVisible)
        coVerify(exactly = 1) { deps.setPlaceFilter(setOf(PracticeType.STRAIGHT)) }
        coVerify(exactly = 0) { deps.loginWithKakao(any()) }
        coVerify(exactly = 0) { deps.authSession() }
    }

    @Test
    fun `10분이 지나기 전에 돌아오면 로컬 세션으로 이어하기 다이얼로그를 보여준다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:09:59Z"))
        coEvery { deps.getActiveSession() } returns activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isPracticeContinueDialogVisible)
        assertNull(vm.uiState.value.practicePrompt)
        coVerify(exactly = 1) { deps.getActiveSession() }
    }

    @Test
    fun `GPS로 도착이 확인되면 10분 전이어도 방문 확인을 보여준다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:03:00Z"))
        val session = activeSession(
            startedAt = Instant.parse("2026-08-15T00:00:00Z"),
            isArrivalConfirmed = true,
        )
        coEvery { deps.getActiveSession() } returns session
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
        assertEquals(session.placeId, vm.uiState.value.practicePrompt?.placeId)
    }

    @Test
    fun `측정하지 않는 세션은 10분 전에는 아무것도 보여주지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:05:00Z"))
        coEvery { deps.getActiveSession() } returns activeSession(
            startedAt = Instant.parse("2026-08-15T00:00:00Z"),
            isMeasured = false,
        )
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        // 알림 미허용으로 측정 자체가 없었던 세션은 "계속 측정할까요?"를 물을 이유가 없다.
        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
        assertNull(vm.uiState.value.practicePrompt)
    }

    @Test
    fun `측정하지 않는 세션은 10분이 지나면 방문 확인을 보여준다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(
            startedAt = Instant.parse("2026-08-15T00:00:00Z"),
            isMeasured = false,
        )
        coEvery { deps.getActiveSession() } returns session
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
        assertEquals(session.placeId, vm.uiState.value.practicePrompt?.placeId)
    }

    @Test
    fun `GPS로 도착이 확인되면 다녀왔어요에 인정 거리를 함께 보낸다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(
            startedAt = Instant.parse("2026-08-15T00:00:00Z"),
            practiceId = 108L,
            isArrivalConfirmed = true,
        )
        coEvery { deps.getActiveSession() } returns session
        every { deps.observeDrivingSession() } returns flowOf(
            DrivingSession(
                id = "driving-1",
                placeId = session.placeId,
                placeName = session.placeName,
                destination = GeoPoint(37.5, 127.0),
                plannedDistanceMeters = 1_000,
                startedAtEpochMillis = 0L,
                arrivedAtEpochMillis = 1_000L,
                traveledDistanceMeters = 412.0,
                status = DrivingSessionStatus.ARRIVED,
            ),
        )
        coEvery { deps.recordPracticeVisit(108L, 412) } returns Result.success(visitResult())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        coVerify(exactly = 1) { deps.recordPracticeVisit(108L, 412) }
    }

    @Test
    fun `정확히 10분이 지나면 방문 확인을 보여준다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns session
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
        assertEquals(session.placeId, vm.uiState.value.practicePrompt?.placeId)
        assertEquals(session.placeName, vm.uiState.value.practicePrompt?.placeName)
    }

    @Test
    fun `계속하기는 이른 다이얼로그를 숨기고 다음 복귀를 위해 세션을 유지한다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:05:00Z"))
        coEvery { deps.getActiveSession() } returns activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.PracticeContinueClicked)
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isPracticeContinueDialogVisible)
        coVerify(exactly = 2) { deps.getActiveSession() }
        coVerify(exactly = 0) { deps.clearActiveSession() }
    }

    @Test
    fun `그만하기는 로컬 세션만 지우고 연습 API는 호출하지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:05:00Z"))
        coEvery { deps.getActiveSession() } returns activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.PracticeStopClicked)
            advanceUntilIdle()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }

        assertNull(vm.uiState.value.activePracticeSession)
        assertNull(vm.uiState.value.practicePrompt)
        coVerify(exactly = 1) { deps.clearActiveSession() }
        coVerify(exactly = 0) { deps.registerPractice(any()) }
        coVerify(exactly = 0) { deps.recordPracticeVisit(any(), any()) }
    }

    @Test
    fun `세션이 진행 중일 때 다른 장소로 길찾기하면 전환하지 않고 이어하기 다이얼로그를 보여준다`() =
        runTest(dispatcher) {
            val deps = Dependencies(clockAt("2026-08-15T00:05:00Z"))
            val otherPlace = navigationPlace().copy(id = 20L, name = "다른 코스")
            coEvery { deps.getActiveSession() } returns activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
            coEvery { deps.getDetail(20L) } returns Result.success(otherPlace)
            val vm = deps.viewModel()
            vm.onIntent(HomeIntent.AppResumed)
            advanceUntilIdle()
            vm.onIntent(HomeIntent.PracticeContinueClicked)
            vm.onIntent(HomeIntent.PlaceClicked(20L, HomeDetailOrigin.Map))
            advanceUntilIdle()

            vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = true))
            advanceUntilIdle()

            assertTrue(vm.uiState.value.isPracticeContinueDialogVisible)
            assertEquals(27L, vm.uiState.value.activePracticeSession?.placeId)
            coVerify(exactly = 0) { deps.saveActiveSession(any()) }
            coVerify(exactly = 0) { deps.clearActiveSession() }
        }

    @Test
    fun `측정을 끝내고 장소를 바꾸면 이전 세션을 멈추고 새 세션을 시작한다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:05:00Z"))
        val otherPlace = navigationPlace().copy(id = 20L, name = "다른 코스")
        coEvery { deps.getActiveSession() } returns activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getDetail(20L) } returns Result.success(otherPlace)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.PracticeContinueClicked)
        vm.onIntent(HomeIntent.PlaceClicked(20L, HomeDetailOrigin.Map))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = true))
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.PracticeStopClicked)
            advanceUntilIdle()
            assertEquals(HomeEffect.LaunchKakaoMap(otherPlace), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
        assertEquals(20L, vm.uiState.value.activePracticeSession?.placeId)
        coVerify(exactly = 1) { deps.clearActiveSession() }
        coVerify(exactly = 1) { deps.saveActiveSession(any()) }
    }

    @Test
    fun `닫은 연습 확인은 다음 복귀에 다시 나오지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        coEvery { deps.getActiveSession() } returns activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()
        assertEquals(27L, vm.uiState.value.practicePrompt?.placeId)

        vm.onIntent(HomeIntent.PracticePromptDismissed)
        advanceUntilIdle()

        assertNull(vm.uiState.value.practicePrompt)
        coVerify(exactly = 1) { deps.clearActiveSession() }

        coEvery { deps.getActiveSession() } returns null
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertNull(vm.uiState.value.practicePrompt)
        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
    }

    @Test
    fun `첫 길찾기는 시스템 권한 전에 안내를 보여주고 연습을 등록하지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        every { deps.notificationRequested() } returns flowOf(false)
        coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        vm.onIntent(
            HomeIntent.NavigateClicked(
                kakaoMapInstalled = true,
                kakaoNaviInstalled = false,
                notificationPermissionGranted = false,
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isNotificationPermissionRationaleVisible)
        assertEquals(NaviApp.KAKAOMAP, vm.uiState.value.pendingPracticeNavigation?.app)
        coVerify(exactly = 0) { deps.registerPractice(any()) }
        coVerify(exactly = 0) { deps.saveActiveSession(any()) }
    }

    @Test
    fun `경로만 보기를 고르면 길찾기를 열고 다시 들어올 수 있게 측정하지 않는 세션을 저장한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val notificationRequested = MutableStateFlow(false)
        every { deps.notificationRequested() } returns notificationRequested
        coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = false))
            advanceUntilIdle()
            vm.onIntent(HomeIntent.NotificationPermissionRouteOnlyClicked)
            advanceUntilIdle()
            assertEquals(
                HomeEffect.LaunchKakaoMap(navigationPlace(), startDriving = false),
                awaitItem(),
            )
            cancelAndIgnoreRemainingEvents()
        }

        // 측정은 안 하지만, 10분 뒤 재진입 시 RV-01을 띄우려면 isMeasured=false 세션은 남아있어야 한다.
        assertFalse(vm.uiState.value.activePracticeSession?.isMeasured ?: true)
        assertFalse(vm.uiState.value.isPracticeContinueDialogVisible)
        assertFalse(vm.uiState.value.isNotificationPermissionRationaleVisible)
        coVerify(exactly = 1) { deps.saveActiveSession(any()) }
        coVerify(exactly = 0) { deps.markNotificationRequested() }

        vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = false))
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isNotificationPermissionRationaleVisible)
        assertEquals(NaviApp.KAKAOMAP, vm.uiState.value.pendingPracticeNavigation?.app)
        coVerify(exactly = 0) { deps.markNotificationRequested() }
    }

    @Test
    fun `알림 권한을 거부해도 길찾기를 열고 측정하지 않는 세션을 저장한다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val notificationRequested = MutableStateFlow(false)
        every { deps.notificationRequested() } returns notificationRequested
        coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = false))
            advanceUntilIdle()
            vm.onIntent(HomeIntent.NotificationPermissionAllowClicked)
            advanceUntilIdle()
            vm.onIntent(HomeIntent.NotificationPermissionResultReceived(granted = false))
            advanceUntilIdle()

            assertEquals(
                HomeEffect.LaunchKakaoMap(navigationPlace(), startDriving = false),
                awaitItem(),
            )
            cancelAndIgnoreRemainingEvents()
        }

        assertFalse(vm.uiState.value.activePracticeSession?.isMeasured ?: true)
        assertFalse(vm.uiState.value.isNotificationPermissionRationaleVisible)
        assertNull(vm.uiState.value.pendingPracticeNavigation)
        assertFalse(vm.uiState.value.isPracticeLaunchInProgress)
        coVerify(exactly = 1) { deps.saveActiveSession(any()) }
        coVerify(exactly = 1) { deps.markNotificationRequested() }
    }

    @Test
    fun `알림 권한을 허용하면 권한 콜백 뒤에 로컬 세션을 시작한다`() = runTest(dispatcher) {
        val start = Instant.parse("2026-08-15T00:00:00Z")
        val deps = Dependencies(Clock.fixed(start, ZoneOffset.UTC))
        val notificationRequested = MutableStateFlow(false)
        every { deps.notificationRequested() } returns notificationRequested
        coEvery { deps.markNotificationRequested() } coAnswers {
            notificationRequested.value = true
        }
        coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = false))
        advanceUntilIdle()

        vm.permissionEffect.test {
            vm.onIntent(HomeIntent.NotificationPermissionAllowClicked)
            advanceUntilIdle()
            assertEquals(HomePermissionEffect.RequestNotificationPermission, awaitItem())
            coVerify(exactly = 0) { deps.saveActiveSession(any()) }
            vm.onIntent(HomeIntent.NotificationPermissionResultReceived(granted = true))
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(start, vm.uiState.value.activePracticeSession?.startedAt)
        coVerify(exactly = 1) { deps.saveActiveSession(any()) }
        coVerify(exactly = 1) { deps.markNotificationRequested() }

        vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = true))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isNotificationPermissionRationaleVisible)
        assertNull(vm.uiState.value.pendingPracticeNavigation)
        coVerify(exactly = 1) { deps.markNotificationRequested() }
    }

    @Test
    fun `세션 저장이 실패하면 로컬 측정 없이 길찾기만 연다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
        coEvery { deps.saveActiveSession(any()) } throws IllegalStateException("저장 실패")
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = true, kakaoNaviInstalled = false, notificationPermissionGranted = true))
            advanceUntilIdle()

            assertEquals(
                HomeEffect.ShowSnackbar("연습 측정을 시작하지 못해 경로만 안내합니다."),
                awaitItem(),
            )
            assertEquals(
                HomeEffect.LaunchKakaoMap(navigationPlace(), startDriving = false),
                awaitItem(),
            )
            cancelAndIgnoreRemainingEvents()
        }

        assertNull(vm.uiState.value.activePracticeSession)
        assertNull(vm.uiState.value.pendingPracticeNavigation)
        coVerify(exactly = 3) { deps.saveActiveSession(any()) }
    }

    @Test
    fun `다녀왔어요가 성공하면 코스를 등록하고 방문을 기록한 뒤 후기 화면을 연다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(101L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.recordPracticeVisit(101L, any()) } returns Result.success(visitResult())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.PracticeVisitedAnswered)
            advanceUntilIdle()
            assertEquals(HomeEffect.OpenPracticeReview(session.placeId, session.placeName), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        assertNull(vm.uiState.value.activePracticeSession)
        coVerifyOrder {
            deps.registerPractice(session.placeId)
            deps.saveActiveSession(any())
            deps.recordPracticeVisit(101L, any())
            deps.saveActiveSession(any())
            deps.clearActiveSession()
        }
    }

    @Test
    fun `등록 후 세션 저장이 실패해도 바로 방문 기록을 이어간다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(104L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.saveActiveSession(any()) } throws IllegalStateException("저장 실패")
        coEvery { deps.recordPracticeVisit(104L, any()) } returns Result.success(visitResult())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        coVerify(exactly = 1) { deps.registerPractice(session.placeId) }
        coVerify(exactly = 1) { deps.recordPracticeVisit(104L, any()) }
        assertNull(vm.uiState.value.activePracticeSession)
    }

    @Test
    fun `세션 저장과 방문 기록이 모두 실패해도 등록한 id를 메모리에 유지한다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(106L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.saveActiveSession(any()) } throws IllegalStateException("저장 실패")
        coEvery { deps.recordPracticeVisit(106L, any()) } returnsMany listOf(
            Result.failure(IllegalStateException("방문 기록 실패")),
            Result.success(visitResult()),
        )
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        assertEquals(106L, vm.uiState.value.activePracticeSession?.practiceId)
        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        coVerify(exactly = 1) { deps.registerPractice(session.placeId) }
        coVerify(exactly = 2) { deps.recordPracticeVisit(106L, any()) }
        assertNull(vm.uiState.value.activePracticeSession)
    }

    @Test
    fun `방문 성공 후 일시적인 세션 정리 실패는 다시 시도한다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        var clearCalls = 0
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(105L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.recordPracticeVisit(105L, any()) } returns Result.success(visitResult())
        coEvery { deps.clearActiveSession() } coAnswers {
            clearCalls += 1
            if (clearCalls == 1) throw IllegalStateException("일시적인 저장 실패")
        }
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        assertEquals(2, clearCalls)
        assertNull(vm.uiState.value.activePracticeSession)
    }

    @Test
    fun `로컬 세션 정리가 계속 실패해도 완료 표시로 중복 방문을 막는다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val originalSession = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns originalSession
        coEvery { deps.registerPractice(originalSession.placeId) } returns Result.success(
            Practice(107L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.saveActiveSession(any()) } returns Unit
        coEvery { deps.recordPracticeVisit(107L, any()) } returns Result.success(visitResult())
        coEvery { deps.clearActiveSession() } throws IllegalStateException("정리 실패")
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        val completedSession = originalSession.copy(practiceId = 107L, isCompleted = true)
        coVerify(exactly = 1) { deps.saveActiveSession(completedSession) }
        assertNull(vm.uiState.value.activePracticeSession)
        coEvery { deps.getActiveSession() } returns completedSession
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertNull(vm.uiState.value.activePracticeSession)
        assertNull(vm.uiState.value.practicePrompt)
        coVerify(exactly = 1) { deps.recordPracticeVisit(107L, any()) }
    }

    @Test
    fun `방문 기록이 실패하면 등록한 id를 유지하고 다시 등록하지 않고 재시도한다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(101L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.recordPracticeVisit(101L, any()) } returnsMany listOf(
            Result.failure(IllegalStateException("실패")),
            Result.success(visitResult()),
        )
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()
        assertEquals(101L, vm.uiState.value.activePracticeSession?.practiceId)
        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        advanceUntilIdle()

        coVerify(exactly = 1) { deps.registerPractice(session.placeId) }
        coVerify(exactly = 2) { deps.recordPracticeVisit(101L, any()) }
        assertNull(vm.uiState.value.activePracticeSession)
    }

    @Test
    fun `주차장 방문은 후기 화면 없이 세션을 지운다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(
            startedAt = Instant.parse("2026-08-15T00:00:00Z"),
            placeType = PlaceType.PARKING,
        )
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(102L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.recordPracticeVisit(102L, any()) } returns Result.success(visitResult())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.effect.test {
            vm.onIntent(HomeIntent.PracticeVisitedAnswered)
            advanceUntilIdle()
            assertEquals(
                HomeEffect.ShowSnackbar("연습 기록에 추가되었습니다"),
                awaitItem(),
            )
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }

        assertNull(vm.uiState.value.activePracticeSession)
    }

    @Test
    fun `안 갔어요는 연습을 등록하고 미방문 사유 화면을 연다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(108L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()
        assertEquals(session.placeId, vm.uiState.value.practicePrompt?.placeId)

        vm.effect.test {
            vm.onIntent(HomeIntent.PracticeNotVisitedAnswered)
            advanceUntilIdle()
            assertEquals(HomeEffect.OpenPracticeSkipReason(108L), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        assertNull(vm.uiState.value.activePracticeSession)
        assertNull(vm.uiState.value.practicePrompt)
        coVerify(exactly = 1) { deps.registerPractice(session.placeId) }
        coVerify(exactly = 1) { deps.clearActiveSession() }
    }

    @Test
    fun `요청 중 다녀왔어요를 여러 번 눌러도 요청은 한 번만 보낸다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(startedAt = Instant.parse("2026-08-15T00:00:00Z"))
        val pendingVisit = CompletableDeferred<Result<PracticeVisitResult>>()
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.registerPractice(session.placeId) } returns Result.success(
            Practice(103L, com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED, 0, 0),
        )
        coEvery { deps.recordPracticeVisit(103L, any()) } coAnswers { pendingVisit.await() }
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        vm.onIntent(HomeIntent.PracticeVisitedAnswered)
        runCurrent()
        coVerify(exactly = 1) { deps.recordPracticeVisit(103L, any()) }
        pendingVisit.complete(Result.success(visitResult()))
        advanceUntilIdle()
    }

    @Test
    fun `둘러보기 중 앱으로 돌아와도 진행 중 세션을 읽지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        val vm = deps.viewModel()

        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()

        assertNull(vm.uiState.value.activePracticeSession)
        coVerify(exactly = 0) { deps.getActiveSession() }
    }

    @Test
    fun `설치 선택 화면은 로컬 연습 세션을 시작하지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()

        vm.onIntent(HomeIntent.NavigateClicked(kakaoMapInstalled = false, kakaoNaviInstalled = false, notificationPermissionGranted = false))
        advanceUntilIdle()

        coVerify(exactly = 0) { deps.saveActiveSession(any()) }
    }

    @Test
    fun `로그인 상태에서 위치가 준비되지 않은 검색은 막고 준비 후 원래 좌표와 메뉴 목적지만 전달한다`() = runTest(dispatcher) {
        val vm = Dependencies().viewModel()
        val point = GeoPoint(37.51, 127.32)
        vm.effect.test {
            vm.onIntent(HomeIntent.SearchClicked(null))
            assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
            vm.onIntent(HomeIntent.SearchClicked(point))
            assertEquals(HomeEffect.NavigateSearch(point), awaitItem())
            vm.onIntent(HomeIntent.RegisterClicked)
            assertEquals(HomeEffect.NavigateCourseRegistration, awaitItem())
            vm.onIntent(HomeIntent.MyPageClicked)
            assertEquals(HomeEffect.NavigateMyPage, awaitItem())
            expectNoEvents()
        }
        assertNull(vm.uiState.value.pendingAction)
    }

    @Test
    fun `홈에서 복구를 취소하면 늦게 누른 확인으로 인증 정보를 재사용하거나 원래 화면을 열지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        coEvery { deps.loginWithKakao("fixture") } returns Result.success(LoginResult.WithdrawalPending(null, null))
        val vm = deps.viewModel()
        vm.effect.test {
            vm.onIntent(HomeIntent.RegisterClicked)
            advanceUntilIdle()
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("fixture"))
            advanceUntilIdle()
            assertTrue(vm.uiState.value.hasPendingRestore)
            vm.onIntent(HomeIntent.AccountRestoreDismissed)
            vm.onIntent(HomeIntent.AccountRestoreClicked)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.hasPendingRestore)
            assertFalse(vm.uiState.value.isRestoreInProgress)
            assertFalse(vm.uiState.value.isLoginInProgress)
            assertNull(vm.uiState.value.pendingAction)
            coVerify(exactly = 0) { deps.restoreWithKakao(any()) }
            expectNoEvents()
        }
    }

    @Test
    fun `장소 상세를 불러오지 못하면 진입 지점별로 지도를 복원하고 실패한 장소로 이동하지 않는다`() = runTest(dispatcher) {
        for ((origin, expected) in listOf(HomeDetailOrigin.Map to HomeSurfaceState.Navigation,
            HomeDetailOrigin.List to HomeSurfaceState.PartialList)) {
            val deps = Dependencies()
            coEvery { deps.getDetail(31L) } returns Result.failure(java.io.IOException("offline"))
            val vm = deps.viewModel()
            vm.effect.test {
                vm.onIntent(HomeIntent.PlaceClicked(31L, origin))
                advanceUntilIdle()
                assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
                val state = vm.uiState.value
                assertEquals(expected, state.surfaceState)
                assertNull(state.selectedPlace)
                assertNull(state.selectedPlaceId)
                assertNull(state.detailOrigin)
                assertFalse(state.isDetailLoading)
                vm.onIntent(HomeIntent.NaviAppSelected(NaviApp.KAKAOMAP, true, true))
                advanceUntilIdle()
                expectNoEvents()
                coVerify(exactly = 0) { deps.setNaviAlways(any()) }
            }
        }
    }

    @Test
    fun `다음 목록 조회 실패 후 직전 커서를 유지하고 대기 중 중복 요청을 보내지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.getPlaces(query(), null, 20) } returns Result.success(CursorPage(listOf(summary(1)), true, "c2", 2))
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { deps.refreshPlaces(query(), "c2", 20) } coAnswers {
            release.await()
            Result.failure(java.io.IOException("offline"))
        }
        val vm = deps.viewModel()
        vm.effect.test {
            vm.onIntent(HomeIntent.ViewportSettled(query()))
            advanceUntilIdle()
            vm.onIntent(HomeIntent.ListEndReached)
            vm.onIntent(HomeIntent.ListEndReached)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isNextPageLoading)
            vm.onIntent(HomeIntent.ListEndReached)
            release.complete(Unit)
            advanceUntilIdle()
            assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
            coVerify(exactly = 1) { deps.refreshPlaces(query(), "c2", 20) }
            assertEquals("c2", vm.uiState.value.nextCursor)
            assertEquals(listOf(1L), vm.uiState.value.places.map { it.id })
            assertFalse(vm.uiState.value.isNextPageLoading)
            coEvery { deps.refreshPlaces(query(), "c2", 20) } returns Result.success(
                CursorPage(listOf(summary(2)), false, null, 2))
            vm.onIntent(HomeIntent.ListEndReached)
            advanceUntilIdle()
            assertEquals(listOf(1L, 2L), vm.uiState.value.places.map { it.id })
            assertFalse(vm.uiState.value.hasNextPage)
            expectNoEvents()
        }
    }

    @Test
    fun `로그인이 만료된 뒤 북마크하면 서버 변경 없이 인증 요청만 남긴다`() = runTest(dispatcher) {
        val deps = Dependencies()
        coEvery { deps.getDetail(19L) } returns Result.success(parkingNavigationPlace())
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
        advanceUntilIdle()
        coEvery { deps.authSession() } returns AuthSession(false, false)
        vm.onIntent(HomeIntent.BookmarkClicked)
        advanceUntilIdle()
        coVerify(exactly = 0) { deps.setBookmark(any(), any()) }
        assertEquals(PendingHomeAction.ToggleBookmark, vm.uiState.value.pendingAction)
        assertFalse(vm.uiState.value.isBookmarkUpdating)
    }

    @Test
    fun `설치 선택과 실행 선택을 구분하고 항상 사용을 고를 때만 앱 선택을 기억한다`() = runTest(dispatcher) {
        for (always in listOf(true, false)) {
            val deps = Dependencies()
            val place = navigationPlace()
            coEvery { deps.getDetail(place.id) } returns Result.success(place)
            val vm = deps.viewModel()
            vm.effect.test {
                vm.onIntent(HomeIntent.PlaceClicked(place.id, HomeDetailOrigin.Map))
                advanceUntilIdle()
                vm.onIntent(HomeIntent.NaviAppInstallSelected(NaviApp.KAKAONAVI))
                assertEquals(HomeEffect.OpenNaviInstallPage(NaviApp.KAKAONAVI), awaitItem())
                coVerify(exactly = 0) { deps.saveActiveSession(any()) }
                vm.onIntent(HomeIntent.NaviAppSelected(NaviApp.KAKAONAVI, always, true))
                advanceUntilIdle()
                coVerify(exactly = if (always) 1 else 0) { deps.setNaviAlways(NaviApp.KAKAONAVI) }
                assertEquals(HomeEffect.LaunchKakaoNavi(place), awaitItem())
                assertEquals(place.id, vm.uiState.value.activePracticeSession?.placeId)
                expectNoEvents()
            }
        }
    }



    @Test
    fun `이전 장소 북마크 실패가 현재 장소의 저장 표시를 해제하지 않고 취소 수는 음수가 되지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val a = HomePreviewData.parkingDetail.copy(id = 130, isBookmarked = false)
        val b = a.copy(id = 131, isBookmarked = true, bookmarkCount = 0)
        val old = CompletableDeferred<Result<Unit>>()
        val current = CompletableDeferred<Result<Unit>>()
        coEvery { deps.getDetail(a.id) } returns Result.success(a)
        coEvery { deps.getDetail(b.id) } returns Result.success(b)
        coEvery { deps.setBookmark(a, true) } coAnswers { old.await() }
        coEvery { deps.setBookmark(b, false) } coAnswers { current.await() }
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.BookmarkClicked)
        runCurrent()
        coVerify(exactly = 0) { deps.setBookmark(any(), any()) }
        for (place in listOf(a, b)) {
            vm.onIntent(HomeIntent.PlaceClicked(place.id, HomeDetailOrigin.List))
            runCurrent()
            vm.onIntent(HomeIntent.BookmarkClicked)
            runCurrent()
            assertTrue(vm.uiState.value.isBookmarkUpdating)
            vm.onIntent(HomeIntent.BookmarkClicked)
            runCurrent()
        }
        old.complete(Result.failure(IllegalStateException("이전 요청")))
        runCurrent()
        assertEquals(b, vm.uiState.value.selectedPlace)
        assertTrue(vm.uiState.value.isBookmarkUpdating)
        current.complete(Result.success(Unit))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isBookmarkUpdating)
        assertEquals(b.copy(isBookmarked = false), vm.uiState.value.selectedPlace)
        coVerify(exactly = 1) { deps.setBookmark(a, true) }
        coVerify(exactly = 1) { deps.setBookmark(b, false) }
    }

    @Test
    fun `세션 확인을 기다리는 중 두 번 북마크해도 서버 저장과 카운트 증가는 한 번이다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = HomePreviewData.parkingDetail.copy(id = 44, isBookmarked = false, bookmarkCount = 5)
        coEvery { deps.getDetail(place.id) } returns Result.success(place)
        coEvery { deps.setBookmark(place, true) } returns Result.success(Unit)
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(place.id, HomeDetailOrigin.Map))
        advanceUntilIdle()
        val auth = CompletableDeferred<AuthSession>()
        coEvery { deps.authSession() } coAnswers { auth.await() }
        repeat(2) {
            vm.onIntent(HomeIntent.BookmarkClicked)
            runCurrent()
        }
        coVerify(exactly = 0) { deps.setBookmark(any(), any()) }
        auth.complete(AuthSession(true, false))
        advanceUntilIdle()
        assertEquals(6, vm.uiState.value.selectedPlace?.bookmarkCount)
        coVerify(exactly = 1) { deps.setBookmark(place, true) }
    }

    @Test
    fun `세션이 만료되어 보류한 북마크는 재로그인 뒤 한 번 처리하고 팝업을 닫으면 대기 상태를 비운다`() = runTest(dispatcher) {
        val deps = Dependencies()
        val place = parkingNavigationPlace()
        coEvery { deps.getDetail(place.id) } returns Result.success(place)
        coEvery { deps.setBookmark(place, true) } returns Result.success(Unit)
        coEvery { deps.loginWithKakao("fixture") } returns Result.success(LoginResult.Success(isOnboarded = true, nickname = "연습"))
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.PlaceClicked(place.id, HomeDetailOrigin.List))
        advanceUntilIdle()
        coEvery { deps.authSession() } returns AuthSession(false, false)
        vm.onIntent(HomeIntent.BookmarkClicked)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.LoginDismissed)
        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.pendingAction)
        coVerify(exactly = 0) { deps.setBookmark(any(), any()) }
        vm.onIntent(HomeIntent.BookmarkClicked)
        advanceUntilIdle()
        coEvery { deps.authSession() } returns AuthSession(true, false)
        vm.onIntent(HomeIntent.KakaoLoginSucceeded("fixture"))
        advanceUntilIdle()
        assertTrue(requireNotNull(vm.uiState.value.selectedPlace).isBookmarked)
        assertEquals(null, vm.uiState.value.pendingAction)
        coVerify(exactly = 1) { deps.setBookmark(place, true) }
    }

    @Test
    fun `저장한 길찾기 앱을 우선하고 삭제된 앱은 남은 설치 앱으로 대체한다`() = runTest(dispatcher) {
        data class Case(val saved: NaviApp?, val map: Boolean, val navi: Boolean, val expected: NaviApp?)
        for (case in listOf(
            Case(NaviApp.KAKAOMAP, true, true, NaviApp.KAKAOMAP),
            Case(NaviApp.KAKAONAVI, true, true, NaviApp.KAKAONAVI),
            Case(NaviApp.KAKAOMAP, false, true, NaviApp.KAKAONAVI),
            Case(NaviApp.KAKAONAVI, true, false, NaviApp.KAKAOMAP),
            Case(null, true, true, null),
            Case(NaviApp.KAKAONAVI, false, false, null),
        )) {
            val deps = Dependencies()
            every { deps.notificationRequested() } returns flowOf(false)
            coEvery { deps.getNaviAlways() } returns case.saved
            coEvery { deps.getDetail(19L) } returns Result.success(navigationPlace())
            val vm = deps.viewModel()
            vm.onIntent(HomeIntent.PlaceClicked(19L, HomeDetailOrigin.Map))
            advanceUntilIdle()
            vm.effect.test {
                vm.onIntent(HomeIntent.NavigateClicked(case.map, case.navi, false))
                advanceUntilIdle()
                assertEquals(case.expected, vm.uiState.value.pendingPracticeNavigation?.app)
                if (case.expected == null) {
                    val expected = if (case.map) HomeEffect.ShowNaviPicker(navigationPlace())
                        else HomeEffect.ShowInstallNaviPicker(navigationPlace())
                    assertEquals(expected, awaitItem())
                } else assertTrue(vm.uiState.value.isNotificationPermissionRationaleVisible)
                expectNoEvents()
            }
            coVerify(exactly = 0) { deps.saveActiveSession(any()) }
        }
    }

    @Test
    fun `실패를 알린 뒤 취소한 인증 요청은 늦은 성공으로 코스 등록을 다시 열지 않는다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        val response = CompletableDeferred<Result<LoginResult>>()
        coEvery { deps.loginWithKakao("slow") } coAnswers { response.await() }
        coEvery { deps.loginWithKakao("offline") } returns Result.failure(java.io.IOException())
        val vm = deps.viewModel()
        vm.effect.test {
            vm.onIntent(HomeIntent.RegisterClicked)
            advanceUntilIdle()
            vm.onIntent(HomeIntent.KakaoLoginFailed("연결 실패"))
            advanceUntilIdle()
            assertEquals(HomeEffect.ShowSnackbar("연결 실패"), awaitItem())
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("offline"))
            advanceUntilIdle()
            assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
            assertFalse(vm.uiState.value.isLoginInProgress)
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("slow"))
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isLoginInProgress)
            vm.onIntent(HomeIntent.KakaoLoginSucceeded("slow"))
            vm.onIntent(HomeIntent.KakaoLoginFailed("사용자 취소"))
            response.complete(Result.success(LoginResult.Success(isOnboarded = true, nickname = "가")))
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingAction)
            assertFalse(vm.uiState.value.isLoginInProgress)
            expectNoEvents()
        }
        coVerify(exactly = 1) { deps.loginWithKakao("slow") }
    }

    @Test
    fun `계정 복구 실패 후 같은 창에서 재시도할 수 있고 응답 대기 중 추가 확인은 무시한다`() = runTest(dispatcher) {
        val deps = Dependencies(loggedIn = false)
        val response = CompletableDeferred<Result<AccountRestoreResult>>()
        coEvery { deps.loginWithKakao("local") } returns Result.success(LoginResult.WithdrawalPending(null, null))
        var attempts = 0
        coEvery { deps.restoreWithKakao("local") } coAnswers {
            if (++attempts == 1) Result.failure(java.io.IOException()) else response.await()
        }
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.RegisterClicked)
        advanceUntilIdle()
        vm.onIntent(HomeIntent.KakaoLoginSucceeded("local"))
        advanceUntilIdle()
        vm.effect.test {
            vm.onIntent(HomeIntent.AccountRestoreClicked)
            advanceUntilIdle()
            assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
            assertFalse(vm.uiState.value.isRestoreInProgress)
            assertTrue(vm.uiState.value.hasPendingRestore)
            vm.onIntent(HomeIntent.AccountRestoreClicked)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isRestoreInProgress)
            vm.onIntent(HomeIntent.AccountRestoreClicked)
            response.complete(Result.success(AccountRestoreResult.Restored(isOnboarded = true, nickname = "가")))
            advanceUntilIdle()
            assertEquals(HomeEffect.NavigateCourseRegistration, awaitItem())
            assertFalse(vm.uiState.value.hasPendingRestore)
            assertEquals(2, attempts)
            expectNoEvents()
        }
    }

    @Test
    fun `방문과 미방문 등록이 실패하면 선택을 다시 허용하고 기록과 정리를 먼저 하지 않는다`() = runTest(dispatcher) {
        for (answer in listOf(HomeIntent.PracticeVisitedAnswered, HomeIntent.PracticeNotVisitedAnswered)) {
            val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
            val session = activeSession(Instant.parse("2026-08-15T00:00:00Z"))
            val wait = CompletableDeferred<Result<Practice>>()
            coEvery { deps.getActiveSession() } returns session
            coEvery { deps.registerPractice(session.placeId) } coAnswers { wait.await() }
            val vm = deps.viewModel()
            vm.onIntent(HomeIntent.AppResumed)
            advanceUntilIdle()
            vm.effect.test {
                vm.onIntent(answer)
                advanceUntilIdle()
                assertTrue(vm.uiState.value.isPracticeActionInProgress)
                vm.onIntent(HomeIntent.PracticeNotVisitedAnswered)
                vm.onIntent(HomeIntent.PracticeVisitedAnswered)
                vm.onIntent(HomeIntent.PracticeStopClicked)
                wait.complete(Result.failure(java.io.IOException()))
                advanceUntilIdle()
                assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
                assertFalse(vm.uiState.value.isPracticeActionInProgress)
                assertEquals(session.placeId, vm.uiState.value.activePracticeSession?.placeId)
                expectNoEvents()
            }
            coVerify(exactly = 1) { deps.registerPractice(session.placeId) }
            coVerify(exactly = 0) { deps.recordPracticeVisit(any(), any()) }
            coVerify(exactly = 0) { deps.clearActiveSession() }
        }
    }

    @Test
    fun `인증 거리는 같은 장소의 유효 측정만 반올림하고 누락이나 다른 코스나 읽기 오류에는 보내지 않는다`() = runTest(dispatcher) {
        val session = activeSession(Instant.parse("2026-08-15T00:00:00Z"), practiceId = 77L, isArrivalConfirmed = true)
        val driving = DrivingSession("fixture", session.placeId, session.placeName, GeoPoint(37.5,127.0),
            1000, 0L, 1000L, 412.6, DrivingSessionStatus.ARRIVED)
        for ((samples, expected) in listOf(
            flowOf(driving) to 413,
            flowOf(driving.copy(placeId = 95)) to null,
            flowOf(null) to null,
            kotlinx.coroutines.flow.flow<DrivingSession?> { throw java.io.IOException() } to null,
        )) {
            val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
            coEvery { deps.getActiveSession() } returns session
            every { deps.observeDrivingSession() } returns samples
            val vm = deps.viewModel()
            vm.onIntent(HomeIntent.AppResumed)
            advanceUntilIdle()
            vm.onIntent(HomeIntent.PracticeVisitedAnswered)
            advanceUntilIdle()
            coVerify(exactly = 1) { deps.recordPracticeVisit(77L, expected) }
            coVerify(exactly = 0) { deps.registerPractice(any()) }
            assertNull(vm.uiState.value.activePracticeSession)
        }
    }

    @Test
    fun `미방문 정리에 실패하면 사유 화면을 열지 않고 기존 번호로 다시 시도한다`() = runTest(dispatcher) {
        val deps = Dependencies(clockAt("2026-08-15T00:10:00Z"))
        val session = activeSession(Instant.parse("2026-08-15T00:00:00Z"), practiceId = 84L)
        coEvery { deps.getActiveSession() } returns session
        coEvery { deps.clearActiveSession() } throws java.io.IOException()
        val vm = deps.viewModel()
        vm.onIntent(HomeIntent.AppResumed)
        advanceUntilIdle()
        vm.effect.test {
            vm.onIntent(HomeIntent.PracticeNotVisitedAnswered)
            advanceUntilIdle()
            assertTrue(awaitItem() is HomeEffect.ShowSnackbar)
            assertEquals(84L, vm.uiState.value.activePracticeSession?.practiceId)
            assertFalse(vm.uiState.value.isPracticeActionInProgress)
            coEvery { deps.clearActiveSession() } returns Unit
            vm.onIntent(HomeIntent.PracticeNotVisitedAnswered)
            advanceUntilIdle()
            assertEquals(HomeEffect.OpenPracticeSkipReason(84L), awaitItem())
            expectNoEvents()
        }
        coVerify(exactly = 0) { deps.registerPractice(any()) }
    }

}

private class Dependencies(
    val clock: Clock = Clock.fixed(Instant.parse("2026-08-15T00:00:00Z"), ZoneOffset.UTC),
    loggedIn: Boolean = true,
) {
    val getPlaceFilter = mockk<GetPlaceFilterUseCase>()
    val setPlaceFilter = mockk<SetPlaceFilterUseCase>()
    val refreshClusters = mockk<RefreshPlaceClustersUseCase>()
    val getPlaces = mockk<GetPlacesUseCase>()
    val refreshPlaces = mockk<RefreshPlacesUseCase>()
    val getDetail = mockk<GetPlaceDetailUseCase>()
    val setBookmark = mockk<SetPlaceBookmarkUseCase>()
    val getRoute = mockk<GetRouteUseCase>()
    val authSession = mockk<GetAuthSessionUseCase>()
    val loginWithKakao = mockk<LoginWithKakaoUseCase>()
    val restoreWithKakao = mockk<RestoreWithKakaoUseCase>()
    val getNaviAlways = mockk<GetNaviAlwaysUseCase>()
    val setNaviAlways = mockk<SetNaviAlwaysUseCase>()
    val registerPractice = mockk<RegisterPracticeUseCase>()
    val recordPracticeVisit = mockk<RecordPracticeVisitUseCase>()
    val getActiveSession = mockk<GetActivePracticeSessionUseCase>()
    val saveActiveSession = mockk<SaveActivePracticeSessionUseCase>()
    val clearActiveSession = mockk<ClearActivePracticeSessionUseCase>()
    val observeDrivingSession = mockk<ObserveDrivingSessionUseCase>()
    val notificationRequested = mockk<GetNotificationPermissionRequestedUseCase>()
    val markNotificationRequested = mockk<MarkNotificationPermissionRequestedUseCase>()

    init {
        coEvery { getPlaceFilter() } returns Result.success(emptySet())
        coEvery { setPlaceFilter(any()) } returns Result.success(Unit)
        coEvery { refreshClusters(any()) } returns Result.success(PlaceMarkerClusters(emptyList(), emptyList()))
        coEvery { refreshPlaces(any(), any(), any()) } returns Result.failure(IllegalStateException("offline"))
        coEvery { authSession() } returns AuthSession(loggedIn, false)
        coEvery { getNaviAlways() } returns null
        coEvery { setNaviAlways(any()) } returns Unit
        coEvery { registerPractice(any()) } returns Result.success(
            Practice(
                practiceId = 19L,
                status = com.dororong.rodi.core.domain.model.practice.PracticeStatus.PLANNED,
                visitCount = 0,
                requiredDistanceMeters = 0,
            ),
        )
        coEvery { recordPracticeVisit(any(), any()) } returns Result.success(visitResult())
        coEvery { getActiveSession() } returns null
        coEvery { saveActiveSession(any()) } returns Unit
        coEvery { clearActiveSession() } returns Unit
        every { observeDrivingSession() } returns flowOf(null)
        every { notificationRequested() } returns flowOf(true)
        coEvery { markNotificationRequested() } returns Unit
    }

    fun viewModel() = HomeViewModel(
        getPlaceFilterUseCase = getPlaceFilter,
        setPlaceFilterUseCase = setPlaceFilter,
        refreshPlaceClustersUseCase = refreshClusters,
        getPlacesUseCase = getPlaces,
        refreshPlacesUseCase = refreshPlaces,
        getPlaceDetailUseCase = getDetail,
        getRouteUseCase = getRoute,
        setPlaceBookmarkUseCase = setBookmark,
        getAuthSessionUseCase = authSession,
        loginWithKakaoUseCase = loginWithKakao,
        restoreWithKakaoUseCase = restoreWithKakao,
        getNaviAlwaysUseCase = getNaviAlways,
        setNaviAlwaysUseCase = setNaviAlways,
        registerPracticeUseCase = registerPractice,
        recordPracticeVisitUseCase = recordPracticeVisit,
        getActivePracticeSessionUseCase = getActiveSession,
        saveActivePracticeSessionUseCase = saveActiveSession,
        clearActivePracticeSessionUseCase = clearActiveSession,
        observeDrivingSessionUseCase = observeDrivingSession,
        markNotificationPermissionRequestedUseCase = markNotificationRequested,
        clock = clock,
    )
}

private fun query(offset: Double = 0.0) = PlaceViewportQuery(
    southWest = GeoPoint(37.0 + offset, 126.0 + offset),
    northEast = GeoPoint(38.0 + offset, 127.0 + offset),
    origin = GeoPoint(37.5 + offset, 126.5 + offset),
)

private fun activeSession(
    startedAt: Instant,
    placeType: PlaceType = PlaceType.COURSE,
    practiceId: Long? = null,
    isArrivalConfirmed: Boolean = false,
    isMeasured: Boolean = true,
) = ActivePracticeSession(
    placeId = 27L,
    placeName = "강남역 주변 코스",
    placeType = placeType,
    startedAt = startedAt,
    practiceId = practiceId,
    isArrivalConfirmed = isArrivalConfirmed,
    isMeasured = isMeasured,
)

private fun clockAt(value: String): Clock = Clock.fixed(Instant.parse(value), ZoneOffset.UTC)

private fun visitResult(
    levelUp: Boolean = false,
    newLevel: OnboardingLevel? = null,
) = PracticeVisitResult(
    visitCount = 1,
    addedCertifiedDistanceMeters = 0,
    requiredDistanceMeters = 1000,
    isCertifiedNow = false,
    totalDistanceKm = 0.0,
    levelUp = levelUp,
    newLevel = newLevel,
)

private fun coordinate(id: Long) = PlaceCoordinate(
    id = id,
    type = PlaceType.COURSE,
    name = "코스$id",
    address = "서울",
    point = GeoPoint(37.5, 126.5),
)

private fun summary(id: Long) = PlaceSummary(
    id = id,
    type = PlaceType.COURSE,
    name = "place-$id",
    address = "서울",
    point = GeoPoint(37.5, 126.5),
    distanceFromMeMeters = 100,
    practiceTypes = listOf(PracticeType.STRAIGHT),
    description = "description",
    distanceMeters = 1_000,
    capacity = null,
    openTime = null,
    isDeleted = false,
)

private fun navigationPlace() = PlaceDetail(
    id = 19L,
    type = PlaceType.COURSE,
    name = "테스트 연습장",
    address = "서울",
    point = GeoPoint(37.5, 126.5),
    practiceTypes = listOf(PracticeType.STRAIGHT),
    bookmarkCount = 0,
    isBookmarked = false,
    course = null,
    parking = null,
)

private fun parkingNavigationPlace() = navigationPlace().copy(
    type = PlaceType.PARKING,
    practiceTypes = listOf(PracticeType.PARKING),
)
