package com.dororong.rodi.core.data.source.local.datastore

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.domain.model.entry.*
import com.dororong.rodi.core.domain.model.onboarding.*
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.place.*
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
class LocalRecoveryTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `게스트 가입을 시작할 때 예전 동의와 웹 주소를 제거하고 완료 후 요청 기록은 유지한다`() = runBlocking {
        val store = EntryPreferences(context)
        store.clear()
        assertFalse(store.hasRequestedLocationPermission.first())
        assertFalse(store.hasRequestedNotificationPermission.first())
        assertEquals(EntryProgress(), store.progress.first())
        store.grantGuestAccess()
        assertTrue(store.hasGuestAccess.first())
        assertEquals(EntryMode.GUEST_BROWSE, store.progress.first().mode)
        val prior = EntryProgress(EntryMode.GUEST_BROWSE, EntryProgressStep.CAREER,
            "https://example.invalid/terms", true, true, true, true, true, true)
        store.saveProgress(prior)
        assertEquals(prior, EntryPreferences(context).progress.first())
        store.start(EntryMode.GUEST_SIGN_UP)
        assertEquals(false, store.isCompleted.first())
        assertEquals(EntryProgress(EntryMode.GUEST_SIGN_UP, EntryProgressStep.NICKNAME), store.progress.first())
        store.clearGuestAccess()
        assertFalse(store.hasGuestAccess.first())
        store.markNotificationPermissionRequested()
        assertFalse(store.hasRequestedLocationPermission.first())
        store.markLocationPermissionRequested()
        store.setCompleted()
        assertEquals(true, store.isCompleted.first())
        assertTrue(store.hasRequestedLocationPermission.first())
        assertTrue(store.hasRequestedNotificationPermission.first())
        assertEquals(EntryProgressStep.TERMS, store.progress.first().step)
        store.clear()
        assertFalse(store.hasRequestedNotificationPermission.first())
    }

    @Test
    fun `동기화 대기 중의 설문 순서를 보존하고 성공하면 일회성 동기화 승인을 해제한다`() = runBlocking {
        val store = OnboardingPreferences(context)
        store.clear()
        assertFalse(store.isSyncPending.first())
        assertFalse(store.isSyncAuthorized.first())
        assertFalse(store.isInitialFilterTagsApplied.first())
        val ordered = PracticeSituation.entries.take(3).reversed()
        val profile = OnboardingProfile(nickname = "연습자", drivingPeriod = DrivingPeriod.entries.last(),
            recentFrequency = RecentDrivingFrequency.entries.last(), practiceSituations = ordered,
            vehicleType = VehicleType.entries.first(), goal = "출퇴근")
        store.savePendingProfile(profile)
        assertTrue(store.isSyncPending.first())
        assertEquals(ordered, OnboardingPreferences(context).profile.first().practiceSituations)
        store.authorizeSync()
        assertTrue(store.isSyncAuthorized.first())
        store.markInitialFilterTagsApplied()
        store.clearSyncPending()
        assertFalse(store.isSyncPending.first())
        assertFalse(store.isSyncAuthorized.first())
        assertTrue(store.isInitialFilterTagsApplied.first())
        assertEquals("출퇴근", store.profile.first().goal)
        store.saveProfile(OnboardingProfile(nickname = "새로운 연습자"))
        assertEquals(OnboardingProfile(nickname = "새로운 연습자"), store.profile.first())
        store.clear()
        assertEquals(OnboardingProfile(), store.profile.first())
    }

    @Test
    fun `주차장과 코스의 서로 다른 저장 정보를 복원하고 재저장 시 같은 장소를 중복하지 않는다`() = runBlocking {
        val source = SavedPlaceLocalDataSource(context, NetworkModule.provideJson())
        val a = PlaceDetail(731, PlaceType.COURSE, "원형 교차로", "공원로", GeoPoint(37.1, 127.0),
            listOf(PracticeType.ROUNDABOUT), 2, true, CoursePlaceDetail("직진", emptyList(), 1300, emptyList()), null)
        val b = a.copy(id = 732, name = "주차장", type = PlaceType.PARKING, course = null,
            practiceTypes = listOf(PracticeType.PARKING), parking = ParkingPlaceDetail(null, null, null, null,
                42, false, null, ParkingOperatingHours("08:00 - 20:00", null, null)))
        source.setBookmarked(a, true)
        source.setBookmarked(b, true)
        source.setBookmarked(a.copy(name = "수정된 이름"), true)
        val items = SavedPlaceLocalDataSource(context, NetworkModule.provideJson()).observeSavedPlaces().first()
        assertEquals(2, items.size)
        val course = items.single { it.id == a.id }
        assertEquals("수정된 이름", course.name)
        assertEquals(1300, course.distanceMeters)
        assertEquals(listOf(PracticeType.ROUNDABOUT), course.practiceTypes)
        val park = items.single { it.id == b.id }
        assertEquals(42, park.capacity)
        assertEquals("08:00", park.openTime)
        assertNull(park.distanceMeters)
        source.setBookmarked(a, false)
        assertEquals(listOf(park), source.observeSavedPlaces().first())
        source.setBookmarked(b, false)
        assertTrue(source.observeSavedPlaces().first().isEmpty())
    }
}
