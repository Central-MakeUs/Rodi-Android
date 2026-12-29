package com.dororong.rodi.feature.home
import com.dororong.rodi.feature.home.location.awaitCurrentLocation
import com.dororong.rodi.feature.home.location.currentLocationUpdates
import com.dororong.rodi.core.domain.model.navi.NaviApp
import com.dororong.rodi.core.ui.map.saveLastMapCamera


import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.model.course.RouteResult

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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.feature.home.detail.CourseReviewViewModel
import com.dororong.rodi.feature.home.detail.CourseReviewUiState
import com.dororong.rodi.feature.home.detail.reviewactions.*
import com.kakao.vectormap.MapView
import android.Manifest
import com.dororong.rodi.core.ui.network.isNetworkAvailable
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.core.app.ActivityOptionsCompat
import com.dororong.rodi.core.domain.model.place.PlaceDetail
import com.dororong.rodi.core.domain.model.place.PlaceType
import com.dororong.rodi.feature.home.navi.KakaoMapLauncher
import com.dororong.rodi.feature.home.navi.KakaoNaviLauncher
import org.robolectric.Shadows.shadowOf
import io.mockk.*
import com.kakao.vectormap.*
import com.dororong.rodi.feature.home.map.BrowseLabelTag
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.robolectric.annotation.Implements

// 기기 지도 엔진과 네트워크를 사용하지 않고 콜백을 받기 전의 홈 상태를 검증한다.
@Implements(value = MapView::class, isInAndroidSdk = false, callThroughByDefault = false)
class OfflineMapViewShadow : org.robolectric.shadows.ShadowViewGroup() {
    companion object {
        var ready: KakaoMapReadyCallback? = null
        @JvmStatic @org.robolectric.annotation.Resetter fun resetMapCallback() { ready = null }
    }
    @org.robolectric.annotation.Implementation
    fun start(lifecycle: MapLifeCycleCallback, vararg callbacks: MapReadyCallback) {
        ready = callbacks.filterIsInstance<KakaoMapReadyCallback>().single()
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp", shadows = [OfflineMapViewShadow::class])
class HomeNavigationTest {
    @get:Rule val ui = createComposeRule()
    private val effects = Channel<HomeEffect>(Channel.UNLIMITED)
    private val model = MutableStateFlow(HomeUiState())
    private val vm by lazy {
        mockk<HomeViewModel>(relaxUnitFun = true) {
            every { uiState } returns model
            every { effect } returns effects.receiveAsFlow()
            every { permissionEffect } returns notifications.receiveAsFlow()
        }
    }
    private val calls = mutableListOf<String>()
    private var login: KakaoLoginRequest = { _, _ -> error("unexpected login") }
    private val notifications = Channel<HomePermissionEffect>(Channel.UNLIMITED)
    private fun show(start: DrivingStartRequest = { error("unexpected drive") }) {
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val reviews = mockk<CourseReviewViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(CourseReviewUiState())
        }
        reviewController = reviews
        val actions = mockk<ReviewActionsViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(ReviewActionsUiState())
            every { effect } returns results.receiveAsFlow()
        }
        val provider = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(if (modelClass == CourseReviewViewModel::class.java) reviews else actions)!!
        })
        provider[CourseReviewViewModel::class.java]
        provider[ReviewActionsViewModel::class.java]
        ui.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalActivityResultRegistryOwner provides registry) {
                RodiTheme {
                    HomeScreen(
                        onMyPageClick = { calls.add("me") },
                        onCourseRegistrationClick = { calls.add("course") },
                        onSearchClick = { calls.add("search:$it") },
                        onGuestSignUp = { calls.add("guest") },
                        onRequestKakaoLogin = login,
                        onStartDriving = start,
                        onPracticeSkipReasonClick = { calls.add("skip:$it") },
                        vm = vm,
                    )
                }
            }
        }
    }

    @Test
    fun `지도 준비 전에도 검색을 요청하고 홈 이동 이벤트는 인자를 보존해 한 번씩 전달한다`() {
        show()
        ui.onNodeWithContentDescription("지역 또는 코스 검색").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(HomeIntent.SearchClicked(null)) }
        val origin = GeoPoint(37.5, 127.0)
        ui.runOnIdle {
            listOf(HomeEffect.NavigateSearch(origin), HomeEffect.NavigateCourseRegistration,
                HomeEffect.NavigateMyPage, HomeEffect.NavigateGuestSignUp,
                HomeEffect.OpenPracticeSkipReason(12L)).forEach { effects.trySend(it).getOrThrow() }
        }
        ui.runOnIdle { assertEquals(listOf("search:$origin", "course", "me", "guest", "skip:12"), calls) }
    }
    @Test
    fun `지도 준비 후 실제 손동작과 자동 이동을 구분하고 장소 마커에서만 상세를 요청한다`() {
        val map = mockk<KakaoMap>(relaxed = true)
        val gestures = slot<KakaoMap.OnCameraMoveStartListener>()
        val clicks = slot<KakaoMap.OnLabelClickListener>()
        val stops = slot<KakaoMap.OnCameraMoveEndListener>()
        every { map.viewport } returns android.graphics.Rect(0, 0, 390, 844)
        every { map.fromScreenPoint(389, 0) } returns LatLng.from(37.6, 127.1)
        every { map.fromScreenPoint(0, 843) } returns LatLng.from(37.5, 127.0)
        every { map.labelManager } returns null
        every { map.zoomLevel } returns 15
        every { map.setOnCameraMoveStartListener(capture(gestures)) } just Runs
        every { map.setOnLabelClickListener(capture(clicks)) } just Runs
        every { map.setOnCameraMoveEndListener(capture(stops)) } just Runs
        show()
        val cb = requireNotNull(OfflineMapViewShadow.ready)
        ui.runOnIdle { cb.onMapReady(map) }
        ui.waitForIdle()
        verify { map.setGestureEnable(GestureType.Tilt, false) }
        verify { vm.onIntent(ofType<HomeIntent.ViewportSettled>()) }
        val layer = mockk<com.kakao.vectormap.label.LabelLayer>()
        val label = mockk<com.kakao.vectormap.label.Label>()
        val center = mockk<com.kakao.vectormap.camera.CameraPosition>()
        every { center.position } returns LatLng.from(37.55, 127.05)
        every { label.tag } returns null
        ui.runOnIdle {
            gestures.captured.onCameraMoveStart(map, GestureType.Unknown)
            clicks.captured.onLabelClicked(map, layer, label)
        }
        verify(exactly = 0) { vm.onIntent(HomeIntent.MapGestured) }
        verify(exactly = 0) { vm.onIntent(ofType<HomeIntent.PlaceClicked>()) }
        every { label.tag } returns BrowseLabelTag.Place(89)
        ui.runOnIdle {
            gestures.captured.onCameraMoveStart(map, GestureType.Pan)
            stops.captured.onCameraMoveEnd(map, center, GestureType.Pan)
            clicks.captured.onLabelClicked(map, layer, label)
        }
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(HomeIntent.MapGestured) }
        verify(exactly = 1) { vm.onIntent(HomeIntent.PlaceClicked(89, HomeDetailOrigin.Map)) }
    }

    private val place = PlaceDetail(184L, PlaceType.PARKING, "역", "역길", GeoPoint(37.1, 127.1),
        emptyList(), 0, false, null, null)
    private val results = Channel<ReviewActionsEffect>(Channel.UNLIMITED)
    private lateinit var reviewController: CourseReviewViewModel
    private val requests = mutableListOf<Set<String>>()
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val registry = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
            ) {
                if (input is String) {
                    requests.add(setOf(input))
                    dispatchResult(requestCode, false)
                    return
                }
                val permissions = (input as Array<*>).map { it as String }.toSet()
                requests.add(permissions)
                dispatchResult(requestCode, permissions.associateWith { false })
            }
        }
    }

    private fun send(effect: HomeEffect) {
        ui.runOnIdle { effects.trySend(effect).getOrThrow() }
        ui.waitForIdle()
    }

    @Test
    fun `경로만 볼 때는 권한을 요청하지 않고 주행 권한을 거부하면 추적 없이 목적지를 전달한다`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS)
        mockkObject(KakaoMapLauncher, KakaoNaviLauncher)
        try {
            every { KakaoMapLauncher.launch(any(), any(), any()) } just Runs
            every { KakaoNaviLauncher.launch(any(), any()) } just Runs
            show()
            // 홈이 처음 열릴 때의 위치 요청과 이후 내비 요청을 구분한다.
            ui.waitForIdle()
            assertEquals(listOf(setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)), requests)
            requests.clear()
            send(HomeEffect.LaunchKakaoMap(place, startDriving = false))
            assertEquals(emptyList<Set<String>>(), requests)
            verify(exactly = 1) { KakaoMapLauncher.launch(any(), place, null) }
            send(HomeEffect.LaunchKakaoNavi(place))
            assertEquals(listOf(setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS)), requests)
            verify(exactly = 1) { KakaoNaviLauncher.launch(any(), place) }
            assertEquals(emptyList<String>(), calls)
        } finally {
            unmockkObject(KakaoMapLauncher, KakaoNaviLauncher)
        }
    }

    @Test
    fun `알림은 허용했지만 위치가 없으면 위치만 요청하고 주행 시작 실패 시 내비 실행을 중단한다`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        mockkObject(KakaoMapLauncher)
        mockkStatic("com.dororong.rodi.core.ui.network.NetworkMonitorKt")
        try {
            every { any<android.content.Context>().isNetworkAvailable() } returns true
            every { com.dororong.rodi.core.ui.network.networkAvailabilityFlow(any()) } returns kotlinx.coroutines.flow.flowOf(true)
            every { KakaoMapLauncher.launch(any(), any(), any()) } just Runs
            show { route ->
                calls.add("start:${route.id}")
                Result.failure(IllegalStateException("시작 실패"))
            }
            // 홈이 처음 열릴 때의 위치 요청과 이후 내비 요청을 구분한다.
            ui.waitForIdle()
            assertEquals(listOf(setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)), requests)
            requests.clear()
            send(HomeEffect.LaunchKakaoMap(place))
            assertEquals(listOf(setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)), requests)
            verify(exactly = 1) { KakaoMapLauncher.launch(any(), place, null) }
            shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
            send(HomeEffect.LaunchKakaoMap(place))
            assertEquals(listOf("start:184"), calls)
            ui.mainClock.advanceTimeBy(400)
            ui.onNodeWithText("시작 실패", useUnmergedTree = true).assertExists()
            verify(exactly = 1) { KakaoMapLauncher.launch(any(), place, null) }
        } finally {
            unmockkStatic("com.dororong.rodi.core.ui.network.NetworkMonitorKt")
            unmockkObject(KakaoMapLauncher)
        }
    }

    @Test
    fun `후기 작업 실패는 목록을 유지하고 완료된 삭제와 차단만 정확한 식별자로 전달한다`() {
        show()
        ui.waitForIdle()
        verify(exactly = 1) { reviewController.refresh() }
        clearMocks(reviewController, answers = false)
        send(HomeEffect.RefreshReviews)
        verify(exactly = 1) { reviewController.refresh() }
        fun result(effect: ReviewActionsEffect) {
            ui.runOnIdle { results.trySend(effect).getOrThrow() }
            ui.mainClock.advanceTimeBy(7000)
            ui.waitForIdle()
        }
        result(ReviewActionsEffect.BlockFailed("차단 오류"))
        result(ReviewActionsEffect.DeleteFailed("삭제 오류"))
        verify(exactly = 0) { reviewController.excludeMemberReviews(any()) }
        verify(exactly = 0) { reviewController.removeReview(any()) }
        result(ReviewActionsEffect.Blocked(11))
        result(ReviewActionsEffect.Deleted(22))
        verify(exactly = 1) { reviewController.excludeMemberReviews(11) }
        verify(exactly = 1) { reviewController.removeReview(22) }
    }


    private val window = PlaceViewportQuery(GeoPoint(37.5, 127.0), GeoPoint(37.6, 127.1), GeoPoint(37.55, 127.05))
    private val item = PlaceSummary(id = 19L, type = PlaceType.COURSE, name = "언덕 연습장", address = "서울",
        point = window.origin, distanceFromMeMeters = 100, practiceTypes = listOf(PracticeType.STRAIGHT),
        description = "언덕", distanceMeters = 1000, capacity = null, openTime = null, isDeleted = false)
    private fun readyMap(): KakaoMap {
        val map = mockk<KakaoMap>(relaxed = true)
        every { map.viewport } returns android.graphics.Rect(0, 0, 390, 844)
        every { map.fromScreenPoint(any(), 0) } returns LatLng.from(37.6, 127.1)
        every { map.fromScreenPoint(0, any()) } returns LatLng.from(37.5, 127.0)
        every { map.labelManager } returns null
        every { map.routeLineManager } returns null
        every { map.zoomLevel } returns 15
        show()
        val cb = requireNotNull(OfflineMapViewShadow.ready)
        ui.runOnIdle { cb.onMapReady(map) }
        ui.waitForIdle()
        return map
    }

    private fun display(state: HomeUiState) {
        ui.runOnIdle { model.value = state }
        ui.mainClock.advanceTimeBy(1000)
        ui.waitForIdle()
    }
    private fun SemanticsNodeInteraction.tapAction() =
        performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)

    @Test
    fun `지도 준비 전 위치 재요청과 목록 열기는 가능하지만 빈 영역은 재검색하지 않는다`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        show()
        display(HomeUiState(isMapSearchDirty = true))
        requests.clear()
        ui.onNodeWithContentDescription("현재 위치").tapAction()
        ui.waitForIdle()
        assertEquals(listOf(setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)), requests)
        ui.onNodeWithContentDescription("이 지역 재검색").tapAction()
        ui.onNodeWithContentDescription("목록 열기").tapAction()
        ui.waitForIdle()
        verify(exactly = 0) { vm.onIntent(ofType<HomeIntent.ResearchClicked>()) }
        verify(exactly = 1) { vm.onIntent(HomeIntent.ListOpenClicked) }
    }

    @Test
    fun `목록 실패 재시도는 직전 요청을 우선하고 재검색은 현재 보이는 영역을 쓴다`() {
        readyMap()
        val previous = window.copy(origin = GeoPoint(37.52, 127.04))
        val failed = HomeUiState(surfaceState = HomeSurfaceState.PartialList, listState = HomeListState.InitialError,
            isMapSearchDirty = true, searchedQuery = previous)
        display(failed)
        ui.onNodeWithText("다시 시도").tapAction()
        ui.onNodeWithContentDescription("이 지역 재검색").tapAction()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(HomeIntent.ProgrammaticSearchRequested(previous)) }
        verify(exactly = 1) { vm.onIntent(HomeIntent.ResearchClicked(window)) }
        display(failed.copy(searchedQuery = null))
        ui.onNodeWithText("다시 시도").tapAction()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(HomeIntent.ProgrammaticSearchRequested(window)) }
        display(HomeUiState(isMapSearchDirty = true))
        ui.onNodeWithContentDescription("이 지역 재검색").tapAction()
        ui.waitForIdle()
        verify(exactly = 2) { vm.onIntent(HomeIntent.ResearchClicked(window)) }
    }

    @Test
    fun `목록에서 코스 선택 후 경로가 늦게 와도 상세를 닫을 때 한 번만 자동검색한다`() {
        readyMap()
        val list = HomeUiState(surfaceState = HomeSurfaceState.FullList, listState = HomeListState.Content,
            places = listOf(item), totalCount = 1L)
        display(list)
        ui.onNodeWithText(item.name).tapAction()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(HomeIntent.PlaceClicked(item.id, HomeDetailOrigin.List)) }
        val detail = list.copy(surfaceState = HomeSurfaceState.Detail, detailOrigin = HomeDetailOrigin.List,
            selectedPlaceId = item.id, isDetailLoading = true, isMapSearchDirty = true)
        display(detail)
        ui.onNodeWithContentDescription("이 지역 재검색").assertDoesNotExist()
        val loaded = detail.copy(isDetailLoading = false, selectedPlace = place.copy(id = item.id,
            name = item.name, type = PlaceType.COURSE, point = item.point))
        display(loaded)
        val points = listOf(window.southWest, window.origin, window.northEast)
        display(loaded.copy(places = emptyList(), selectedRoute = RouteResult(points, isRealRoute = true, snappedPoints = points)))
        verify(exactly = 0) { vm.onIntent(ofType<HomeIntent.ProgrammaticSearchRequested>()) }
        display(list)
        display(HomeUiState())
        verify(exactly = 1) { vm.onIntent(HomeIntent.ProgrammaticSearchRequested(window)) }
    }

    @Test
    fun `주차장 좌표가 늦게 와도 다른 마커를 따라가지 않고 상세 종료 후 현재 영역을 검색한다`() {
        val map = readyMap()
        val place = this.place.copy(parking = ParkingPlaceDetail("역길", null, null, null, 16, true, null, null))
        val pin = PlaceCoordinate(place.id, place.type, place.name, place.address, place.point)
        val other = pin.copy(id = 42L, point = window.origin)
        val detail = HomeUiState(coordinates = listOf(other), surfaceState = HomeSurfaceState.Detail,
            detailOrigin = HomeDetailOrigin.List, selectedPlaceId = place.id, selectedPlace = place)
        display(detail)
        ui.onNodeWithText(place.name).assertExists()
        verify(exactly = 0) { map.moveCamera(any(), any()) }
        display(detail.copy(coordinates = listOf(other, pin)))
        verify(atLeast = 1) { map.moveCamera(any(), any()) }
        display(HomeUiState())
        verify(exactly = 1) { vm.onIntent(HomeIntent.ProgrammaticSearchRequested(window)) }
    }


    @Test
    fun `주차장 좌표를 먼저 받으면 상세를 열 때 한 번 이동하고 북마크 변경에는 지도를 유지한다`() {
        val map = readyMap()
        val selected = place.copy(parking = ParkingPlaceDetail("역길", null, null, null, 16, true, null, null))
        val pin = PlaceCoordinate(place.id, place.type, place.name, place.address, place.point)
        val detail = HomeUiState(coordinates = listOf(pin), surfaceState = HomeSurfaceState.Detail,
            detailOrigin = HomeDetailOrigin.List, selectedPlaceId = place.id, selectedPlace = selected)
        display(detail)
        ui.onNodeWithText(place.name).assertExists()
        verify(exactly = 1) { map.moveCamera(any(), any()) }
        display(detail.copy(selectedPlace = selected.copy(isBookmarked = true)))
        verify(exactly = 1) { map.moveCamera(any(), any()) }
        display(HomeUiState())
        verify(exactly = 1) { vm.onIntent(HomeIntent.ProgrammaticSearchRequested(window)) }
    }


    @Test
    fun `로그인에서 받은 토큰과 오류는 그대로 전달하고 사용자 취소는 오류로 알리지 않는다`() {
        val steps = ArrayDeque(listOf("세션 오류", "사용자 취소", "token"))
        login = { success, fail ->
            val next = steps.removeFirst()
            if (next == "token") success(next) else fail(next)
        }
        readyMap()
        val pin = PlaceCoordinate(place.id, place.type, place.name, place.address, place.point)
        val pending = HomeUiState(coordinates = listOf(pin),
            pendingAction = PendingHomeAction.OpenDetail(place.id, HomeDetailOrigin.List))
        display(pending)
        ui.onNodeWithText("카카오로 시작하기").performClick()
        verify(exactly = 1) { vm.onIntent(HomeIntent.KakaoLoginFailed("세션 오류")) }
        ui.onNodeWithText("카카오로 시작하기").performClick()
        verify(exactly = 1) { vm.onIntent(HomeIntent.LoginDismissed) }
        verify(exactly = 0) { vm.onIntent(HomeIntent.KakaoLoginFailed("사용자 취소")) }
        display(pending.copy(pendingAction = PendingHomeAction.ToggleBookmark))
        ui.onNodeWithText("카카오로 시작하기").performClick()
        verify(exactly = 1) { vm.onIntent(HomeIntent.KakaoLoginSucceeded("token")) }
        ui.onNodeWithContentDescription("닫기").performClick()
        verify(exactly = 2) { vm.onIntent(HomeIntent.LoginDismissed) }
    }

    @Test
    fun `지역 이동은 지도 준비까지 보류되고 북마크 로그인 창을 다시 열어도 반복되지 않는다`() {
        val region = com.dororong.rodi.feature.home.search.RegionOfficeLocation(
            "seoul", "서울", GeoPoint(37.56, 126.98), 13)
        show()
        send(HomeEffect.MoveToRegion(region))
        val map = mockk<KakaoMap>(relaxed = true)
        every { map.labelManager } returns null
        every { map.routeLineManager } returns null
        every { map.zoomLevel } returns 13
        val cb = requireNotNull(OfflineMapViewShadow.ready)
        ui.runOnIdle { cb.onMapReady(map) }
        display(HomeUiState(pendingAction = PendingHomeAction.ToggleBookmark))
        display(HomeUiState())
        verify(exactly = 1) { map.moveCamera(any(), any()) }
    }

    @Test
    fun `주차 연습 요청은 현재 설치 앱과 알림 권한을 확인하고 상세 닫기와 구별한다`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        mockkObject(KakaoMapLauncher, KakaoNaviLauncher)
        try {
            every { KakaoMapLauncher.isInstalled(any()) } returns true
            every { KakaoNaviLauncher.isInstalled(any()) } returns false
            readyMap()
            val selected = place.copy(parking = ParkingPlaceDetail("역길", null, null, null, 16, true, null, null))
            display(HomeUiState(surfaceState = HomeSurfaceState.Detail, detailOrigin = HomeDetailOrigin.List,
                selectedPlaceId = selected.id, selectedPlace = selected))
            ui.onNodeWithText("연습하러 가기").tapAction()
            verify(exactly = 1) { vm.onIntent(HomeIntent.NavigateClicked(true, false, false)) }
            ui.onNodeWithContentDescription("닫기").tapAction()
            verify(exactly = 1) { vm.onIntent(HomeIntent.DetailDismissed) }
        } finally {
            unmockkObject(KakaoMapLauncher, KakaoNaviLauncher)
        }
    }

    @Test
    fun `알림 재요청은 위치와 별개로 처리하고 권한 거부를 전달한다`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        show()
        ui.waitForIdle()
        requests.clear()
        ui.runOnIdle { notifications.trySend(HomePermissionEffect.RequestNotificationPermission).getOrThrow() }
        ui.waitForIdle()
        assertEquals(listOf(setOf(Manifest.permission.POST_NOTIFICATIONS)), requests)
        verify(exactly = 1) { vm.onIntent(HomeIntent.NotificationPermissionResultReceived(false)) }
    }


    @Test
    fun `저장된 지도가 없으면 초기 위치와 확대 수준을 사용하고 클러스터는 장소 대신 영역을 연다`() {
        show()
        val cb = requireNotNull(OfflineMapViewShadow.ready)
        assertEquals(37.5665, cb.position.latitude, 0.00001)
        assertEquals(126.978, cb.position.longitude, 0.00001)
        assertEquals(13, cb.zoomLevel)
        val map = mockk<KakaoMap>(relaxed = true)
        val clicks = slot<KakaoMap.OnLabelClickListener>()
        every { map.viewport } returns android.graphics.Rect(0, 0, 390, 844)
        every { map.fromScreenPoint(any(), 0) } returns LatLng.from(37.6, 127.1)
        every { map.fromScreenPoint(0, any()) } returns LatLng.from(37.5, 127.0)
        every { map.labelManager } returns null
        every { map.routeLineManager } returns null
        every { map.zoomLevel } returns 15
        every { map.setOnLabelClickListener(capture(clicks)) } just Runs
        ui.runOnIdle { cb.onMapReady(map) }
        ui.waitForIdle()
        val layer = mockk<com.kakao.vectormap.label.LabelLayer>()
        val label = mockk<com.kakao.vectormap.label.Label>()
        every { label.tag } returns BrowseLabelTag.Cluster(PlaceBounds(GeoPoint(37.3,126.9), GeoPoint(37.5,127.2)))
        ui.runOnIdle { clicks.captured.onLabelClicked(map, layer, label) }
        verify(exactly = 1) { map.moveCamera(any(), any()) }
        verify(exactly = 0) { vm.onIntent(ofType<HomeIntent.PlaceClicked>()) }
    }

    @Test
    fun `현재 위치를 받지 못한 홈은 직전 영역을 먼저 표시하고 카메라 이동이 끝나면 새 영역을 기준으로 삼는다`() {
        app.saveLastMapCamera(GeoPoint(36.37,127.35), 12)
        show()
        val cb = requireNotNull(OfflineMapViewShadow.ready)
        assertEquals(36.37, cb.position.latitude, 0.00001)
        assertEquals(127.35, cb.position.longitude, 0.00001)
        assertEquals(12, cb.zoomLevel)
        val map = mockk<KakaoMap>(relaxed = true)
        every { map.viewport } returns android.graphics.Rect(0, 0, 390, 844)
        every { map.fromScreenPoint(any(), 0) } returns LatLng.from(37.6, 127.1)
        every { map.fromScreenPoint(0, any()) } returns LatLng.from(37.5, 127.0)
        every { map.labelManager } returns null
        every { map.routeLineManager } returns null
        every { map.zoomLevel } returns 15
        val stops = slot<KakaoMap.OnCameraMoveEndListener>()
        every { map.setOnCameraMoveEndListener(capture(stops)) } just Runs
        val camera = mockk<com.kakao.vectormap.camera.CameraPosition>()
        every { camera.position } returns LatLng.from(37.55, 127.05)
        ui.runOnIdle { cb.onMapReady(map) }
        ui.runOnIdle { stops.captured.onCameraMoveEnd(map, camera, GestureType.Pan) }
        ui.waitForIdle()
        assertEquals(37.55, cb.position.latitude, 0.00001)
        assertEquals(127.05, cb.position.longitude, 0.00001)
        assertEquals(15, cb.zoomLevel)
    }


    private fun withLocationSamples(first: LatLng?, actions: (Channel<LatLng>) -> Unit) {
        val source = "com.dororong.rodi.feature.home.location.CurrentLocationKt"
        val updates = Channel<LatLng>(Channel.UNLIMITED)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        mockkStatic(source)
        mockkObject(KakaoMapLauncher, KakaoNaviLauncher)
        try {
            coEvery { any<android.content.Context>().awaitCurrentLocation(any()) } returns first
            every { any<android.content.Context>().currentLocationUpdates() } returns updates.receiveAsFlow()
            every { KakaoMapLauncher.launch(any(),any(),any()) } just Runs
            every { KakaoNaviLauncher.launch(any(),any()) } just Runs
            actions(updates)
        } finally {
            unmockkObject(KakaoMapLauncher, KakaoNaviLauncher)
            unmockkStatic(source)
        }
    }

    @Test
    fun `첫 위치가 늦어도 한 번만 자동 이동하고 재중심 요청과 내비 출발지는 최신 위치를 사용한다`() {
        withLocationSamples(null) { updates ->
            val map = readyMap()
            verify(exactly = 0) { map.moveCamera(any(), any()) }
            ui.runOnIdle { updates.trySend(LatLng.from(37.5,127.1)).getOrThrow() }
            ui.waitForIdle()
            verify(exactly = 1) { map.moveCamera(any(), any()) }
            ui.runOnIdle { updates.trySend(LatLng.from(37.51,127.11)).getOrThrow() }
            ui.waitForIdle()
            verify(exactly = 1) { map.moveCamera(any(), any()) }
            ui.onNodeWithContentDescription("현재 위치").tapAction()
            ui.waitForIdle()
            verify(exactly = 2) { map.moveCamera(any(), any()) }
            send(HomeEffect.LaunchKakaoMap(place, startDriving = false))
            verify(exactly = 1) { KakaoMapLauncher.launch(any(), place, GeoPoint(37.51,127.11)) }
            assertEquals(emptyList<Set<String>>(), requests)
        }
    }

    @Test
    fun `사용자가 먼저 고른 지도 영역은 늦은 첫 위치로 덮지 않고 경로만 보기는 추적 없이 연다`() {
        withLocationSamples(null) { updates ->
            val map = readyMap()
            send(HomeEffect.MoveToRegion(com.dororong.rodi.feature.home.search.RegionOfficeLocation(
                "chosen", "강변", GeoPoint(37.4,127.1), 14)))
            ui.runOnIdle { updates.trySend(LatLng.from(35.2,129.2)).getOrThrow() }
            display(HomeUiState(markerClusters = PlaceMarkerClusters(emptyList(), emptyList())))
            verify(exactly = 1) { map.moveCamera(any(), any()) }
            send(HomeEffect.LaunchKakaoMap(place, startDriving = false))
            verify(exactly = 1) { KakaoMapLauncher.launch(any(), place, GeoPoint(35.2,129.2)) }
        }
    }

    @Test
    fun `앱 설치 안내는 해당 앱에만 전달하고 주행 성공 후에만 추적 대상과 출발지가 일치한다`() {
        withLocationSamples(LatLng.from(37.56,126.91)) {
            every { KakaoMapLauncher.openInstallPage(any()) } just Runs
            every { KakaoNaviLauncher.openInstallPage(any()) } just Runs
            show { selected -> calls.add("start:" + selected.id); Result.success("local") }
            ui.waitForIdle()
            send(HomeEffect.OpenNaviInstallPage(NaviApp.KAKAOMAP))
            verify(exactly = 1) { KakaoMapLauncher.openInstallPage(any()) }
            verify(exactly = 0) { KakaoNaviLauncher.openInstallPage(any()) }
            send(HomeEffect.OpenNaviInstallPage(NaviApp.KAKAONAVI))
            verify(exactly = 1) { KakaoNaviLauncher.openInstallPage(any()) }
            assertEquals(emptyList<String>(), calls)
            send(HomeEffect.LaunchKakaoMap(place))
            assertEquals(listOf("start:" + place.id), calls)
            verify(exactly = 1) { KakaoMapLauncher.launch(any(), place, GeoPoint(37.56,126.91)) }
            assertEquals(emptyList<Set<String>>(),requests)
        }
    }

    @Test
    fun `지도에서 선택한 코스는 경로 도착 전까지 핀을 보존하고 경로를 받으면 상세 범위만 이동한다`() {
        val map = readyMap()
        val points = listOf(window.southWest, window.origin, window.northEast)
        val course = place.copy(id = item.id, name = item.name, type = PlaceType.COURSE, point = item.point,
            course = CoursePlaceDetail("한 바퀴", listOf("서행"), 1200, emptyList()))
        val selected = HomeUiState(surfaceState = HomeSurfaceState.Detail, selectedPlace = course,
            detailOrigin = HomeDetailOrigin.Map, selectedPlaceId = course.id)
        display(selected)
        ui.onNodeWithText("한 바퀴").assertExists()
        verify(exactly = 0) { vm.onIntent(ofType<HomeIntent.ResearchClicked>()) }
        display(selected.copy(selectedRoute = RouteResult(points, isRealRoute = true, snappedPoints = points)))
        ui.onNodeWithText("연습하러 가기").assertExists()
        verify(atLeast = 1) { map.moveCamera(any(), any()) }
        verify(exactly = 0) { vm.onIntent(ofType<HomeIntent.ResearchClicked>()) }
    }

}
