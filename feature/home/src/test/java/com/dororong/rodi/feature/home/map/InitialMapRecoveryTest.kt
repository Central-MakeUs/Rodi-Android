package com.dororong.rodi.feature.home.map

import com.dororong.rodi.core.domain.model.course.GeoPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class InitialMapRecoveryTest {
    @Test
    fun `마지막 위치만 남으면 그 위치로 복귀하고 실제 위치를 구하기 전에는 초기 검색을 보내지 않는다`() {
        val saved = GeoPoint(37.4, 127.4)
        val current = GeoPoint(37.2, 127.3)
        val fallback = GeoPoint(37.5, 127.1)
        assertEquals(saved, initialMapCenter(null, null, saved, fallback))
        assertEquals(current, initialMapCenter(null, current, saved, fallback))
        assertFalse(InitialViewportSearchPolicy.canDispatch(InitialLocationState.Ready, false, true, false))
        assertFalse(InitialViewportSearchPolicy.canDispatch(InitialLocationState.Ready, true, false, false))
    }

    @Test
    fun `위치가 한 개뿐인 경우와 서로 다른 방향에 흩어진 경유지의 화면 범위는 입력 순서와 무관하다`() {
        val start = GeoPoint(37.6, 126.7)
        val via = GeoPoint(37.4, 127.3)
        val end = GeoPoint(37.2, 127.0)
        val expected = MapViewport(GeoPoint(37.6, 127.3), GeoPoint(37.2, 126.7))
        assertEquals(MapViewport(start, start), listOf(start).boundsOrNull())
        assertEquals(expected, listOf(start, via, end).boundsOrNull())
        assertEquals(expected, listOf(end, via, start, end).boundsOrNull())
    }
}
