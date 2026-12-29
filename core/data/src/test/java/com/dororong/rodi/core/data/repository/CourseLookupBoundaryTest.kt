package com.dororong.rodi.core.data.repository

import com.dororong.rodi.core.data.source.local.datastore.CourseSearchHistoryDataStore
import com.dororong.rodi.core.data.source.remote.api.KakaoLocalApi
import com.dororong.rodi.core.data.source.remote.model.kakao.*
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.core.domain.model.place.PlaceDetail
import com.dororong.rodi.core.domain.model.place.PlaceType
import com.dororong.rodi.core.domain.repository.PlaceRepository
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CourseLookupBoundaryTest {
    private val places = mockk<PlaceRepository>()
    private val api = mockk<KakaoLocalApi>()
    private val history = mockk<CourseSearchHistoryDataStore>(relaxUnitFun = true)
    private val repo = CourseLocationRepositoryImpl(places, api, history)
    private val point = GeoPoint(37.5, 127.0)
    private val entry = CourseLocationSuggestion("server-place-5", "동네", "", null, CourseLocationKind.PLACE,
        resolution = CourseLocationResolution.REQUIRES_PLACE_DETAIL)

    @Test
    fun `장소 상세 조회는 원본 번호를 우선하고 예전 검색 이력은 접두어 뒤 번호를 사용한다`() = runTest {
        val detail = PlaceDetail(5, PlaceType.COURSE, "코스", "대로", point, emptyList(), 0, false, null, null)
        coEvery { places.getPlaceDetail(5) } returns detail
        coEvery { places.getPlaceDetail(7) } returns detail.copy(id = 7)
        val legacy = repo.resolveSelection(entry)!!
        assertEquals("대로", legacy.address)
        assertEquals("코스", legacy.title)
        assertEquals(point, legacy.point)
        assertSame(legacy, repo.resolveSelection(legacy))
        assertEquals("server-place-7", repo.resolveSelection(entry.copy(sourceId = 7))!!.id)
        coVerify(exactly = 1) { places.getPlaceDetail(5) }
        coVerify(exactly = 1) { places.getPlaceDetail(7) }
        assertThrows<CourseRegistrationException.SelectionUnavailable> { repo.resolveSelection(entry.copy(id = "bad")) }
        assertThrows<CourseRegistrationException.SelectionUnavailable> {
            repo.resolveSelection(entry.copy(resolution = CourseLocationResolution.RESOLVED))
        }
    }

    @Test
    fun `지역 검색에 주소가 없으면 제목을 사용하고 잘못된 좌표는 건너뛴다`() = runTest {
        val region = entry.copy(kind = CourseLocationKind.REGION, resolution = CourseLocationResolution.REQUIRES_REGION_CENTER)
        coEvery { api.searchAddress(any(), "동네") } returns KakaoAddressSearchResponse(listOf(
            KakaoAddressDocument("무효", x = "?", y = "?"),
            KakaoAddressDocument("서울 중구", x = "127.0", y = "37.5"),
        ))
        coEvery { api.searchAddress(any(), "빈 결과") } returns KakaoAddressSearchResponse()
        val selected = repo.resolveSelection(region)!!
        assertEquals(point, selected.point)
        assertEquals("서울 중구", selected.address)
        assertEquals(CourseLocationResolution.RESOLVED, selected.resolution)
        assertThrows<CourseRegistrationException.SelectionUnavailable> {
            repo.resolveSelection(region.copy(address = "빈 결과"))
        }
        assertEquals(CourseLocationSearchResult(), repo.search("  "))
    }

    @Test
    fun `상세와 지역 및 역지오코딩 실패는 오류로 변환하지만 코루틴 취소는 보존한다`() = runTest {
        val region = entry.copy(resolution = CourseLocationResolution.REQUIRES_REGION_CENTER)
        for (problem in listOf(IllegalStateException("offline"), CancellationException("stop"))) {
            coEvery { places.getPlaceDetail(5) } throws problem
            coEvery { api.searchAddress(any(), any()) } throws problem
            coEvery { api.reverseGeocode(any(), point.lng, point.lat) } throws problem
            val errors = listOf(runCatching { repo.resolveSelection(entry) }.exceptionOrNull(),
                runCatching { repo.resolveSelection(region) }.exceptionOrNull(),
                runCatching { repo.reverseGeocode(point) }.exceptionOrNull())
            if (problem is CancellationException) {
                errors.forEach { assertSame(problem, it) }
            } else {
                errors.take(2).forEach { assertTrue(it is CourseRegistrationException.SelectionUnavailable) }
                assertTrue(errors.last() is CourseRegistrationException.AddressUnavailable)
            }
        }
    }

    @Test
    fun `역지오코딩은 없는 주소를 만들지 않고 유효한 지번 이력만 저장소로 보낸다`() = runTest {
        coEvery { api.reverseGeocode(any(), point.lng, point.lat) } returnsMany listOf(
            KakaoCoordinateAddressResponse(),
            KakaoCoordinateAddressResponse(listOf(KakaoCoordinateAddressDocument())),
            KakaoCoordinateAddressResponse(listOf(KakaoCoordinateAddressDocument(address = KakaoJibunAddress("산 7")))),
        )
        assertNull(repo.reverseGeocode(point))
        assertNull(repo.reverseGeocode(point))
        val valid = repo.reverseGeocode(point)!!
        assertEquals("산 7", valid.address)
        every { history.observe() } returns flowOf(listOf(valid))
        repo.saveRecent(valid)
        assertEquals(listOf(valid), repo.observeRecent().first())
        repo.deleteRecent(valid.id)
        repo.clearRecent()
        coVerifyOrder { history.save(valid); history.delete(valid.id); history.clear() }
    }
}
