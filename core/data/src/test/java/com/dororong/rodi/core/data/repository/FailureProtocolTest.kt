package com.dororong.rodi.core.data.repository
import com.dororong.rodi.core.data.mock.LocalTestPlaces
import com.dororong.rodi.core.data.source.local.datastore.SavedPlaceLocalDataSource
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.model.auth.AuthException
import kotlinx.coroutines.flow.flowOf

import com.dororong.rodi.core.data.cache.PracticeRecordPresenceCache
import com.dororong.rodi.core.data.source.local.security.AuthTokenStore
import com.dororong.rodi.core.data.source.local.security.AuthTokens
import com.dororong.rodi.core.data.source.remote.api.*
import com.dororong.rodi.core.data.source.remote.network.ApiEnvelope
import com.dororong.rodi.core.domain.model.course.CourseReportException
import com.dororong.rodi.core.domain.model.practice.PracticeException
import com.dororong.rodi.core.domain.model.review.ReviewException
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response

class FailureProtocolTest {
    private val store = mockk<AuthTokenStore>().also {
        coEvery { it.getTokens() } returns AuthTokens("synthetic", "fixture", "test")
    }
    private val practice = mockk<PracticeApi>()
    private val reviews = mockk<ReviewApi>()
    private val courses = mockk<CourseApi>()
    private val cache = PracticeRecordPresenceCache()
    private val visits = PracticeRepositoryImpl(practice, store, cache)
    private val reviewRepo = ReviewRepositoryImpl(reviews, store, mockk(relaxed = true))
    private val reports = CourseReportRepositoryImpl(courses, store, Json)
    private fun <T> failure(code: String, msg: String = "") = ApiEnvelope<T>(
        isSuccess = false, code = code, message = msg, data = null,
    )
    private fun http(code: Int, body: String = "") = HttpException(
        Response.error<Any>(code, body.toResponseBody("application/json".toMediaType()))
    )

    @Test
    fun `방문 실패는 본문과 HTTP 상태를 동일하게 해석하고 방문 캐시를 갱신하지 않는다`() = runTest {
        val matrix = mapOf(
            400 to PracticeException.InvalidRequest::class,
            401 to PracticeException.AuthenticationRequired::class,
            403 to PracticeException.Forbidden::class,
            404 to PracticeException.NotFound::class,
            409 to PracticeException.SkipReasonAlreadySubmitted::class,
            503 to PracticeException.Unexpected::class,
        )
        cache.set(false)
        for ((code, expected) in matrix) {
            coEvery { practice.recordVisit(83L, any()) } returns failure("PRACTICE_${code}_2")
            val envelope = runCatching { visits.recordVisit(83L, 100) }.exceptionOrNull()
            assertEquals(expected, envelope?.let { it::class }, "body $code")
            assertEquals(false, cache.get())
            val cause = http(code)
            coEvery { practice.recordVisit(83L, any()) } throws cause
            val transport = runCatching { visits.recordVisit(83L, 100) }.exceptionOrNull()
            assertEquals(expected, transport?.let { it::class }, "http $code")
            assertSame(cause, transport?.cause)
            assertEquals(false, cache.get())
        }
    }

    @Test
    fun `후기 조회에서는 수정과 등록용 충돌 메시지를 사용하지 않는다`() = runTest {
        val matrix = mapOf(
            400 to ReviewException.InvalidRequest::class,
            401 to ReviewException.AuthenticationRequired::class,
            403 to ReviewException.Forbidden::class,
            404 to ReviewException.NotFound::class,
            409 to ReviewException.Unexpected::class,
            500 to ReviewException.Unexpected::class,
        )
        for ((code, expected) in matrix) {
            coEvery { reviews.getReview(3L) } returns failure("REVIEW_${code}_8")
            val body = runCatching { reviewRepo.getReview(3L) }.exceptionOrNull()
            assertEquals(expected, body?.let { it::class }, "body $code")
            coEvery { reviews.getReview(3L) } throws http(code, "not-json")
            val transport = runCatching { reviewRepo.getReview(3L) }.exceptionOrNull()
            assertEquals(expected, transport?.let { it::class }, "http $code")
        }
    }

    @Test
    fun `신고 폼 오류는 서버 사유를 우선하고 잘못된 본문은 상태 코드로 복구한다`() = runTest {
        val matrix = listOf(
            Triple("COURSE_400_1", CourseReportException.OwnCourse::class, "신고하지 못했어요."),
            Triple("COURSE_400_3", CourseReportException.InvalidRequest::class, "신고하지 못했어요."),
            Triple("AUTH_401", CourseReportException.AuthenticationRequired::class, "로그인이 필요합니다."),
            Triple("COURSE_404", CourseReportException.Unavailable::class, "신고하지 못했어요."),
            Triple("SERVER_503", CourseReportException.Unexpected::class, "신고하지 못했어요."),
        )
        for ((code, expected, fallback) in matrix) {
            coEvery { courses.getReportForm() } returns failure(code, "  ")
            val body = runCatching { reports.getReportForm() }.exceptionOrNull()
            assertEquals(expected, body?.let { it::class })
            assertEquals(fallback, body?.message)
            coEvery { courses.getReportForm() } throws http(400, """{"code":"$code","message":"사유"}""")
            val transport = runCatching { reports.getReportForm() }.exceptionOrNull()
            assertEquals(expected, transport?.let { it::class })
            assertEquals(if (code == "SERVER_503") fallback else "사유", transport?.message)
        }
        for (body in listOf("", "{}", """{"message":null}""", """{"message":" "}""")) {
            coEvery { courses.getReportForm() } throws http(401, body)
            val error = runCatching { reports.getReportForm() }.exceptionOrNull()
            assertTrue(error is CourseReportException.AuthenticationRequired)
            assertEquals("로그인이 필요합니다.", error?.message)
        }
    }

    @Test
    fun `요청 취소를 네트워크 오류로 바꾸지 않고 로그인 전에는 방문 요청을 보내지 않는다`() = runTest {
        val cancelled = CancellationException("화면 닫힘")
        coEvery { practice.register(11L) } throws cancelled
        coEvery { courses.getReportForm() } throws cancelled
        coEvery { reviews.getReview(1L) } throws cancelled
        assertSame(cancelled, runCatching { visits.register(11L) }.exceptionOrNull())
        assertSame(cancelled, runCatching { reports.getReportForm() }.exceptionOrNull())
        assertSame(cancelled, runCatching { reviewRepo.getReview(1L) }.exceptionOrNull())
        coEvery { practice.register(11L) } throws IOException()
        assertTrue(runCatching { visits.register(11L) }.exceptionOrNull() is PracticeException.Network)
        coEvery { store.getTokens() } returns null
        assertTrue(runCatching { visits.register(9L) }.exceptionOrNull() is PracticeException.AuthenticationRequired)
        coVerify(exactly = 0) { practice.register(9L) }
        assertNull(cache.get())
    }

    private val api = mockk<PlaceApi>()
    private val saved = mockk<SavedPlaceLocalDataSource>(relaxUnitFun = true)
    private val places = PlaceRepositoryImpl(api, saved, store, Json)

    @Test
    fun `삭제된 코스는 재시도를 유도하지 않고 HTTP 상태와 오류 본문이 달라도 삭제 사유를 유지한다`() = runTest {
        for ((code, expected) in listOf("COURSE_404_2" to PlaceException.NotFound::class,
            "LOGIN_401" to PlaceException.AuthenticationRequired::class, "PLACE_404" to PlaceException.NotFound::class,
            "SERVICE_500" to PlaceException.Unexpected::class)) {
            coEvery { api.getPlaceDetail(38L) } returns failure(code, "원격 오류")
            val error = runCatching { places.getPlaceDetail(38L) }.exceptionOrNull()
            assertEquals(expected, error?.let { it::class })
            assertEquals(if (code == "COURSE_404_2") "삭제된 코스예요." else "원격 오류", error?.message)
        }
        for ((code, body, expected) in listOf(
            Triple(403, """{"code":"COURSE_404_2"}""", PlaceException.NotFound::class),
            Triple(401, "{}", PlaceException.AuthenticationRequired::class),
            Triple(404, """{"code":null}""", PlaceException.NotFound::class),
            Triple(500, "<html>", PlaceException.Unexpected::class),
        )) {
            val cause = http(code, body)
            coEvery { api.getPlaceDetail(38L) } throws cause
            val error = runCatching { places.getPlaceDetail(38L) }.exceptionOrNull()
            assertEquals(expected, error?.let { it::class })
            assertSame(cause, error?.cause)
            if (code == 403) assertEquals("삭제된 코스예요.", error?.message)
        }
        coEvery { api.getPlaceDetail(38L) } throws IOException()
        assertTrue(runCatching { places.getPlaceDetail(38L) }.exceptionOrNull() is PlaceException.Network)
    }

    @Test
    fun `세션 만료 때와 서버 저장 거절 때 로컬 북마크를 먼저 제거하지 않는다`() = runTest {
        val item = LocalTestPlaces.detail().copy(id = 33L)
        assertEquals(requireNotNull(store.getTokens()).sessionId, places.currentSessionId())
        coEvery { api.unbookmark(33L) } returns failure("AUTH_401")
        assertTrue(runCatching { places.setBookmarked(item, false) }.exceptionOrNull() is PlaceException.AuthenticationRequired)
        coEvery { store.getTokens() } returns null
        assertNull(places.currentSessionId())
        assertTrue(runCatching { places.setBookmarked(item, false) }.exceptionOrNull() is PlaceException.AuthenticationRequired)
        coVerify(exactly = 1) { api.unbookmark(33L) }
        coVerify(exactly = 0) { saved.setBookmarked(any(), any()) }
        assertTrue(runCatching { reviewRepo.getReview(92L) }.exceptionOrNull() is ReviewException.AuthenticationRequired)
        coVerify(exactly = 0) { reviews.getReview(92L) }
    }

    @Test
    fun `디버그용 코스는 조회와 북마크를 로컬에서만 처리하고 화면 밖은 제외한다`() = runTest {
        val pin = LocalTestPlaces.coordinate()
        val here = pin.point
        val query = PlaceViewportQuery(here, here, here)
        assertTrue(LocalTestPlaces.containedIn(query))
        for (outside in listOf(query.copy(northEast = here.copy(lat = here.lat - 0.001)),
            query.copy(southWest = here.copy(lat = here.lat + 0.001)),
            query.copy(northEast = here.copy(lng = here.lng - 0.001)), query.copy(southWest = here.copy(lng = here.lng + 0.001)))) {
            assertFalse(LocalTestPlaces.containedIn(outside))
        }
        every { saved.observeSavedPlaces() } returnsMany listOf(flowOf(emptyList()), flowOf(listOf(LocalTestPlaces.summary())))
        val first = places.getPlaceDetail(pin.id)
        assertFalse(first.isBookmarked)
        places.setBookmarked(first, true)
        assertTrue(places.getPlaceDetail(pin.id).isBookmarked)
        coVerify(exactly = 1) { saved.setBookmarked(first, true) }
        verify { api wasNot Called }
    }

    @Test
    fun `성공 표시만 있고 데이터가 누락된 조회는 성공으로 처리하지 않으며 내부 오류와 인증 오류를 구분한다`() = runTest {
        for (msg in listOf("", "서버 확인 필요")) {
            coEvery { reviews.getReview(4L) } returns ApiEnvelope(true, "OK", msg, null)
            coEvery { practice.register(4L) } returns ApiEnvelope(true, "OK", msg, null)
            coEvery { api.getPlaceDetail(4L) } returns ApiEnvelope(true, "OK", msg, null)
            val reviewError = runCatching { reviewRepo.getReview(4L) }.exceptionOrNull()
            val visitError = runCatching { visits.register(4L) }.exceptionOrNull()
            val placeError = runCatching { places.getPlaceDetail(4L) }.exceptionOrNull()
            assertTrue(reviewError is ReviewException.Unexpected)
            assertTrue(visitError is PracticeException.Unexpected)
            assertTrue(placeError is PlaceException.Unexpected)
            assertEquals(msg.ifBlank { "응답 데이터가 없습니다." }, placeError?.message)
        }
        coEvery { practice.register(4L) } throws AuthException.NotAuthenticated("세션 만료")
        assertTrue(runCatching { visits.register(4L) }.exceptionOrNull() is PracticeException.AuthenticationRequired)
        coEvery { practice.register(4L) } throws IllegalStateException()
        assertTrue(runCatching { visits.register(4L) }.exceptionOrNull() is PracticeException.Unexpected)
        coEvery { reviews.deleteReview(4L) } returns failure("REVIEW_400_2", "대상 아님")
        assertTrue(runCatching { reviewRepo.deleteReview(4L) }.exceptionOrNull() is ReviewException.PlaceNotReviewable)
    }

    @Test
    fun `알 수 없는 전송 상태는 권한 거부나 후기 충돌로 바꾸지 않고 원인을 남긴다`() = runTest {
        for (code in listOf(402, 405, 406, 407, 408, 429)) {
            val cause = http(code)
            coEvery { practice.register(1L) } throws cause
            coEvery { reviews.getReview(1L) } throws cause
            val visit = runCatching { visits.register(1L) }.exceptionOrNull()
            val review = runCatching { reviewRepo.getReview(1L) }.exceptionOrNull()
            assertTrue(visit is PracticeException.Unexpected)
            assertTrue(review is ReviewException.Unexpected)
            assertSame(cause, visit?.cause)
            assertSame(cause, review?.cause)
        }
        for (body in listOf("{}", """{"code":null,"message":null}""", """{"code":"REVIEW_400_2"}""")) {
            coEvery { reviews.getReview(1L) } throws http(400, body)
            val error = runCatching { reviewRepo.getReview(1L) }.exceptionOrNull()
            if ("REVIEW_400_2" in body) assertTrue(error is ReviewException.PlaceNotReviewable)
            else assertTrue(error is ReviewException.InvalidRequest)
        }
    }

}
