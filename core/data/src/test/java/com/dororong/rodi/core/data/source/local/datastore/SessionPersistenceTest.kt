package com.dororong.rodi.core.data.source.local.datastore

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.source.local.security.AuthTokenStore
import com.dororong.rodi.core.data.source.local.security.AuthTokens
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.core.domain.model.driving.DrivingSession
import com.dororong.rodi.core.domain.model.driving.DrivingSessionStatus
import com.dororong.rodi.core.domain.model.place.PlaceType
import com.dororong.rodi.core.domain.model.practice.ActivePracticeSession
import io.mockk.coEvery
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class SessionPersistenceTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val point = GeoPoint(37.12345, 126.56789)
    private val route = listOf(GeoPoint(37.12, 126.56), point)
    private val session = DrivingSession(
        "first", 5L, "공원", point, 540, 100L, null, 0.0,
        DrivingSessionStatus.ACTIVE, route, 400,
    )

    @Test
    fun `동시 도착 처리 중 하나만 성공하고 늦게 온 위치는 완료 기록을 덮어쓰지 않는다`() = runBlocking {
        val store = DrivingSessionPreferences(context)
        store.start(session)
        assertEquals(session, store.session.first())
        store.updateProgress("first", 321.0)
        assertEquals(321.0, store.session.first()!!.traveledDistanceMeters, 0.0)
        val results = (1..6).map { i ->
            async { store.markArrived("first", 100L + i, 500.0 + i) }
        }.awaitAll()
        assertEquals(1, results.count { it })
        val winner = results.indexOf(true) + 1
        store.updateProgress("first", 1.0)
        assertEquals(
            session.copy(status = DrivingSessionStatus.ARRIVED, arrivedAtEpochMillis = 100L + winner,
                traveledDistanceMeters = 500.0 + winner),
            DrivingSessionPreferences(context).session.first(),
        )
        store.clear("first")
        assertNull(store.session.first())
    }

    @Test
    fun `새 주행으로 교체하면 경로와 거리 조건이 남지 않고 이전 명령은 무효다`() = runBlocking {
        val store = DrivingSessionPreferences(context)
        store.start(session)
        assertTrue(store.markArrived("first", 101L, 410.0))
        val fresh = session.copy(id = "second", courseRoute = emptyList(),
            plannedDistanceMeters = null, requiredDistanceMeters = null)
        store.start(fresh)
        store.updateProgress("first", 77.0)
        store.clear("first")
        assertFalse(store.markArrived("first", 102L, 500.0))
        assertEquals(fresh, store.session.first())
        store.clear("second")
        assertFalse(store.markArrived("second", 103L, 500.0))
    }

    @Test
    fun `비로그인 저장을 거부하고 다른 장소와 종료된 연습에는 도착을 기록하지 않는다`() = runBlocking {
        val tokens = mockk<AuthTokenStore>()
        coEvery { tokens.getTokens() } returns null
        val store = ActivePracticeSessionStore(context, tokens)
        val practice = ActivePracticeSession(11L, "공원", PlaceType.COURSE, Instant.ofEpochMilli(123L))
        assertNull(store.read())
        assertTrue(runCatching { store.save(practice) }.exceptionOrNull() is IllegalStateException)
        coEvery { tokens.getTokens() } returns AuthTokens("synthetic", "stub", "KAKAO")
        assertNull(store.read())
        assertFalse(store.confirmArrival(11L))
        store.save(practice)
        assertFalse(store.confirmArrival(12L))
        assertEquals(practice, store.observe().first())
        assertTrue(store.confirmArrival(11L))
        assertEquals(practice.copy(isArrivalConfirmed = true), store.read())
        val manual = practice.copy(placeType = PlaceType.PARKING, practiceId = 5L, isMeasured = false)
        store.save(manual)
        assertEquals(manual, store.read())
        store.save(manual.copy(isCompleted = true))
        assertNull(store.read())
        assertNull(store.observe().first())
        assertFalse(store.confirmArrival(11L))
        store.clear()
        assertNull(store.observe().first())
    }

    @Test
    fun `좌표 없는 기록은 거부하고 검색 이력 삭제와 작성중인 코스 초기화는 서로 독립이다`() = runBlocking {
        val json = NetworkModule.provideJson()
        val history = CourseSearchHistoryDataStore(context, json)
        val drafts = CourseDraftDataStore(context, json)
        history.clear()
        drafts.clear()
        val park = CourseLocationSuggestion("a", "공원", "공원로", point, CourseLocationKind.PLACE)
        val river = park.copy(id = "b", title = "강변", address = "강변로", point = route.first())
        val draft = CourseDraft(listOf(RegistrationWaypoint(RegistrationWaypointType.START, "공원", "공원로",
            lat = point.lat, lng = point.lng)), listOf("left"), "서행", "차선 변경 연습")
        drafts.save(draft)
        suspend fun savedLocations(): List<CourseLocationSuggestion> {
            val records = history.observe().first()
            assertTrue(records.all { it.lastUsedAt > Instant.EPOCH })
            assertEquals(records.sortedByDescending { it.lastUsedAt }, records)
            return records.map { it.copy(lastUsedAt = Instant.EPOCH) }
        }
        history.save(park)
        assertTrue(runCatching { history.save(river.copy(point = null)) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf(park), savedLocations())
        history.save(river)
        history.save(park)
        assertEquals(listOf(park, river), savedLocations())
        history.delete("a")
        assertEquals(listOf(river), savedLocations())
        history.delete("b")
        assertTrue(history.observe().first().isEmpty())
        assertEquals(draft, CourseDraftDataStore(context, json).observe().first())
        history.save(park)
        drafts.clear()
        assertNull(drafts.observe().first())
        assertEquals(listOf(park), savedLocations())
        history.clear()
        assertTrue(history.observe().first().isEmpty())
    }
}
