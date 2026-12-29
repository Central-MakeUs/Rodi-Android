package com.dororong.rodi.core.ui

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
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.ui.components.place.PlaceCard

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class PlaceCardSelectionTest {
    @get:Rule val ui = createComposeRule()
    private val parking = PlaceSummary(41, PlaceType.PARKING, "마을 주차장", " 서울특별시   강서구 길 13 ",
        GeoPoint(37.5, 127.1), 912, listOf(PracticeType.PARKING), null, null, 1234, " 09:00 - 18:00", false)
    private val current = mutableStateOf(parking)
    private val ids = mutableListOf<Long>()
    private fun show() = ui.setContent { RodiTheme {
        val row = current.value
        PlaceCard(row, { ids.add(row.id) })
    } }
    private fun text(value: String) = ui.onNodeWithText(value)

    @Test
    fun `재사용한 주차장 카드는 이전 영업시간과 면수를 지우고 새 장소만 연다`() {
        show()
        text("서울 강서구").assertIsDisplayed()
        text("09:00").assertExists()
        text("1,234대").assertExists()
        current.value = parking.copy(id = 72, address = "부산광역시 기장군 해변길", capacity = null, openTime = null)
        text("총 주차 면수").assertDoesNotExist()
        text("에 영업 시작").assertDoesNotExist()
        text("서울 강서구").assertDoesNotExist()
        text("부산 기장군").performClick()
        ui.runOnIdle { assertEquals(listOf(72L), ids) }
    }

    @Test
    fun `구가 없는 시 단위 주소는 도로명을 숨기고 행정명이 없으면 안내 원문을 유지한다`() {
        show()
        for ((raw, expected) in listOf("세종특별자치시 한솔동" to "세종", "강원도 속초시 길" to "강원도 속초시",
            "도서관 옆 공영주차장" to "도서관 옆 공영주차장")) {
            current.value = parking.copy(address = raw)
            text(expected).assertIsDisplayed()
        }
    }

    @Test
    fun `주차장이 코스로 바뀌면 접근 거리와 주행 거리를 혼동하지 않고 코스만 연다`() {
        show()
        val course = parking.copy(id = 79, type = PlaceType.COURSE, name = "교차로", capacity = null, openTime = null,
            practiceTypes = listOf(PracticeType.LEFT_RIGHT_TURN))
        for ((distance, label) in listOf(999 to "999m", 1000 to "1km", 1250 to "1.3km")) {
            current.value = course.copy(distanceMeters = distance)
            text(label).assertIsDisplayed()
            text("912m").assertDoesNotExist()
            text("총 주차 면수").assertDoesNotExist()
        }
        current.value = course
        text("주행거리").assertDoesNotExist()
        text("교차로").performClick()
        ui.runOnIdle { assertEquals(listOf(79L), ids) }
    }
}
