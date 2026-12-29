package com.dororong.rodi.feature.home.navi

import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.place.*
import com.kakao.sdk.navi.NaviClient
import com.kakao.sdk.navi.model.*
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NavigationHandoffTest {
    private val origin = PlaceWaypoint(PlaceWaypointType.START, 1, GeoPoint(37.2, 127.5), "북문")
    private val stop = PlaceWaypoint(PlaceWaypointType.VIA, 2, GeoPoint(37.3, 127.6), null)
    private val end = PlaceWaypoint(PlaceWaypointType.DESTINATION, 3, GeoPoint(37.4, 127.7), "남문")
    private val parking = PlaceDetail(44L, PlaceType.PARKING, "주차장", "학교로", GeoPoint(37.5, 127.1),
        emptyList(), 0, false, null, null)
    private val course = parking.copy(name = "환승", type = PlaceType.COURSE,
        course = CoursePlaceDetail("", emptyList(), 800, listOf(end, origin, stop)))
    private val api = mockk<NaviClient>()
    private val context = mockk<Context>()
    private val destination = slot<Location>()
    private val option = slot<NaviOption>()
    private val via = slot<List<Location>>()
    private val sent = mutableListOf<Intent>()

    @Before
    fun setup() {
        mockkObject(NaviClient.Companion)
        every { NaviClient.instance } returns api
        every { api.isKakaoNaviInstalled(context) } returns true
        every { api.navigateIntent(capture(destination), capture(option), capture(via)) } answers { Intent("fixture") }
        every { context.startActivity(capture(sent)) } just Runs
    }

    @After
    fun close() = unmockkObject(NaviClient.Companion)

    @Test
    fun `경유 순서와 경도 위도 순서를 보존하고 도착지를 경유 목록에 중복하지 않는다`() {
        KakaoNaviLauncher.launch(context, course)
        assertEquals(CoordType.WGS84, option.captured.coordType)
        assertEquals("남문", destination.captured.name)
        assertEquals("127.700000", destination.captured.x)
        assertEquals("37.400000", destination.captured.y)
        assertEquals(listOf("북문", ""), via.captured.map { it.name })
        assertEquals(listOf("127.500000","127.600000"), via.captured.map { it.x })
        assertEquals("fixture", sent.single().action)
        assertTrue(sent.single().flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `주차장과 목적지가 생략된 코스는 장소 좌표와 이름으로 안내한다`() {
        KakaoNaviLauncher.launch(context, parking)
        assertEquals("주차장", destination.captured.name)
        assertEquals("127.100000", destination.captured.x)
        assertEquals("37.500000", destination.captured.y)
        assertTrue(via.captured.isEmpty())
        KakaoNaviLauncher.launch(context, course.copy(course = course.course!!.copy(waypoints = listOf(origin))))
        assertEquals("환승", destination.captured.name)
        assertEquals("127.100000", destination.captured.x)
        assertEquals("북문", via.captured.single().name)
        assertEquals(2, sent.size)
    }

    @Test
    fun `내비와 스토어가 없으면 경로 좌표를 전달하지 않고 웹 설치 주소만 만든다`() {
        every { api.isKakaoNaviInstalled(context) } returns false
        every { context.startActivity(any()) } answers {
            val intent = firstArg<Intent>()
            sent.add(intent)
            if (intent.data?.scheme == "market") throw ActivityNotFoundException()
        }
        KakaoNaviLauncher.launch(context, course)
        verify(exactly = 0) { api.navigateIntent(any(), any(), any()) }
        assertEquals(listOf("market://details?id=com.locnall.KimGiSa",
            "https://play.google.com/store/apps/details?id=com.locnall.KimGiSa"), sent.map { it.dataString })
    }
}
