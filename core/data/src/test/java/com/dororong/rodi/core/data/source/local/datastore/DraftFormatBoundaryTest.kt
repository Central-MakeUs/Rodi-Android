package com.dororong.rodi.core.data.source.local.datastore

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.domain.model.course.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class DraftFormatBoundaryTest {
    @org.junit.After
    fun resetFixture() = runBlocking {
        CourseSearchHistoryDataStore(app, compact).clear()
        CourseDraftDataStore(app, compact).clear()
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val compact = NetworkModule.provideJson()
    private val explicit = Json { encodeDefaults = true }
    private val first = RegistrationWaypoint(RegistrationWaypointType.START, "출발", "도로", lat = 37.11, lng = 127.23)
    private val last = first.copy(type = RegistrationWaypointType.DESTINATION, name = "도착", jibunAddress = "지번",
        lat = 37.12, lng = 127.24)

    @Test
    fun `명시한 기본값과 생략된 기본값을 서로 복원하고 새 초안에서 이전 주소와 설명을 섞지 않는다`() = runBlocking {
        val old = CourseDraftDataStore(app, explicit)
        val current = CourseDraftDataStore(app, compact)
        val complete = CourseDraft(listOf(first, last), listOf("PARKING", "STRAIGHT"), "감속", "공원 한 바퀴")
        val partial = CourseDraft(waypoints = listOf(first))
        old.save(complete)
        assertEquals(complete, current.observe().first())
        current.save(partial)
        assertEquals(partial, old.observe().first())
        old.save(CourseDraft())
        assertEquals(CourseDraft(), current.observe().first())
        current.save(complete)
        assertEquals(complete, old.observe().first())
        old.clear()
        assertNull(current.observe().first())
    }

    @Test
    fun `장소 기록의 출처와 식별자를 보존하고 서버에서 없어진 후보는 이전 저장 형식으로도 다시 노출하지 않는다`() = runBlocking {
        val old = CourseSearchHistoryDataStore(app, explicit)
        val current = CourseSearchHistoryDataStore(app, compact)
        val row = CourseLocationSuggestion("station", "역", "중구", GeoPoint(37.11, 127.23),
            CourseLocationKind.PLACE, sourceId = 101L)
        old.clear()
        old.save(row)
        val saved = current.observe().first().single()
        assertNotEquals(Instant.EPOCH, saved.lastUsedAt)
        assertEquals(row, saved.copy(lastUsedAt = Instant.EPOCH))
        current.save(row.copy(id = "replacement", sourceId = null))
        val replaced = old.observe().first().single()
        assertEquals("replacement", replaced.id)
        assertNull(replaced.sourceId)
        for (type in listOf(CourseLocationSuggestionSource.SERVER_REGION, CourseLocationSuggestionSource.SERVER_PLACE)) {
            old.save(row.copy(id = "hidden", title = "서버 후보", source = type, point = GeoPoint(38.0, 127.0)))
            assertEquals(listOf("replacement"), current.observe().first().map { it.id })
        }
    }
}
