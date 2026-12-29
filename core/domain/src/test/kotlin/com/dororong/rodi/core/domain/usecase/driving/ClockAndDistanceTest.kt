package com.dororong.rodi.core.domain.usecase.driving

import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.driving.DrivingLocationSample
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ClockAndDistanceTest {
    private val line = (0..6).map { GeoPoint(37.5,127.0 + it * 0.005) }
    private fun sample(lng: Double, ms: Long) = DrivingLocationSample(GeoPoint(37.5, lng), 5f, ms)

    @Test
    fun `이전 시각의 위치는 목표를 통과해도 무시하고 새 표본만 완료로 처리한다`() {
        val trip = RouteProgressTracker(line, 180)
        trip.add(sample(127.0,10000))
        val late = trip.add(sample(127.0025,9000))
        assertEquals(0.0, late.recognizedDistanceMeters)
        assertFalse(late.isComplete)
        assertFalse(late.isInCourseScope)
        assertTrue(trip.add(sample(127.0025,11000)).isComplete)
    }

    @Test
    fun `같은 시각에 배달된 서로 다른 위치는 한 번만 처리한다`() {
        val trip = RouteProgressTracker(line, 1000)
        trip.add(sample(127.0,10000))
        val duplicate = trip.add(sample(127.0025,10000))
        assertEquals(0.0, duplicate.recognizedDistanceMeters)
        assertFalse(duplicate.isInCourseScope)
    }

    @Test
    fun `과거 표본으로 복구 시간이 늘어나도 불가능한 순간 이동을 허용하지 않는다`() {
        val trip = RouteProgressTracker(listOf(line.first(), line.last()), 2000)
        trip.add(sample(127.0,10000))
        trip.add(sample(127.0,1000))
        val jump = trip.add(sample(127.006,11000))
        assertFalse(jump.isInCourseScope)
        assertEquals(0.0, jump.recognizedDistanceMeters)
    }

    @Test
    fun `시각이 증가한 두 구간은 이전 꼭짓점이 탐색 반경 밖에 있어도 모두 집계한다`() {
        val trip = RouteProgressTracker(line, 1700)
        trip.add(sample(127.0,0))
        val mid = trip.add(sample(127.01,30000))
        val end = trip.add(sample(127.02,60000))
        assertTrue(mid.recognizedDistanceMeters in 870.0..900.0)
        assertEquals(mid.recognizedDistanceMeters * 2, end.recognizedDistanceMeters, 1.0)
        assertTrue(end.isComplete)
    }

    @Test
    fun `오래된 위치와 같은 시각의 표본이 섞여도 다음 정상 구간은 복구한다`() {
        val trip = RouteProgressTracker(line, 1700)
        trip.add(sample(127.0,0))
        val mid = trip.add(sample(127.01,30000))
        val delayed = trip.add(sample(127.011,29999))
        assertEquals(mid.recognizedDistanceMeters, delayed.recognizedDistanceMeters, 0.01)
        val duplicate = trip.add(sample(127.011,30000))
        assertFalse(duplicate.isInCourseScope)
        assertTrue(trip.add(sample(127.02,60000)).isComplete)
    }
}
