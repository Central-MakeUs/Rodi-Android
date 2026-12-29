package com.dororong.rodi.feature.course.registration

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dororong.rodi.core.ui.theme.RodiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.feature.course.registration.components.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class WaypointSafetyTest {
    @get:Rule val ui = createComposeRule()
    private val events = mutableListOf<String>()
    private val start = RegistrationWaypoint(RegistrationWaypointType.START, "공원", "공원로", lat = 37.5, lng = 127.0)
    private val end = RegistrationWaypoint(RegistrationWaypointType.DESTINATION, "시장", "시장로", lat = 37.6, lng = 127.1)
    private val via = RegistrationWaypoint(RegistrationWaypointType.VIA, "학교", "학교로", lat = 37.55, lng = 127.05)
    private val origin = GeoPoint(start.lat, start.lng)
    private val moved = GeoPoint(37.42, 127.12)
    private val suggestion = CourseLocationSuggestion("new", "역", "역로", moved, CourseLocationKind.PLACE)
    private fun text(value: String) = ui.onNodeWithText(value)
    private fun desc(value: String) = ui.onNodeWithContentDescription(value)

    @Test
    fun `경유지가 완전히 같아도 두 번째 항목을 누르면 원래 경로의 두 번째 경유지만 삭제한다`() {
        var pins by mutableStateOf(listOf(start, via, via, end))
        var target by mutableStateOf(CourseWaypointRole.Destination)
        ui.setContent { RodiTheme {
            val stops = pins
            CourseRegistrationWaypointCard(stops, 2, target, null, false,
                { events.add(it.name) }, { events.add("search") }, { events.add("remove-$it") })
        } }
        val remove = ui.onAllNodesWithContentDescription("경유지 삭제")
        remove.assertCountEquals(2)
        remove[1].performClick()
        pins = listOf(start, via, end)
        desc("경유지 1 학교 선택").performClick()
        desc("출발지 공원 선택").performClick()
        desc("도착지 시장 선택").performClick()
        target = CourseWaypointRole.Via
        desc("경유지 입력 선택").performClick()
        ui.runOnIdle {
            assertEquals(listOf("remove-2", "Via", "search", "Start", "search", "Destination", "search", "search"), events)
        }
    }

    @Test
    fun `주소 대기와 원래 위치와 전송 중에는 변경할 수 없으며 변경된 핀만 다시 선택하거나 저장한다`() {
        var pin by mutableStateOf<RegistrationWaypoint?>(null)
        var center by mutableStateOf<GeoPoint?>(null)
        var selected by mutableStateOf<GeoPoint?>(null)
        var address by mutableStateOf<CourseLocationSuggestion?>(null)
        var awaiting by mutableStateOf(false)
        var saving by mutableStateOf(false)
        ui.setContent { RodiTheme {
            val current = pin
            val id = current?.name
            CourseRegistrationPinEditBar(Modifier, current, origin, selected, center, saving, address, awaiting,
                { events.add("select-$id") }, { events.add("reset-$id") }, { events.add("commit-$id") })
        } }
        text("위치 선택").assertIsNotEnabled()
        pin = start
        center = moved
        text("출발지 선택").assertIsNotEnabled()
        awaiting = true
        address = suggestion
        text("출발지 선택").assertIsNotEnabled().performClick()
        awaiting = false
        text("출발지 선택").performClick()
        selected = origin
        text("완료").assertIsNotEnabled()
        pin = end
        text("도착지 선택").assertIsEnabled()
        pin = via
        text("경유지 선택").performClick()
        selected = moved
        text("다시하기").performClick()
        text("완료").performClick()
        saving = true
        text("다시하기").assertIsNotEnabled().performClick()
        text("완료").assertIsNotEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf("select-공원", "select-학교", "reset-학교", "commit-학교"), events) }
    }

    @Test
    fun `핀 주소는 확인 중 문구와 최신 주소를 우선하고 실패하면 현재 지점의 이름으로 복구한다`() {
        var source by mutableStateOf(start)
        var query by mutableStateOf<CourseLocationSuggestion?>(suggestion)
        var busy by mutableStateOf(true)
        ui.setContent { RodiTheme {
            val current = source
            PinEditAddressRow(current, query, busy) { events.add(current.name) }
        } }
        text("위치를 확인하고 있어요").assertExists()
        text("역로").assertDoesNotExist()
        busy = false
        text("역로").assertExists()
        query = suggestion.copy(address = "")
        text("역").assertExists()
        query = null
        text("공원로").assertExists()
        source = via.copy(address = "")
        text("학교").assertExists()
        desc("핀 수정 위치 검색").performClick()
        source = start.copy(address = "", name = "")
        text("주소를 확인할 수 없어요").assertExists()
        ui.runOnIdle { assertEquals(listOf("학교"), events) }
    }
}
