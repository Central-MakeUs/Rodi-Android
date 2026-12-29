package com.dororong.rodi.core.domain.usecase.course

import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.repository.CourseRepository
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PlaceRouteContractTest {
    private val repository = mockk<CourseRepository>()
    private val route = GetRouteUseCase(repository)
    private val start = PlaceWaypoint(PlaceWaypointType.START, 1, GeoPoint(37.1, 127.1), null)
    private val via = PlaceWaypoint(PlaceWaypointType.VIA, 2, GeoPoint(37.2, 127.2), "경유")
    private val via2 = PlaceWaypoint(PlaceWaypointType.VIA, 3, GeoPoint(37.3, 127.3), null)
    private val end = PlaceWaypoint(PlaceWaypointType.DESTINATION, 4, GeoPoint(37.4, 127.4), null)
    private val site = PlaceDetail(41, PlaceType.COURSE, "시장", "남문로", GeoPoint(37.0, 127.0),
        emptyList(), 0, false, null, null)
    private fun plan(vararg points: PlaceWaypoint) = site.copy(
        course = CoursePlaceDetail("", emptyList(), 5000, points.toList())
    )

    @Test
    fun `섞인 경유지를 순서대로 전달하고 이름 누락을 허용하며 출발과 도착을 중복하지 않는다`() = runTest {
        val answer = RouteResult(listOf(start.point, via.point, via2.point, end.point), true)
        coEvery { repository.getRoute(any(), any(), any()) } returns answer
        assertSame(answer, route(plan(end, via2, via, start)).getOrThrow())
        coVerify(exactly = 1) {
            repository.getRoute(CoursePoint("", 37.1, 127.1),
                listOf(CoursePoint("경유", 37.2, 127.2), CoursePoint("", 37.3, 127.3)),
                CoursePoint("", 37.4, 127.4))
        }
    }

    @Test
    fun `필수 지점이 빠지면 원인을 구분하고 경로 조회를 전송하지 않는다`() = runTest {
        assertEquals("코스 상세 정보가 없습니다.", route(site).exceptionOrNull()?.message)
        assertEquals("출발 지점이 없습니다.", route(plan(via, end)).exceptionOrNull()?.message)
        assertEquals("도착 지점이 없습니다.", route(plan(start, via)).exceptionOrNull()?.message)
        coVerify(exactly = 0) { repository.getRoute(any(), any(), any()) }
    }

    @Test
    fun `두 지점 경로에서 전송 오류는 반환하고 취소는 호출자에게 전파한다`() = runTest {
        val pair = plan(start.copy(name = "출발"), end.copy(name = "도착"))
        val offline = java.io.IOException()
        coEvery { repository.getRoute(any(), emptyList(), any()) } throws offline
        assertSame(offline, route(pair).exceptionOrNull())
        val cancelled = CancellationException("닫기")
        coEvery { repository.getRoute(any(), emptyList(), any()) } throws cancelled
        assertSame(cancelled, runCatching { route(pair) }.exceptionOrNull())
    }
}
