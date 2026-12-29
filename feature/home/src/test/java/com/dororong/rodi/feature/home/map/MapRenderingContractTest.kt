package com.dororong.rodi.feature.home.map



import android.graphics.Color
import android.graphics.Typeface
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.place.*
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.label.*
import io.mockk.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MapRenderingContractTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val map = mockk<KakaoMap>(relaxed = true)
    private val manager = mockk<LabelManager>(relaxed = true)
    private val layer = mockk<LabelLayer>(relaxed = true)
    private val added = mutableListOf<LabelOptions>()
    private val labels = mutableListOf<Label>()
    private val a = GeoPoint(37.0, 127.0)
    private val b = GeoPoint(37.1, 127.1)
    private val park = PlaceCoordinate(9, PlaceType.PARKING, "공원", "공원로", a)
    private val course = park.copy(id = 7, type = PlaceType.COURSE)
    private val colors = RouteLineColors(Color.BLUE, Color.WHITE)
    private fun style(): MapBitmapStyle {
        val text = MapBitmapTextStyle(Color.BLACK, 13f, Typeface.DEFAULT)
        return MapBitmapStyle(Color.WHITE, text, Color.YELLOW, text, Color.GRAY)
    }

    @Before
    fun prepareLayers() {
        every { map.labelManager } returns manager
        every { manager.getLayer(any<String>()) } returns layer
        every { manager.addLabelStyles(any<LabelStyles>()) } answers { firstArg() }
        every { layer.hasLabel(any<Label>()) } returns true
        every { layer.allLabels } answers { labels.toTypedArray() }
        every { layer.addLabel(any<LabelOptions>()) } answers {
            val option = firstArg<LabelOptions>()
            added.add(option)
            mockk<Label>(relaxed = true) {
                every { tag } returns option.tag
                every { position } returns option.position
            }.also(labels::add)
        }
    }

    @Test
    fun `겹친 장소는 주차 선택 중에만 숨기며 다른 위치와 묶음은 건드리지 않는다`() {
        val cluster = BrowseMapMarker.Cluster(a, 4, PlaceBounds(a, b))
        val markers = listOf(BrowseMapMarker.Place(park), BrowseMapMarker.Place(course),
            BrowseMapMarker.Place(course.copy(id = 4, point = b)), cluster)
        map.renderClusters(context, markers, style())
        assertEquals(4, added.size)
        map.renderClusters(context, markers, style())
        assertEquals(4, added.size)
        assertTrue(map.selectParkingMarker(context, park.id))
        verify(exactly = 1) { labels[1].hide() }
        verify(exactly = 0) { labels[2].hide() }
        verify(exactly = 0) { labels[3].hide() }
        assertTrue(map.deselectParkingMarker(context, park.id))
        verify(exactly = 1) { labels[1].show() }
        assertFalse(map.selectParkingMarker(context, 777))
        map.renderClusters(context, markers.dropLast(1), style())
        verify(exactly = 1) { layer.remove(labels[3]) }
        map.forgetBrowseRenderState()
        map.renderClusters(context, markers.take(1), style())
        assertEquals(5, added.size)
    }

    @Test
    fun `지도 레이어가 사라지거나 테마가 바뀌면 마커 캐시를 재사용하지 않는다`() {
        val pin = listOf(BrowseMapMarker.Place(park))
        val theme = style()
        map.renderClusters(context, pin, theme)
        every { layer.hasLabel(labels.first()) } returns false
        map.renderClusters(context, pin, theme)
        assertEquals(2, added.size)
        map.renderClusters(context, pin, theme.copy(clusterBackgroundColor = Color.RED))
        assertEquals(3, added.size)
        map.renderSelectedParkingMarker(context, park)
        assertEquals(BrowseLabelTag.Place(9L), added.last().tag)
        every { map.labelManager } returns null
        assertFalse(map.selectParkingMarker(context, park.id))
        map.renderClusters(context, pin, theme)
        assertEquals(4, added.size)
    }

    @Test
    fun `겹친 출발지와 도착지의 순서를 유지하고 스냅 좌표가 없는 핀은 원래 위치를 쓴다`() {
        val stops = listOf(PlaceWaypoint(PlaceWaypointType.DESTINATION, 3, a, "도착"),
            PlaceWaypoint(PlaceWaypointType.START, 1, a, "출발"),
            PlaceWaypoint(PlaceWaypointType.VIA, 2, b, "경유"))
        val detail = PlaceDetail(7, PlaceType.COURSE, "순환 코스", "공원로", a, emptyList(), 0, false,
            CoursePlaceDetail("회전", emptyList(), 1400, stops), null)
        val snapped = LatLng.from(37.02, 127.03)
        val path = listOf(snapped, LatLng.from(37.05, 127.1))
        map.renderPlaceCourseMarkers(context, detail)
        assertEquals(listOf(1, 2, 3), added.map { it.tag })
        assertEquals(listOf(37.0, 37.1, 37.0), added.map { it.position.latitude })
        map.renderPlaceCourse(context, detail, path, listOf(snapped), colors)
        assertEquals(listOf(37.02, 37.1, 37.0), added.takeLast(3).map { it.position.latitude })
        map.renderPlaceCourse(context, detail.copy(course = null), emptyList(), routeLineColors = colors)
        assertEquals(6, added.size)
        verify(exactly = 3) { layer.removeAll() }
        map.fitCourseToScreen(path, 40, 260)
        verify(exactly = 1) { map.setPadding(0, 40, 0, 260) }
        map.focusOn(snapped, 13, 82)
        verify(exactly = 1) { map.setPadding(0, 0, 0, 82) }
    }
    @Test
    fun `현재 위치를 갱신하면 다른 장소 마커를 움직이지 않고 방향이 없을 때는 회전하지 않는다`() {
        map.renderClusters(context, listOf(BrowseMapMarker.Place(park)), style())
        val same = LatLng.from(37.1, 127.1)
        val next = LatLng.from(37.2, 127.2)
        map.renderCurrentLocationMarker(context, same, null, Color.CYAN)
        map.renderCurrentLocationMarker(context, same, null, Color.CYAN)
        assertEquals(2, labels.size)
        val marker = labels.last()
        verify(exactly = 0) { marker.rotateTo(any(), any()) }
        // 좌표 값 비교는 별도 대조로 검증한다.
        map.renderCurrentLocationMarker(context, next, 1.5f, Color.CYAN)
        verify(exactly = 1) { marker.moveTo(next, 250) }
        verify(exactly = 1) { marker.rotateTo(1.5f, 120) }
        verify(exactly = 0) { labels.first().moveTo(any(), any()) }
        clearMocks(layer, answers = false)
        map.clearCurrentLocationMarker()
        verify(exactly = 1) { layer.removeAll() }
        every { map.labelManager } returns null
        map.renderCurrentLocationMarker(context, next, null, Color.CYAN)
        map.clearCurrentLocationMarker()
        assertEquals(2, labels.size)
    }

    @Test
    fun `SDK 뷰포트가 비면 화면 크기로 보정하되 좌표 변환에 실패하거나 높이가 없으면 검색하지 않는다`() {
        every { map.viewport } returns android.graphics.Rect()
        assertNull(map.visibleViewportOrNull(androidx.compose.ui.unit.IntSize.Zero))
        val size = androidx.compose.ui.unit.IntSize(320, 640)
        every { map.fromScreenPoint(319, 0) } returns null
        assertNull(map.visibleViewportOrNull(size))
        every { map.fromScreenPoint(319, 0) } returns LatLng.from(37.6, 127.1)
        every { map.fromScreenPoint(0, 639) } returns null
        assertNull(map.visibleViewportOrNull(size))
        every { map.fromScreenPoint(0, 639) } returns LatLng.from(37.4, 126.9)
        val viewport = requireNotNull(map.visibleViewportOrNull(size))
        assertEquals(GeoPoint(37.6, 127.1), viewport.geo.northEast)
        assertEquals(GeoPoint(37.4, 126.9), viewport.geo.southWest)
        assertEquals(MapScreenRect(0, 0, 320, 640), viewport.screen)
    }

    @Test
    fun `같은 좌표의 새 표본에서는 현재 위치 마커 이동을 반복하지 않는다`() {
        map.renderCurrentLocationMarker(context, LatLng.from(37.1, 127.1), null, Color.CYAN)
        val marker = labels.single()
        clearMocks(marker, answers = false)
        val next = LatLng.from(37.1, 127.1)
        assertTrue(marker.position.equals(next))
        map.renderCurrentLocationMarker(context, next, null, Color.CYAN)
        verify(exactly = 0) { marker.moveTo(any(), any()) }
    }

    @Test
    fun `지도 외곽과 하단 시트는 검색 영역에서 제외하고 무효 크기와 투영 실패는 거부한다`() {
        val rect = MapScreenRect(5, 10, 20, 30)
        for (x in 4..20) for (y in 9..30) {
            assertEquals(x in 5..19 && y in 10..29, rect.contains(x, y))
        }
        val map = mockk<KakaoMap>()
        val size = androidx.compose.ui.unit.IntSize(200, 300)
        assertNull(map.viewportAboveBottomInsetOrNull(androidx.compose.ui.unit.IntSize(0, 300), 0))
        assertNull(map.viewportAboveBottomInsetOrNull(androidx.compose.ui.unit.IntSize(200, 0), 0))
        every { map.fromScreenPoint(199, 0) } returns null
        assertNull(map.viewportAboveBottomInsetOrNull(size, 100))
        every { map.fromScreenPoint(199, 0) } returns LatLng.from(37.7, 127.3)
        every { map.fromScreenPoint(0, 199) } returns null
        assertNull(map.viewportAboveBottomInsetOrNull(size, 100))
        every { map.fromScreenPoint(0, 199) } returns LatLng.from(37.5, 127.1)
        assertEquals(MapViewport(GeoPoint(37.7, 127.3), GeoPoint(37.5, 127.1)),
            map.viewportAboveBottomInsetOrNull(size, 100))
    }


    @Test
    fun `클러스터의 네 모서리를 서로 다른 지점이 결정해도 순서와 중복에 무관하게 최소 영역을 반환한다`() {
        val points = listOf(GeoPoint(35.0,126.0), GeoPoint(38.0,127.0), GeoPoint(36.0,125.0), GeoPoint(37.0,129.0))
        val expected = MapViewport(northEast = GeoPoint(38.0,129.0), southWest = GeoPoint(35.0,125.0))
        assertNull(emptyList<GeoPoint>().boundsOrNull())
        assertEquals(MapViewport(points.first(), points.first()), points.take(1).boundsOrNull())
        for (sample in listOf(points, points.reversed(), points + points.take(3))) {
            val actual = requireNotNull(sample.boundsOrNull())
            assertEquals(expected, actual)
            assertTrue(sample.all { actual.contains(it) })
            for (outside in listOf(GeoPoint(34.9,127.0),GeoPoint(38.1,127.0),GeoPoint(36.0,124.9),GeoPoint(36.0,129.1))) {
                assertFalse(actual.contains(outside))
            }
        }
        assertEquals(GeoPoint(36.5,127.0), expected.centerPoint())
    }

    @Test
    fun `지도 높이가 사라진 프레임에서는 범위를 만들지 않고 위치가 있으면 마지막 저장 위치보다 우선한다`() {
        val map = mockk<KakaoMap>()
        every { map.viewport } returns android.graphics.Rect(10, 12, 440, 12)
        assertNull(map.viewportOrNull(androidx.compose.ui.unit.IntSize(440, 0)))
        verify(exactly = 0) { map.fromScreenPoint(any(), any()) }
        assertNull(markerViewportOrNull(null, null))
        val current = GeoPoint(37.2,127.1)
        assertEquals(current, initialMapCenter(null, current, GeoPoint(36.1,128.0), GeoPoint(37.5,127.0)))
    }

}
