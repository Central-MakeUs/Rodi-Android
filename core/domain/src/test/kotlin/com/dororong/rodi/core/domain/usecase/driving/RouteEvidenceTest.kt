package com.dororong.rodi.core.domain.usecase.driving



import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.driving.DrivingLocationSample
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RouteEvidenceTest {
    private val path = (0..10).map { GeoPoint(37.5, 127.0 + it * 0.001) }
    private fun sample(i: Int, ms: Long, accuracy: Float = 10f) =
        DrivingLocationSample(point = path[i], accuracyMeters = accuracy, elapsedRealtimeMillis = ms)

    @Test
    fun `허용 반경과 속도나 복구 구간이 잘못되면 주행을 시작하지 않는다`() {
        val invalid = listOf<() -> RouteProgressTracker>(
            { RouteProgressTracker(path, -1) },
            { RouteProgressTracker(path, 100, scopeRadiusMeters = 0.0) },
            { RouteProgressTracker(path, 100, maxAccuracyMeters = 0f) },
            { RouteProgressTracker(path, 100, forwardSearchMeters = -1.0) },
            { RouteProgressTracker(path, 100, backwardToleranceMeters = -1.0) },
            { RouteProgressTracker(path, 100, maxPlausibleSpeedMetersPerSecond = 0.0) },
            { RouteProgressTracker(path, 100, maxRecoveryGapMillis = -1) },
        )
        for (construct in invalid) {
            assertThrows(IllegalArgumentException::class.java) { construct() }
        }
        assertThrows(IllegalArgumentException::class.java) { requiredCertifiedDistanceMeters(-1) }
        assertThrows(IllegalArgumentException::class.java) { requiredCertifiedDistanceMeters(500, maximumDistanceMeters = -1) }
        for (ratio in listOf(-0.01, 1.01, Double.NaN)) {
            assertThrows(IllegalArgumentException::class.java) { requiredCertifiedDistanceMeters(500, ratio) }
        }
        assertEquals(0, requiredCertifiedDistanceMeters(500, 0.0))
        assertEquals(500, requiredCertifiedDistanceMeters(500, 1.0))
    }

    @Test
    fun `경로가 비었거나 같은 좌표뿐이면 진행하지 않고 목표 거리가 없으면 완료를 인정하지 않는다`() {
        for (route in listOf(emptyList(), path.take(1), List(4) { path.first() })) {
            val progress = RouteProgressTracker(route, 50).add(sample(1, 1000))
            assertEquals(RouteProgress(false, 0.0, 50, 0, false), progress)
        }
        val noGoal = RouteProgressTracker(path, 0).add(sample(1, 1000))
        assertTrue(noGoal.recognizedDistanceMeters > 80)
        assertEquals(0, noGoal.progressPercent)
        assertFalse(noGoal.isComplete)
    }

    @Test
    fun `측정 오차의 허용 경계와 완료 후 늦은 표본에서 인정 거리와 완료 상태를 지킨다`() {
        val tracker = RouteProgressTracker(path, 150)
        for (invalid in listOf(-1f, 50.1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(RouteProgress(false, 0.0, 150, 0, false), tracker.add(sample(2, 1000, invalid)))
        }
        val within = tracker.add(sample(1, 2000, 50f))
        assertTrue(within.isInCourseScope)
        assertTrue(within.recognizedDistanceMeters in 85.0..92.0)
        val completed = tracker.add(sample(2, 5000, 0f))
        assertTrue(completed.isComplete)
        assertEquals(100, completed.progressPercent)
        assertEquals(completed.copy(isInCourseScope = false), tracker.add(sample(0, 6000)))
    }

    @Test
    fun `경로에 중복 좌표가 섞여도 같은 표본에서는 진행량을 중복으로 적립하지 않는다`() {
        val a = RouteProgressTracker(path, 1200)
        val b = RouteProgressTracker(path.flatMap { listOf(it, it) }, 1200)
        var previous = 0.0
        for ((tick, i) in listOf(0, 1, 1, 2, 3, 1, 4, 4, 5, 6, 7, 10).withIndex()) {
            val fix = sample(i, 5000L * tick)
            val progress = a.add(fix)
            assertEquals(progress, b.add(fix))
            assertTrue(progress.recognizedDistanceMeters >= previous)
            previous = progress.recognizedDistanceMeters
        }
        assertTrue(previous in 850.0..920.0)
    }

    @Test
    fun `긴 구간을 건너뛴 첫 표본과 시계 역행은 인정하지 않고 실제 경과 시간으로 가능한 위치만 복원한다`() {
        val route = (0..6).map { GeoPoint(37.5, 127.0 + it * 0.005) }
        fun at(n: Int, ms: Long) = DrivingLocationSample(route[n], 5f, ms)
        val tracker = RouteProgressTracker(route, 2100, scopeRadiusMeters = 30.0)
        assertEquals(0.0, tracker.add(at(2, 1000)).recognizedDistanceMeters, 0.01)
        assertEquals(0.0, tracker.add(at(0, 1500)).recognizedDistanceMeters, 0.01)
        val early = tracker.add(at(2, 1200))
        assertFalse(early.isInCourseScope)
        assertEquals(0.0, early.recognizedDistanceMeters, 0.01)
        val recovered = tracker.add(at(2, 26000))
        assertTrue(recovered.isInCourseScope)
        assertTrue(recovered.recognizedDistanceMeters in 870.0..900.0)
        val distant = tracker.add(at(6, 43000))
        assertFalse(distant.isInCourseScope)
        assertEquals(recovered.recognizedDistanceMeters, distant.recognizedDistanceMeters, 0.01)
        val resumed = tracker.add(at(4, 70000))
        assertTrue(resumed.recognizedDistanceMeters in 1740.0..1800.0)
        assertFalse(resumed.isComplete)
        assertTrue(tracker.add(at(5, 91000)).isComplete)
    }

    @Test
    fun `오랫동안 끊겨도 최대 복구 시간보다 긴 거리를 한 번에 인정하지 않는다`() {
        val route = listOf(path.first(), path.last())
        for ((seconds, cap, allowed) in listOf(Triple(40, 5000L, false), Triple(40, 40000L, true),
            Triple(5, 40000L, false))) {
            val tracker = RouteProgressTracker(route, 800, maxRecoveryGapMillis = cap)
            tracker.add(sample(0, 1000))
            val result = tracker.add(sample(10, 1000L + seconds * 1000L))
            assertEquals(allowed, result.isComplete)
            assertEquals(if (allowed) 100 else 0, result.progressPercent)
        }
    }


    @Test
    fun `일정한 속도로 같은 거리를 두 번 이동하면 중간 꼭짓점에서도 두 번째 진행을 인정한다`() {
        val segment = (0..6).map { GeoPoint(37.5,127.0 + it * 0.005) }
        val tracker = RouteProgressTracker(segment, 1700)
        val first = tracker.add(DrivingLocationSample(segment[0],5f,0L))
        val mid = tracker.add(DrivingLocationSample(segment[2],5f,30000L))
        val end = tracker.add(DrivingLocationSample(segment[4],5f,60000L))
        assertEquals(0.0, first.recognizedDistanceMeters, 0.1)
        assertTrue(mid.recognizedDistanceMeters in 870.0..900.0)
        assertEquals(2 * mid.recognizedDistanceMeters, end.recognizedDistanceMeters, 1.0)
        assertTrue(end.isComplete)
    }

}
