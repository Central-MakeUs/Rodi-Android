package com.dororong.rodi.core.data.mapper

import com.dororong.rodi.core.data.source.remote.model.onboarding.*
import com.dororong.rodi.core.data.source.remote.model.place.*
import com.dororong.rodi.core.data.source.remote.model.review.*
import com.dororong.rodi.core.domain.model.course.*
import org.junit.Assert.*
import org.junit.Test

class RemoteBoundaryTest {
    private val longDrive = OnboardingOptionResponse("OVER_10_YEARS", "10년 이상", 2, skipsFollowUps = true)
    private val period = OnboardingQuestionResponse("drivingPeriod", 1, "SINGLE_SELECT", true, "기간",
        options = listOf(longDrive, OnboardingOptionResponse("YEARS_3_9", "3년 이상", 1)))
    private val condition = OnboardingShowWhenResponse("drivingPeriod", listOf(longDrive.code))
    private val goal = OnboardingQuestionResponse("drivingGoal", 2, "TEXT", false, "목표",
        maxLength = 30, showWhen = condition)
    private val first = OnboardingFormStepResponse(1, false, "기간", "", listOf(period))
    private val next = OnboardingFormStepResponse(2, true, "목표", "", listOf(goal))
    private val form = OnboardingFormResponse(listOf(next, first))

    @Test
    fun `설문은 서버 순서와 무관하게 필수 운전기간을 먼저 표시하고 잘못된 조건식을 거부한다`() {
        val steps = form.toDomain().steps
        assertEquals(listOf("YEARS_3_9", "OVER_10_YEARS"), steps.first().questions.single().options.map { it.code })
        assertTrue(steps.first().questions.single().options.last().skipsFollowUps)
        assertEquals(condition.anyOf, steps.last().questions.single().showWhen?.anyOf)
        for (bad in listOf(condition.copy(question = "unmapped"), condition.copy(question = "roadExperiences"),
            condition.copy(anyOf = emptyList()), condition.copy(anyOf = listOf(longDrive.code, "UNKNOWN")))) {
            assertThrows(IllegalArgumentException::class.java) {
                form.copy(steps = listOf(first, next.copy(questions = listOf(goal.copy(showWhen = bad))))).toDomain()
            }
        }
        for (invalid in listOf(listOf(first), listOf(first, next.copy(order = 1)), listOf(first, first.copy(order = 2)),
            listOf(first.copy(questions = emptyList()), next), listOf(next.copy(order = 1, questions = emptyList()), first.copy(order = 2)))) {
            assertThrows(IllegalArgumentException::class.java) { OnboardingFormResponse(invalid).toDomain() }
        }
    }

    @Test
    fun `설문 선택지 중복과 형식 변경을 거부하고 문항별 길이와 선택 개수의 양끝을 확인한다`() {
        fun map(q: OnboardingQuestionResponse = period, text: OnboardingQuestionResponse = goal) =
            OnboardingFormResponse(listOf(first.copy(questions = listOf(q)), next.copy(questions = listOf(text)))).toDomain()
        for (q in listOf(period.copy(type = "TEXT"), period.copy(required = false), period.copy(options = null),
            period.copy(options = listOf(longDrive, longDrive)), period.copy(options = listOf(longDrive.copy(code = "X"))),
            period.copy(maxSelect = 0), period.copy(maxSelect = 4))) {
            assertThrows(IllegalArgumentException::class.java) { map(q) }
        }
        for (n in listOf(null, 0, 31)) {
            assertThrows(IllegalArgumentException::class.java) { map(text = goal.copy(maxLength = n)) }
        }
        for (n in listOf(1, 3)) {
            val steps = map(period.copy(maxSelect = n), goal.copy(maxLength = 1, showWhen = null)).steps
            assertEquals(n, steps.first().questions.single().maxSelect)
            assertEquals(1, steps.last().questions.single().maxLength)
        }
    }

    @Test
    fun `신고 폼에서 서로 다른 항목만 선택할 수 있고 기타 입력란 하나만 허용한다`() {
        val normal = ReportFormOptionResponse("ROAD", "도로", 1, false)
        val other = ReportFormOptionResponse("ETC", "기타", 2, true, textInputMaxLength = 30)
        val valid = ReportFormResponse("courseIssues", "문제", required = true, options = listOf(other, normal))
        assertEquals(listOf("ROAD", "ETC"), valid.toCourseIssueForm().options.map { it.code })
        for (bad in listOf(emptyList(), listOf(normal, normal), listOf(other, other.copy(code = "MORE")),
            listOf(normal.copy(code = "")), listOf(normal.copy(label = " ")), listOf(other.copy(textInputMaxLength = 31)),
            listOf(other.copy(textInputMaxLength = 0)), listOf(other.copy(textInputMaxLength = null)))) {
            assertThrows(IllegalArgumentException::class.java) { valid.copy(options = bad).toCourseIssueForm() }
        }
        assertThrows(IllegalArgumentException::class.java) { valid.copy(title = " ").toCourseIssueForm() }
    }

    private val pins = listOf(PlaceCoordinateResponse(1, "COURSE", "동", "서울", 37.3, 127.0),
        PlaceCoordinateResponse(2, "PARKING", "서", "서울", 37.1, 126.9))
    private val bounds = PlaceBoundsResponse(37.1, 126.9, 37.3, 127.0)
    private val group = PlaceMarkerClusterResponse(37.2, 126.95, 2, bounds)
    private val wide = PlaceClusterLevelResponse(0.3, null, listOf(group), emptyList())
    private val near = PlaceClusterLevelResponse(0.0, 0.3, emptyList(), listOf(1, 2))
    private val markers = PlaceMarkerClustersResponse(pins, listOf(wide, near))

    @Test
    fun `클러스터 확대 단계에 공백이나 중복이 있으면 지도에 일부 장소만 남기지 않는다`() {
        assertEquals(listOf(1L, 2L), markers.toDomain().places.map { it.id })
        for (levels in listOf(emptyList(), listOf(near), listOf(wide), listOf(wide, near.copy(maxLngSpan = 0.4)),
            listOf(wide, near.copy(placeIds = listOf(1, 1))), listOf(wide, near.copy(placeIds = listOf(1, 3))),
            listOf(wide, near.copy(placeIds = listOf(1))),
            listOf(wide.copy(minLngSpan = 0.0), near.copy(maxLngSpan = 0.0)))) {
            assertThrows(IllegalArgumentException::class.java) { markers.copy(levels = levels).toDomain() }
        }
        for (edge in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            assertThrows(IllegalArgumentException::class.java) {
                markers.copy(levels = listOf(wide.copy(minLngSpan = edge), near.copy(maxLngSpan = edge))).toDomain()
            }
        }
        assertThrows(IllegalArgumentException::class.java) { markers.copy(places = listOf(pins.first(), pins.first())).toDomain() }
    }

    @Test
    fun `유한 좌표 경계는 포함하고 위경도 역전과 무한대와 범위 초과는 거부한다`() {
        fun convert(cluster: PlaceMarkerClusterResponse) =
            markers.copy(levels = listOf(wide.copy(clusters = listOf(cluster)), near)).toDomain()
        for (lat in listOf(-85.0, 85.0)) for (lng in listOf(-180.0, 180.0)) {
            assertEquals(GeoPoint(lat, lng), convert(group.copy(lat = lat, lng = lng,
                bounds = PlaceBoundsResponse(-85.0, -180.0, 85.0, 180.0))).levels.first().clusters.single().point)
        }
        for (bad in listOf(group.copy(bounds = bounds.copy(swLng = 128.0)), group.copy(bounds = bounds.copy(neLat = 36.0)),
            group.copy(count = 1), group.copy(count = 3))) {
            assertThrows(IllegalArgumentException::class.java) { convert(bad) }
        }
        for (n in listOf(Double.NaN, Double.NEGATIVE_INFINITY, -180.001, 180.001)) {
            assertThrows(IllegalArgumentException::class.java) { convert(group.copy(lng = n)) }
            assertThrows(IllegalArgumentException::class.java) { convert(group.copy(lat = n / 2)) }
        }
    }

    @Test
    fun `등록 요청 이름은 직접 입력과 출발지와 첫 좌표 순으로 정하며 공백 이름을 사용하지 않는다`() {
        val start = RegistrationWaypoint(RegistrationWaypointType.START, " 출발 ", "서울", lat = 37.1, lng = 127.0)
        val via = start.copy(type = RegistrationWaypointType.VIA, name = " 경유 ")
        val req = CourseRegistrationRequest("서울", 200, listOf(via, start), listOf("STRAIGHT"), "도로", "")
        assertEquals("입력", req.copy(name = " 입력 ").toData().name)
        assertEquals("출발", req.copy(name = " ").toData().name)
        assertEquals("출발", req.toData().name)
        assertEquals("경유", req.copy(waypoints = listOf(via, start.copy(name = " "))).toData().name)
        assertEquals("경유", req.copy(waypoints = listOf(via)).toData().name)
        assertEquals("", req.copy(waypoints = emptyList()).toData().name)
    }
}
