package com.dororong.rodi.feature.course.registration

import com.dororong.rodi.core.ui.map.saveLastMapCamera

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
import com.kakao.vectormap.label.*
import com.dororong.rodi.feature.course.registration.map.CourseRegistrationMapView
import com.dororong.rodi.feature.course.registration.CourseRegistrationIntent as Event
import com.kakao.vectormap.*
import io.mockk.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@Implements(value = MapView::class, isInAndroidSdk = false, callThroughByDefault = false)
class RegistrationMapShadow : org.robolectric.shadows.ShadowViewGroup() {
    companion object {
        val attempts = mutableListOf<Pair<MapLifeCycleCallback, KakaoMapReadyCallback>>()
    }
    @Implementation
    fun start(life: MapLifeCycleCallback, vararg callbacks: MapReadyCallback) {
        attempts.add(life to (callbacks.single() as KakaoMapReadyCallback))
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp", shadows = [RegistrationMapShadow::class])
class RegistrationRecoveryTest {
    @get:Rule val ui = createComposeRule()
    private val state = MutableStateFlow(CourseRegistrationUiState())
    private val events = Channel<CourseRegistrationEffect>(Channel.UNLIMITED)
    private val vm by lazy { mockk<CourseRegistrationViewModel>(relaxUnitFun = true) {
        every { uiState } returns state
        every { effect } returns events.receiveAsFlow()
    } }
    private val moves = mutableListOf<String>()
    private fun show() = ui.setContent {
        RodiTheme { CourseRegistrationFlow({ moves.add("login") }, { moves.add("exit") },
            { moves.add("done") }, viewModel = vm) }
    }
    private fun text(label: String) = ui.onNodeWithText(label)

    @Test
    fun `인증 확인 전에는 입력을 숨기고 저장본 이어 쓰기와 새로 시작을 구분한다`() {
        show()
        text("로그인하기").assertDoesNotExist()
        state.value = state.value.copy(isAuthResolved = true)
        text("로그인하기").performClick()
        state.value = state.value.copy(isLoggedIn = true, page = CourseRegistrationPage.Map,
            dialog = CourseRegistrationDialog.ResumeDraft, formLoadState = CourseRegistrationFormLoadState.Ready)
        text("이어서 하기").performClick()
        text("새로 하기").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(Event.DraftContinueClicked) }
        verify(exactly = 1) { vm.onIntent(Event.DraftDiscardClicked) }
        state.value = state.value.copy(dialog = CourseRegistrationDialog.Exit)
        text("계속 작성").performClick()
        text("나가기").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(Event.DialogDismissed) }
        verify(exactly = 1) { vm.onIntent(Event.ExitConfirmed) }
        ui.runOnIdle {
            assertEquals(listOf("login"), moves)
            events.trySend(CourseRegistrationEffect.Exit).getOrThrow()
        }
        ui.runOnIdle { assertEquals(listOf("login", "exit"), moves) }
    }

    @Test
    fun `등록 중에는 완료 안내가 먼저 나오지 않고 성공 확인 뒤에만 화면이 이동한다`() {
        state.value = CourseRegistrationUiState(isAuthResolved = true, isLoggedIn = true,
            page = CourseRegistrationPage.Form, formLoadState = CourseRegistrationFormLoadState.Error)
        show()
        text("다시 시도").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(Event.RetryClicked) }
        state.value = state.value.copy(formLoadState = CourseRegistrationFormLoadState.Ready,
            dialog = CourseRegistrationDialog.Success, isSubmitting = true)
        text("등록 요청 중").assertExists()
        text("등록 요청 완료!").assertDoesNotExist()
        state.value = state.value.copy(isSubmitting = false)
        text("등록 요청 완료!").assertExists()
        text("확인").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.onIntent(Event.SuccessConfirmed) }
        ui.runOnIdle {
            assertEquals(emptyList<String>(), moves)
            events.trySend(CourseRegistrationEffect.Completed).getOrThrow()
        }
        ui.runOnIdle { assertEquals(listOf("done"), moves) }
    }

    @Test
    fun `지도 재시도 전의 지연된 오류와 준비 이벤트가 새 지도 상태를 덮지 않는다`() {
        val starts = RegistrationMapShadow.attempts
        starts.clear()
        val token = mutableStateOf(0)
        val ready = mutableListOf<Boolean>()
        val centers = mutableListOf<GeoPoint>()
        val point = GeoPoint(37.5, 127.0)
        ui.setContent {
            RodiTheme {
                CourseRegistrationMapView(retryToken = token.value, center = point, centerGeneration = 1L,
                    waypoints = emptyList(), route = null, editingWaypointIndex = null, temporaryPin = null,
                    onReady = { ready.add(it) }, onCameraCenterChanged = { centers.add(it) })
            }
        }
        ui.runOnIdle {
            assertEquals(1, starts.size)
            starts.first().first.onMapError(Exception("offline"))
            token.value = 1
        }
        val active = mockk<KakaoMap>(relaxed = true)
        every { active.labelManager } returns null
        ui.runOnIdle {
            assertEquals(2, starts.size)
            val old = starts.first()
            old.first.onMapError(Exception("late"))
            old.second.onMapReady(mockk())
            assertEquals(listOf(false), ready)
            val callback = starts.last().second
            assertEquals(point.lat, callback.position.latitude, 0.0)
            assertEquals(point.lng, callback.position.longitude, 0.0)
            callback.onMapReady(active)
            old.first.onMapDestroy()
        }
        ui.runOnIdle {
            assertEquals(listOf(false, true), ready)
            assertEquals(listOf(point), centers)
        }
        verify(exactly = 1) { active.setCameraMinLevel(7) }
        verify(exactly = 1) { active.setPadding(0, 0, 0, 0) }
    }
    @Test
    fun `편집하는 지점만 숨기고 남은 마커는 원래 번호로 선택하며 불완전한 경로선은 지운다`() {
        val starts = RegistrationMapShadow.attempts
        starts.clear()
        val waypoints = listOf(
            RegistrationWaypoint(RegistrationWaypointType.START, "A", "", lat = 37.1, lng = 127.1),
            RegistrationWaypoint(RegistrationWaypointType.VIA, "B", "", lat = 37.2, lng = 127.2),
            RegistrationWaypoint(RegistrationWaypointType.DESTINATION, "C", "", lat = 37.3, lng = 127.3),
        )
        val path = waypoints.map { GeoPoint(it.lat, it.lng) }
        val edit = mutableStateOf<Int?>(1)
        val route = mutableStateOf(RouteResult(path, true))
        val map = mockk<KakaoMap>(relaxed = true)
        val manager = mockk<LabelManager>(relaxed = true)
        val layer = mockk<LabelLayer>(relaxed = true)
        val lines = mockk<com.kakao.vectormap.route.RouteLineLayer>(relaxed = true)
        val markers = mutableListOf<LabelOptions>()
        val selected = mutableListOf<Int>()
        val centers = mutableListOf<GeoPoint>()
        val tapped = mutableListOf<GeoPoint>()
        val click = slot<KakaoMap.OnLabelClickListener>()
        val move = slot<KakaoMap.OnCameraMoveEndListener>()
        val tap = slot<KakaoMap.OnMapClickListener>()
        every { map.labelManager } returns manager
        every { map.routeLineManager!!.layer } returns lines
        every { manager.getLayer(any<String>()) } returns null
        every { manager.addLayer(any<LabelLayerOptions>()) } returns layer
        every { manager.addLabelStyles(any<LabelStyles>()) } answers { firstArg() }
        every { layer.addLabel(capture(markers)) } returns mockk(relaxed = true)
        every { map.setOnLabelClickListener(capture(click)) } just Runs
        every { map.setOnMapClickListener(capture(tap)) } just Runs
        every { map.setOnCameraMoveEndListener(capture(move)) } just Runs
        ui.setContent {
            RodiTheme {
                CourseRegistrationMapView(
                    retryToken = 0, center = path.first(), centerGeneration = 1L, centerKeepsZoom = true,
                    waypoints = waypoints, route = route.value, editingWaypointIndex = edit.value,
                    temporaryPin = null, onReady = {}, onCameraCenterChanged = { centers.add(it) },
                    onWaypointTapped = { selected.add(it) }, onMapTapped = { tapped.add(it) },
                    topPaddingPx = 10, bottomPaddingPx = 50,
                )
            }
        }
        ui.runOnIdle { starts.single().second.onMapReady(map) }
        ui.waitForIdle()
        verify { map.setPadding(0, 10, 0, 50) }
        assertEquals(listOf(0, 2), markers.map { it.tag })
        val marker = mockk<Label>()
        every { marker.tag } returnsMany listOf("other", markers.last().tag)
        val position = mockk<com.kakao.vectormap.camera.CameraPosition>()
        every { position.position } returns LatLng.from(37.3, 127.3)
        ui.runOnIdle {
            click.captured.onLabelClicked(map, layer, marker)
            click.captured.onLabelClicked(map, layer, marker)
            move.captured.onCameraMoveEnd(map, position, GestureType.Unknown)
            move.captured.onCameraMoveEnd(map, position, GestureType.Pan)
            tap.captured.onMapClicked(map, LatLng.from(37.2, 127.2), android.graphics.PointF(), mockk<com.kakao.vectormap.Poi>())
            assertEquals(listOf(2), selected)
            assertEquals(listOf(path.first(), path.last()), centers)
            assertEquals(listOf(path[1]), tapped)
            markers.clear()
            edit.value = null
            route.value = RouteResult(path.take(1), false)
        }
        ui.waitForIdle()
        assertEquals(listOf(0, 1, 2), markers.map { it.tag })
        verify(exactly = 2) { lines.removeAll() }
        verify(exactly = 1) { lines.addRouteLine(any<com.kakao.vectormap.route.RouteLineOptions>()) }
    }


    private fun showInitialCamera(point: GeoPoint?) : KakaoMapReadyCallback {
        val starts = RegistrationMapShadow.attempts
        starts.clear()
        ui.setContent { RodiTheme {
            CourseRegistrationMapView(retryToken = 0, center = point, centerGeneration = 0L,
                waypoints = emptyList(), route = null, editingWaypointIndex = null, temporaryPin = null,
                onReady = {}, onCameraCenterChanged = {})
        } }
        ui.waitForIdle()
        return starts.single().second
    }

    @Test
    fun `위치를 못 읽은 등록 지도는 저장 좌표와 확대 수준으로 돌아온다`() {
        org.robolectric.RuntimeEnvironment.getApplication().saveLastMapCamera(GeoPoint(35.2,129.2), 17)
        val camera = showInitialCamera(null)
        assertEquals(35.2, camera.position.latitude, 0.00001)
        assertEquals(129.2, camera.position.longitude, 0.00001)
        assertEquals(17, camera.zoomLevel)
    }

    @Test
    fun `편집 좌표를 지정한 등록 지도는 이전 확대 수준과 좌표를 가져오지 않는다`() {
        org.robolectric.RuntimeEnvironment.getApplication().saveLastMapCamera(GeoPoint(35.2,129.2), 17)
        val camera = showInitialCamera(GeoPoint(37.5,127.0))
        assertEquals(37.5, camera.position.latitude, 0.00001)
        assertEquals(127.0, camera.position.longitude, 0.00001)
        assertEquals(13, camera.zoomLevel)
    }

    @Test
    fun `저장 좌표가 범위 밖이면 등록 지도는 기본 좌표와 기본 확대 수준으로 열린다`() {
        org.robolectric.RuntimeEnvironment.getApplication().saveLastMapCamera(GeoPoint(95.2,129.2), 17)
        val camera = showInitialCamera(null)
        assertEquals(37.5665, camera.position.latitude, 0.00001)
        assertEquals(126.978, camera.position.longitude, 0.00001)
        assertEquals(13, camera.zoomLevel)
    }


    @Test
    fun `지도 드래그는 사용자 확대를 되돌리지 않으며 검색과 패널 높이 변경은 한 번씩만 재중심한다`() {
        val starts = RegistrationMapShadow.attempts
        starts.clear()
        val point = mutableStateOf<GeoPoint?>(null)
        val generation = mutableStateOf(0L)
        val keep = mutableStateOf(false)
        val inset = mutableStateOf(0)
        val centers = mutableListOf<GeoPoint>()
        val ready = mutableListOf<Boolean>()
        val map = mockk<KakaoMap>(relaxed = true)
        val stops = slot<KakaoMap.OnCameraMoveEndListener>()
        every { map.setOnCameraMoveEndListener(capture(stops)) } just Runs
        every { map.labelManager } returns null
        every { map.routeLineManager } returns null
        org.robolectric.RuntimeEnvironment.getApplication().saveLastMapCamera(GeoPoint(35.2,129.2), 17)
        ui.setContent { RodiTheme {
            CourseRegistrationMapView(retryToken = 0, center = point.value, centerGeneration = generation.value,
                centerKeepsZoom = keep.value, waypoints = emptyList(), route = null, editingWaypointIndex = null,
                temporaryPin = null, onReady = { ready.add(it) }, onCameraCenterChanged = { centers.add(it) },
                topPaddingPx = 41, bottomPaddingPx = inset.value)
        } }
        ui.runOnIdle { starts.single().second.onMapReady(map) }
        ui.waitForIdle()
        assertEquals(listOf(true), ready)
        assertEquals(listOf(GeoPoint(35.2,129.2)), centers)
        verify(exactly = 0) { map.moveCamera(any(),any()) }
        val camera = mockk<com.kakao.vectormap.camera.CameraPosition>()
        every { camera.position } returns LatLng.from(37.34,127.02)
        ui.runOnIdle {
            stops.captured.onCameraMoveEnd(map, camera, GestureType.Unknown)
            stops.captured.onCameraMoveEnd(map, camera, GestureType.Pan)
        }
        assertEquals(listOf(GeoPoint(35.2,129.2),GeoPoint(37.34,127.02)), centers)
        point.value = centers.last()
        ui.waitForIdle()
        verify(exactly = 0) { map.moveCamera(any(),any()) }
        generation.value++
        ui.waitForIdle()
        verify(exactly = 1) { map.moveCamera(any(),any()) }
        inset.value = 130
        ui.waitForIdle()
        verify(exactly = 1) { map.setPadding(0,41,0,130) }
        verify(exactly = 2) { map.moveCamera(any(),any()) }
        ui.runOnIdle { keep.value = true; generation.value++ }
        ui.waitForIdle()
        verify(exactly = 3) { map.moveCamera(any(),any()) }
        ui.runOnIdle { keep.value = false; point.value = GeoPoint(36.1,127.1); generation.value++ }
        ui.waitForIdle()
        verify(exactly = 4) { map.moveCamera(any(),any()) }
        assertEquals(1, starts.size)
    }

}
