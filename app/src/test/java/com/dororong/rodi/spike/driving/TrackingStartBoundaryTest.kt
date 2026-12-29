package com.dororong.rodi.spike.driving

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.spike.driving.DrivingTrackingService.Companion as Extra
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class TrackingStartBoundaryTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val shadow get() = shadowOf(app)
    private val park = PlaceDetail(17, PlaceType.PARKING, "남문", "공원로", GeoPoint(37.1, 127.0),
        emptyList(), 0, false, null, null)
    private val course = park.copy(type = PlaceType.COURSE, course = CoursePlaceDetail(
        "테스트 코스", emptyList(), 15000, listOf(
            PlaceWaypoint(PlaceWaypointType.DESTINATION, 3, GeoPoint(37.6, 127.3), "도착"),
            PlaceWaypoint(PlaceWaypointType.START, 1, GeoPoint(37.4, 127.1), "시작"),
            PlaceWaypoint(PlaceWaypointType.VIA, 2, GeoPoint(37.5, 127.2), "경유"),
        ),
    ))

    @Test
    fun `위치 또는 알림이 거부되면 추적 서비스 시작을 요청하지 않는다`() {
        shadow.denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(DrivingTrackingController.start(app, course).exceptionOrNull()!!.message!!.contains("위치"))
        shadow.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(DrivingTrackingController.start(app, course).exceptionOrNull()!!.message!!.contains("알림"))
        shadow.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        assertTrue(DrivingTrackingController.start(app, course).exceptionOrNull()!!.message!!.contains("꺼져"))
        assertNull(shadow.nextStartedService)
    }

    @Test
    fun `실제 순서로 도착지와 경유지를 전달하고 장거리 인정 거리를 제한하며 동일 세션만 중지한다`() {
        shadow.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        val id = DrivingTrackingController.start(app, course).getOrThrow()
        val start = shadow.nextStartedService
        assertEquals(Extra.ACTION_START, start.action)
        assertEquals(id, start.getStringExtra(Extra.EXTRA_SESSION_ID))
        assertEquals(17L, start.getLongExtra(Extra.EXTRA_PLACE_ID, -1))
        assertEquals(37.6, start.getDoubleExtra(Extra.EXTRA_DESTINATION_LAT, 0.0), 0.0)
        assertEquals(127.3, start.getDoubleExtra(Extra.EXTRA_DESTINATION_LNG, 0.0), 0.0)
        assertArrayEquals(doubleArrayOf(37.4,127.1,37.5,127.2,37.6,127.3),
            start.getDoubleArrayExtra(Extra.EXTRA_COURSE_ROUTE_LAT_LNG), 0.0)
        assertEquals(5000, start.getIntExtra(Extra.EXTRA_REQUIRED_DISTANCE_METERS, -1))
        DrivingTrackingController.stop(app, id)
        val stop = shadow.nextStartedService
        assertEquals(Extra.ACTION_STOP, stop.action)
        assertEquals(id, stop.getStringExtra(Extra.EXTRA_SESSION_ID))
        assertNull(shadow.nextStartedService)
    }

    @Test
    @Config(sdk = [34])
    fun `대략적 위치만 허용한 주차장 추적은 장소 좌표만 보내고 거리를 미정으로 표시한다`() {
        shadow.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        DrivingTrackingController.start(app, park).getOrThrow()
        val start = shadow.nextStartedService
        assertEquals(37.1, start.getDoubleExtra(Extra.EXTRA_DESTINATION_LAT, 0.0), 0.0)
        assertEquals(127.0, start.getDoubleExtra(Extra.EXTRA_DESTINATION_LNG, 0.0), 0.0)
        assertEquals(-1, start.getIntExtra(Extra.EXTRA_REQUIRED_DISTANCE_METERS, 0))
        assertEquals(-1, start.getIntExtra(Extra.EXTRA_PLANNED_DISTANCE_METERS, 0))
        assertEquals(0, start.getDoubleArrayExtra(Extra.EXTRA_COURSE_ROUTE_LAT_LNG)!!.size)
        DrivingTrackingController.stop(app)
        assertFalse(shadow.nextStartedService.hasExtra(Extra.EXTRA_SESSION_ID))
    }
}
