package com.dororong.rodi.core.data.repository
import com.dororong.rodi.core.data.mapper.toApiValue
import com.dororong.rodi.core.data.source.remote.model.member.SortTagsRequest

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.mock.*
import com.dororong.rodi.core.data.source.local.datastore.ReportedReviewPreferences
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.place.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class IsolationBoundaryTest {
    @Test
    fun `서버 장소와 유형과 좌표가 모두 같은 예시만 숨기고 지도와 목록의 순서를 일치시킨다`() {
        val server = PlaceCoordinate(41L, PlaceType.COURSE, "동쪽", "서울", GeoPoint(37.0,127.0))
        val sample = server.copy(id = -1)
        val other = sample.copy(id = -2, type = PlaceType.PARKING)
        val next = sample.copy(id = 0, point = GeoPoint(37.01,127.0))
        val cases = listOf(sample,other,next,server,server.copy(id=43))
        val rows = cases.map { PlaceSummary(it.id, it.type, it.name, it.address, it.point, null,
            emptyList(), null, null, null, null, false) }
        val expected = listOf(-2L, 0L, 41L, 43L)
        assertEquals(expected, cases.preferServerCoordinates().map { it.id })
        assertEquals(expected, rows.preferServerSummaries().map { it.id })
        assertEquals(listOf(sample), listOf(sample).preferServerCoordinates())
    }

    @Test
    fun `신고 목록에 동시 추가한 번호를 중복 없이 복원하고 초기화 뒤 이전 번호를 남기지 않는다`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val prefs = ReportedReviewPreferences(app)
        prefs.clear()
        assertEquals(emptySet<Long>(), prefs.reportedReviewIds.first())
        coroutineScope { listOf(9L, 9L, 10L, Long.MAX_VALUE).map { id -> async { prefs.add(id) } }.awaitAll() }
        val reloaded = ReportedReviewPreferences(app)
        assertEquals(setOf(9L,10L,Long.MAX_VALUE), reloaded.reportedReviewIds.first())
        reloaded.clear()
        assertEquals(emptySet<Long>(), prefs.reportedReviewIds.first())
    }

    @Test
    fun `테스트 응답은 쿼리가 달라도 등록한 경로만 덮고 취소 후 기본 처리로 복귀한다`() {
        // 맨 마지막 앱 인터셉터가 모든 미등록 요청에 응답하므로 DNS·소켓을 사용하지 않는다.
        val client = NetworkModule.provideOkHttpClient().newBuilder()
            .dns(object : Dns { override fun lookup(hostname: String): List<java.net.InetAddress> = error("unexpected DNS") })
            .addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(418).message("local").body("local".toResponseBody()).build()
            }.build()
        fun read(path: String): Pair<Int,String> {
            val request = Request.Builder().url("https://fixture.invalid/v2/" + path).build()
            return client.newCall(request).execute().use { it.code to it.body!!.string() }
        }
        assertEquals(418 to "local", read("places"))
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val job = launch {
                MockResponseRegistry.withMocks(mapOf("/places" to "[]")) {
                    assertEquals(200 to "[]", read("places?q=1"))
                    assertEquals(418 to "local", read("places/7"))
                    started.complete(Unit)
                    awaitCancellation()
                }
            }
            started.await()
            job.cancelAndJoin()
        }
        assertEquals(418 to "local", read("places"))
    }

    @Test
    fun `모든 정렬 필터의 서버 코드는 선택 순서를 유지하며 서로 다른 값으로 직렬화된다`() {
        val ordered = listOf(PracticeType.MERGING, PracticeType.NARROW_ROAD, PracticeType.UNPROTECTED_LEFT_TURN,
            PracticeType.CORNERING, PracticeType.HIGHWAY_ENTRY, PracticeType.ROUNDABOUT,
            PracticeType.STRAIGHT, PracticeType.U_TURN, PracticeType.PARKING, PracticeType.LANE_CHANGE,
            PracticeType.MULTILANE, PracticeType.LEFT_RIGHT_TURN, PracticeType.INTERSECTION)
        assertEquals(PracticeType.entries.toSet(), ordered.toSet())
        val request = SortTagsRequest(ordered.map(PracticeType::toApiValue))
        val json = NetworkModule.provideJson()
        val body = json.encodeToString(SortTagsRequest.serializer(), request)
        val expected = """{"sortTags":["MERGING","NARROW_ROAD","UNPROTECTED_LEFT_TURN","CORNERING","HIGHWAY_ENTRY",
            "ROUNDABOUT","STRAIGHT","U_TURN","PARKING","LANE_CHANGE","MULTILANE","LEFT_RIGHT_TURN","INTERSECTION"]}"""
        assertEquals(json.parseToJsonElement(expected), json.parseToJsonElement(body))
    }

}
