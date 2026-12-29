package com.dororong.rodi.core.data.source.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.source.local.security.AuthTokenStore
import com.dororong.rodi.core.data.source.local.security.AuthTokens
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.core.domain.model.practice.ActivePracticeSession
import com.dororong.rodi.core.domain.model.place.PlaceType
import io.mockk.*
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class LegacyPersistenceTest {
    private val app get() = RuntimeEnvironment.getApplication()
    // 앱의 쓰기 API로 만들 수 없는 과거 형식만 Robolectric 가상 저장소에 주입한다.
    // 같은 파일에 두 번째 DataStore를 열지 않도록 기존 인스턴스를 사용한다.
    @Suppress("UNCHECKED_CAST")
    private fun fixture(owner: String, name: String): DataStore<Preferences> {
        val container = Class.forName(javaClass.packageName + "." + owner + "Kt")
        return container.getMethod("access\$get" + name, Context::class.java).invoke(null, app) as DataStore<Preferences>
    }

    @Test
    fun `검색 기록은 새 버전 출처와 이전 기본값을 복원하고 잘못된 행만 버린다`() = runBlocking {
        val original = fixture("CourseSearchHistoryDataStore", "CourseSearchHistoryDataStore")
        val key = stringPreferencesKey("history")
        val history = CourseSearchHistoryDataStore(app, NetworkModule.provideJson())
        val basic = """"title":"길","address":"동","lat":37.1,"lng":127.2"""
        try {
            original.edit { it.remove(key) }
            history.delete("unknown")
            assertEquals(emptyList<CourseLocationSuggestion>(), history.observe().first())
            original.edit { it[key] = "broken" }
            assertTrue(history.observe().first().isEmpty())
            original.edit { it[key] = """[
                {"id":"old",$basic,"kind":"PLACE"},
                {"id":"future",$basic,"kind":"PLACE","source":"NEW","resolution":"NEW","lastUsedAt":"2026-01-01T00:00:00Z"},
                {"id":"invalid",$basic,"kind":"NEW"},
                {"id":"badDate",$basic,"kind":"PLACE","lastUsedAt":"yesterday"}
            ]""" }
            val restored = history.observe().first()
            assertEquals(listOf("future", "old"), restored.map { it.id })
            assertEquals(Instant.EPOCH, restored.last().lastUsedAt)
            assertTrue(restored.all { it.source == CourseLocationSuggestionSource.HISTORY &&
                it.resolution == CourseLocationResolution.RESOLVED })
            history.delete("future")
            assertEquals(listOf("old"), history.observe().first().map { it.id })
        } finally {
            history.clear()
        }
    }

    @Test
    fun `주행 복원 시 필수 키 누락은 거부하고 경로 중 손상된 점만 건너뛴다`() = runBlocking {
        val original = fixture("DrivingSessionPreferences", "DrivingSessionDataStore")
        val sessions = DrivingSessionPreferences(app)
        val fields = preferencesOf(
            stringPreferencesKey("id") to "fixture", longPreferencesKey("place_id") to 9L,
            stringPreferencesKey("place_name") to "공원", doublePreferencesKey("destination_lat") to 37.2,
            doublePreferencesKey("destination_lng") to 127.3, longPreferencesKey("started_at_epoch_millis") to 300L,
            stringPreferencesKey("status") to "ACTIVE",
        )
        val previous = original.data.first()
        try {
            for (key in fields.asMap().keys) {
                original.updateData { fields.toMutablePreferences().apply { remove(key) } }
                assertNull(key.name, sessions.session.first())
            }
            original.updateData { fields }
            val restored = requireNotNull(sessions.session.first())
            assertEquals(0.0, restored.traveledDistanceMeters, 0.0)
            assertTrue(restored.courseRoute.isEmpty())
            original.edit { it[stringPreferencesKey("course_route")] = "37.1,127.1;bad;37;48,x;?,124;37.2,127.3" }
            assertEquals(listOf(GeoPoint(37.1,127.1), GeoPoint(37.2,127.3)), sessions.session.first()?.courseRoute)
            original.edit { it[stringPreferencesKey("status")] = "future" }
            assertNull(sessions.session.first())
        } finally {
            original.updateData { previous }
        }
        Unit
    }

    @Test
    fun `측정 중 기록이 손상되면 완료 확인을 막고 다음 정상 기록이 오면 복구한다`() = runBlocking {
        val disk = fixture("ActivePracticeSessionStore", "ActivePracticeSessionDataStore")
        val key = stringPreferencesKey("active")
        val fake = mockk<AuthTokenStore>()
        coEvery { fake.getTokens() } returns AuthTokens("synthetic", "fixture", "stub")
        val sessions = ActivePracticeSessionStore(app, fake)
        val previous = disk.data.first()
        try {
            for (record in listOf("broken", """{"placeType":"UNKNOWN","placeId":27}""")) {
                disk.edit { it[key] = record }
                assertNull(sessions.read())
                assertNull(sessions.observe().first())
                if (record == "broken") assertFalse(sessions.confirmArrival(27))
            }
            val active = ActivePracticeSession(13, "공원", PlaceType.PARKING, Instant.EPOCH,
                practiceId = 45L, isMeasured = false)
            sessions.save(active)
            assertEquals(active, sessions.read())
            assertTrue(sessions.confirmArrival(13))
            assertEquals(active.copy(isArrivalConfirmed = true), sessions.observe().first())
        } finally {
            disk.updateData { previous }
        }
    }
}
