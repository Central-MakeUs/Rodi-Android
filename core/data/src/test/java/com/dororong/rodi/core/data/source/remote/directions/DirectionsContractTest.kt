package com.dororong.rodi.core.data.source.remote.directions

import com.dororong.rodi.core.domain.model.course.CoursePoint
import java.lang.reflect.InvocationTargetException
import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 외부 요청 없이 URL 조립과 응답 파싱의 경계를 검사한다. HTTP 연결은 생성하지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class DirectionsContractTest {
    private val client = KakaoDirectionsClient()
    private val parser = client.javaClass.getDeclaredMethod("parseRouteData", String::class.java)
        .apply { isAccessible = true }
    private fun parse(payload: String) = parser.invoke(client, payload) as KakaoDirectionsClient.RouteResult

    @Test
    fun `구간별 거리와 경계점을 유지하고 짝이 없는 마지막 경도는 버린다`() {
        val route = parse("""{"routes":[{"result_code":0,"sections":[
            {"distance":150,"roads":[{"vertexes":[127.0,37.1,127.1,37.2]}, {}, {"vertexes":[127.2,37.3,127.3]}]},
            {"distance":200,"roads":[{"vertexes":[127.2,37.3,127.4,37.5]}]}
        ]}]}""")
        assertTrue(route.isRealRoute)
        assertEquals(350, route.totalDistanceMeters)
        assertEquals(listOf(37.1, 37.2, 37.3, 37.3, 37.5), route.points.map { it.latitude })
        assertEquals(listOf(127.0, 127.2, 127.4), route.snappedPoints.map { it.longitude })
        assertEquals(listOf(37.1, 37.3, 37.5), route.snappedPoints.map { it.latitude })
    }

    @Test
    fun `경로 없음과 서버 거절 및 좌표가 없는 구간은 서로 다른 결과다`() {
        for (payload in listOf("{}", """{"routes":[]}""", """{"routes":[{"result_code":0}]}""")) {
            val result = parse(payload)
            assertFalse(result.isRealRoute)
            assertTrue(result.points.isEmpty())
        }
        val error = assertThrows(InvocationTargetException::class.java) {
            parse("""{"routes":[{"result_code":105,"result_msg":"invalid"}]}""")
        }
        assertTrue(error.cause is IllegalStateException)
        assertTrue(error.cause!!.message!!.contains("105"))
        val partial = parse("""{"routes":[{"result_code":0,"sections":[{"distance":41},{"roads":[{}]}]}]}""")
        assertEquals(41, partial.totalDistanceMeters)
        assertTrue(partial.snappedPoints.isEmpty())
    }

    @Test
    fun `경유지 순서와 경도 위도 순서를 보존하며 빈 경유지와 장소명은 요청에 넣지 않는다`() {
        val buildUrl = client.javaClass.getDeclaredMethod("buildUrl",
            CoursePoint::class.java, List::class.java, CoursePoint::class.java).apply { isAccessible = true }
        val a = CoursePoint("private-origin", 37.0, 127.0)
        val b = CoursePoint("private-destination", 37.1, 127.1)
        fun query(stops: List<CoursePoint>): Map<String, String> {
            val uri = URI(buildUrl.invoke(client, a, stops, b) as String)
            assertEquals("https", uri.scheme)
            assertFalse(uri.toString().contains("private-"))
            return uri.rawQuery.split("&").associate {
                it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
        }
        val direct = query(emptyList())
        assertEquals("127.0,37.0", direct["origin"])
        assertEquals("127.1,37.1", direct["destination"])
        assertFalse("waypoints" in direct)
        assertEquals("127.02,37.02|127.04,37.04", query(listOf(
            CoursePoint("private-1", 37.02, 127.02), CoursePoint("private-2", 37.04, 127.04)))["waypoints"])
    }
}
