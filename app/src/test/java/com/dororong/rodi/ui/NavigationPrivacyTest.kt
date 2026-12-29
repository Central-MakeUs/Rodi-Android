package com.dororong.rodi.ui

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NavigationPrivacyTest {
    @Test
    fun `백스택을 복원해도 분석 화면 이름에 좌표와 후기 내용과 식별자를 전달하지 않는다`() {
        val query = SearchRoute(37.123456, 127.987654)
        val restored = Json.decodeFromString<SearchRoute>(Json.encodeToString(query))
        assertEquals(query, restored)
        assertEquals("Search", restored.toClarityScreenName())
        assertEquals("Search", SearchRoute(0.0, 0.0).toClarityScreenName())
        val reason = PracticeSkipReasonRoute(924781L)
        val resume = Json.decodeFromString<PracticeSkipReasonRoute>(Json.encodeToString(reason))
        assertEquals(reason, resume)
        assertEquals("PracticeSkipReason", resume.toClarityScreenName())
        for (review in listOf(ReviewWriteRoute(45, "연습장"), ReviewWriteRoute(45, "연습장", 811))) {
            val decoded = Json.decodeFromString<ReviewWriteRoute>(Json.encodeToString(review))
            assertEquals(review, decoded)
            assertNull(decoded.toClarityScreenName())
        }
        assertNull(MyPostsRoute.toClarityScreenName())
        assertNull(PracticeRecordsRoute.toClarityScreenName())
    }

    @Test
    fun `필수 인자가 없는 저장본은 임의의 장소나 연습 기록으로 복원하지 않는다`() {
        assertTrue(runCatching { Json.decodeFromString<SearchRoute>("""{"latitude":0.0}""") }.isFailure)
        assertTrue(runCatching { Json.decodeFromString<ReviewWriteRoute>("""{"placeName":"학교"}""") }.isFailure)
        assertTrue(runCatching { Json.decodeFromString<PracticeSkipReasonRoute>("{}") }.isFailure)
        val legacy = Json.decodeFromString<ReviewWriteRoute>("""{"placeId":42,"placeName":"학교"}""")
        assertEquals(ReviewWriteRoute(42L, "학교", null), legacy)
    }
}
