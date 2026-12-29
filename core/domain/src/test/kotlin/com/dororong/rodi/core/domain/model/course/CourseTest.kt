package com.dororong.rodi.core.domain.model.course

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CourseTest {
    private fun point(order: Int, type: WaypointType, name: String, lat: Double = order.toDouble()) =
        Waypoint(order, type, name, lat, lat + 100, "$name 주소", category = "")

    private fun course(
        region: String = "seoul",
        difficulty: Int = 3,
        features: CourseFeatures = CourseFeatures(),
        waypoints: List<Waypoint> = listOf(point(0, WaypointType.START, "출발"), point(9, WaypointType.END, "도착")),
        itemType: RodiItemType = RodiItemType.COURSE,
    ) = Course(
        id = 1, courseName = "한강 코스", courseNickname = "", areaName = "강남", region = region, difficulty = difficulty,
        trafficDensity = null, source = "", sourceUrl = "", crawledAt = "", waypoints = waypoints, features = features,
        recommendation = 4, caution = "", bestTime = "", enrichedDescription = "설명", itemType = itemType,
    )

    @Test
    fun `지역 코드를 한글 이름으로 바꾸고 모르는 지역은 받은 값을 그대로 보여 준다`() {
        val names = mapOf(
            "seoul" to "서울", "busan" to "부산", "daegu" to "대구", "incheon" to "인천", "gwangju" to "광주",
            "daejeon" to "대전", "ulsan" to "울산", "sejong" to "세종", "gyeonggi" to "경기", "gangwon" to "강원",
            "chungnam" to "충남", "chungbuk" to "충북", "jeonnam" to "전남", "jeonbuk" to "전북",
            "gyeongnam" to "경남", "gyeongbuk" to "경북", "jeju" to "제주", "dokdo" to "dokdo",
        )
        assertEquals(names.mapValues { "${it.value} 강남" }, names.mapValues { course(region = it.key).regionDisplay })
    }

    @Test
    fun `연습 특징마다 해당 태그 하나만 붙고 좌회전과 우회전은 같은 태그가 된다`() {
        val none = CourseFeatures()
        val expected = mapOf(
            none to emptySet(),
            none.copy(straightDriving = true) to setOf(PracticeTag.STRAIGHT),
            none.copy(intersection = true) to setOf(PracticeTag.INTERSECTION),
            none.copy(leftTurn = true) to setOf(PracticeTag.TURN),
            none.copy(rightTurn = true) to setOf(PracticeTag.TURN),
            none.copy(laneChange = true) to setOf(PracticeTag.LANE_CHANGE),
            none.copy(parking = true) to setOf(PracticeTag.PARKING),
            none.copy(highway = true) to setOf(PracticeTag.HIGHWAY),
            none.copy(highwayEntry = true) to setOf(PracticeTag.HIGHWAY_ENTRY),
            none.copy(nightDriving = true) to setOf(PracticeTag.NIGHT),
            none.copy(alley = true) to setOf(PracticeTag.ALLEY),
        )
        expected.forEach { (features, tags) -> assertEquals(tags, course(features = features).tags, "$features") }
    }

    @Test
    fun `난이도가 범위를 벗어나면 가장 가까운 단계로 맞춘다`() {
        assertEquals(
            listOf(Difficulty.LV1, Difficulty.LV1, Difficulty.LV3, Difficulty.LV5, Difficulty.LV5),
            listOf(0, 1, 3, 5, 9).map { runCatching { course(difficulty = it).difficultyEnum }.getOrNull() },
        )
    }

    @Test
    fun `경유지는 순서대로 정렬해 출발지와 도착지 사이에 둔다`() {
        val course = course(
            waypoints = listOf(
                point(9, WaypointType.END, "도착"), point(2, WaypointType.WAYPOINT, "둘째"),
                point(0, WaypointType.START, "출발"), point(1, WaypointType.WAYPOINT, "첫째"),
            ),
        )
        assertEquals(listOf("출발", "첫째", "둘째", "도착"), course.allPoints.map { it.name })
        assertEquals(CoursePoint("도착", 9.0, 109.0), course.destination)
        assertEquals("출발 주소", course.roadAddress)
        assertEquals("", course.jibunAddress)
    }

    @Test
    fun `출발지가 없으면 임의의 지점을 출발지로 쓰지 않는다`() {
        val course = course(waypoints = listOf(point(9, WaypointType.END, "도착")))
        assertThrows(NoSuchElementException::class.java) { course.origin }
    }

    @Test
    fun `주차장 항목만 주차장으로 본다`() {
        assertTrue(course(itemType = RodiItemType.PARKING).isParking)
        assertFalse(course().isParking)
    }

    @Test
    fun `등록 요청의 잘못된 항목마다 무엇이 잘못됐는지 알린다`() {
        fun at(type: RegistrationWaypointType, name: String = "곳", address: String = "주소") =
            RegistrationWaypoint(type, name, address, lat = 1.0, lng = 2.0)
        val start = at(RegistrationWaypointType.START)
        val via = at(RegistrationWaypointType.VIA)
        val end = at(RegistrationWaypointType.DESTINATION)
        val valid = CourseRegistrationRequest("주소", 100, listOf(start, via, end), listOf("A", "B"), "", "")
        valid.validateForSubmission()
        valid.copy(waypoints = listOf(start, end)).validateForSubmission()

        val wrong = mapOf(
            valid.copy(address = " ") to "출발지 주소가 필요합니다.",
            valid.copy(distanceMeters = 0) to "실제 주행거리가 필요합니다.",
            valid.copy(waypoints = listOf(start)) to "출발지와 도착지가 필요합니다.",
            valid.copy(waypoints = listOf(via, end)) to "출발지가 필요합니다.",
            valid.copy(waypoints = listOf(start, via)) to "도착지가 필요합니다.",
            valid.copy(waypoints = listOf(start, end, end)) to "경유지 순서가 올바르지 않습니다.",
            valid.copy(waypoints = listOf(start, at(RegistrationWaypointType.VIA, name = ""), end)) to "모든 위치 정보가 필요합니다.",
            valid.copy(waypoints = listOf(start, at(RegistrationWaypointType.VIA, address = ""), end)) to "모든 위치 정보가 필요합니다.",
            valid.copy(practiceTypes = emptyList()) to "연습 유형은 한 개 이상 중복 없이 선택해야 합니다.",
            valid.copy(practiceTypes = listOf("A", "A")) to "연습 유형은 한 개 이상 중복 없이 선택해야 합니다.",
        )
        wrong.forEach { (request, message) ->
            assertEquals(message, assertThrows(IllegalArgumentException::class.java) { request.validateForSubmission() }.message)
        }
    }

    @Test
    fun `공백만 적은 초안은 저장할 내용이 없는 것으로 본다`() {
        assertFalse(CourseDraft(caution = " ", description = "\n").isMeaningful)
        assertTrue(CourseDraft(description = "메모").isMeaningful)
        assertTrue(CourseDraft(caution = "주의").isMeaningful)
        assertTrue(CourseDraft(selectedPracticeTypeCodes = listOf("A")).isMeaningful)
    }
}
