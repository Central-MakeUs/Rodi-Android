package com.dororong.rodi.feature.home
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import com.dororong.rodi.feature.home.components.HomeSearchBar
import com.dororong.rodi.feature.home.detail.components.CourseDetailContent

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
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.review.ReportForm
import com.dororong.rodi.core.domain.model.review.ReportFormOption
import com.dororong.rodi.feature.home.detail.components.ParkingDetailContent
import com.dororong.rodi.feature.home.detail.reviewactions.*
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class PlaceActionsTest {
    @get:Rule val ui = createComposeRule()
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)
    private val parking = ParkingPlaceDetail(
        "서울특별시 중구 공원로 1", "서울특별시 중구 공원동 4", null, "공영", 17, false,
        ParkingFeeInfo(30, 1500, 10, 500, null, null, null),
        ParkingOperatingHours("00:00-23:59", "08:00-16:00", null),
    )
    private val item = PlaceDetail(7, PlaceType.PARKING, "공원 주차장", "서울특별시 중구 공원동 4",
        GeoPoint(37.50, 127.0), emptyList(), 8, false, null, parking)
    private val actions = mutableListOf<String>()
    private val place = mutableStateOf(item)
    private val saving = mutableStateOf(false)
    private fun showParking() {
        ui.setContent {
            RodiTheme {
                ParkingDetailContent(place.value, saving.value, { actions.add("close") },
                    { actions.add("save") }, { actions.add("go") })
            }
        }
    }

    @Test
    fun `주차 주소를 열면 영업시간 상세가 닫히고 다른 장소로 이동할 때 펼침 상태가 초기화된다`() {
        showParking()
        text("30분 ･ 1,500원").assertIsDisplayed()
        text("10분 ･ 500원").assertIsDisplayed()
        text("24시간 영업").performClick()
        text("08:00 - 16:00").assertIsDisplayed()
        text("서울 중구").performClick()
        text("공원로 1").assertIsDisplayed()
        text("공원동 4").assertIsDisplayed()
        text("토요일").assertDoesNotExist()
        place.value = item.copy(id = 9, parking = parking.copy(isFree = true, operatingHours = null, capacity = null))
        text("공원로 1").assertDoesNotExist()
        text("영업시간 정보 없음").assertIsDisplayed()
        text("무료").assertIsDisplayed()
        text("30분 ･ 1,500원").assertDoesNotExist()
    }

    @Test
    fun `주차장 저장 처리 중에는 중복 저장만 금지하고 길찾기와 닫기를 허용한다`() {
        showParking()
        desc("장소 저장").performClick()
        saving.value = true
        desc("장소 저장").assertIsNotEnabled()
        place.value = item.copy(isBookmarked = true, parking = parking.copy(
            operatingHours = ParkingOperatingHours("09:00-23:00", null, null), feeInfo = null))
        text("09:00에 영업 시작").assertIsDisplayed()
        text("연습하러 가기").performClick()
        saving.value = false
        desc("저장 취소").assertIsEnabled()
        desc("닫기").performClick()
        ui.runOnIdle { assertEquals(listOf("save", "go", "close"), actions) }
    }

    @Test
    fun `후기 신고의 상세 사유를 검사하고 전송 중 이탈과 중복 접수를 막는다`() {
        val option = ReportFormOption("other", "기타", 2, true, null, 30)
        val spam = ReportFormOption("spam", "스팸", 1, false, null, null)
        val form = ReportForm("question", "신고 항목", null, true, listOf(spam, option))
        val state = MutableStateFlow(ReviewActionsUiState(isReportFormLoading = true))
        val vm = mockk<ReviewActionsViewModel>(relaxUnitFun = true) { every { uiState } returns state }
        ui.setContent { RodiTheme {
            ReviewReportScreen(77L, { actions.add("close") }, onReported = { actions.add(it.toString()) }, viewModel = vm)
        } }
        ui.waitForIdle()
        verify(exactly = 1) { vm.loadReportForm(77L) }
        state.value = ReviewActionsUiState(reportReviewId = 77L, reportForm = form)
        text("제출").assertIsNotEnabled()
        text("기타").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.selectReportOption(option) }
        state.value = state.value.copy(selectedOptionCode = "other", reportDetail = " ")
        text("제출").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("상세 사유")
        ui.waitForIdle()
        verify { vm.updateReportDetail("상세 사유") }
        state.value = state.value.copy(reportDetail = "상세 사유")
        text("제출").performClick()
        state.value = state.value.copy(isReportSubmitting = true)
        text("제출 중").assertIsNotEnabled()
        desc("뒤로가기").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.submitReport() }
        verify(exactly = 0) { vm.closeReport() }
        state.value = state.value.copy(isReportSubmitting = false, isReportSubmitted = true)
        text("신고가 접수되었습니다.").assertIsDisplayed()
        text("확인").performClick()
        ui.runOnIdle { assertEquals(listOf("77", "close"), actions) }
        verify(exactly = 1) { vm.closeReport() }
    }

    @Test
    fun `차단 요청 중에는 취소와 재전송이 모두 잠긴다`() {
        ui.setContent { RodiTheme {
            BlockMemberDialog(saving.value, { actions.add("block") }, { actions.add("cancel") })
        } }
        text("취소").performClick()
        text("차단").performClick()
        saving.value = true
        text("차단 중").assertIsNotEnabled()
        text("취소").assertIsNotEnabled()
        ui.runOnIdle { assertEquals(listOf("cancel", "block"), actions) }
    }

    @Test
    fun `코스 거리의 미터와 킬로미터 경계를 지키고 새 상세에서는 이전 주의 문구와 닫기 동작을 제거한다`() {
        val course = CoursePlaceDetail("야간 연습", listOf(" 서행".trim(), "", "경사"), 999, emptyList())
        val original = item.copy(type = PlaceType.COURSE, course = course, parking = null)
        val sizes = mutableListOf<Int>()
        place.value = original
        ui.setContent { RodiTheme {
            val selected = place.value
            val allowed = selected.id == original.id
            CourseDetailContent(selected, { actions.add("close-" + selected.id) }, {},
                Modifier.fillMaxWidth(), allowed, { if (allowed) 1f else 0f }, { sizes.add(it) })
        } }
        text("999m").assertExists()
        text("서행 ･ 경사").assertExists()
        desc("닫기").assertIsEnabled().performClick()
        place.value = original.copy(id = 8, course = course.copy(distanceMeters = 1000, description = " ", cautions = listOf("")))
        text("1km").assertExists()
        text("야간 연습").assertDoesNotExist()
        text("서행 ･ 경사").assertDoesNotExist()
        desc("닫기").assertIsNotEnabled().performClick()
        place.value = original.copy(id = 9, course = course.copy(distanceMeters = 1256))
        text("1.3km").assertExists()
        ui.runOnIdle {
            assertEquals(listOf("close-7"), actions)
            org.junit.Assert.assertTrue(sizes.any { it > 0 })
        }
    }

    @Test
    fun `주차장 교체 후 주소와 길찾기와 저장 대상에 이전 장소가 남지 않는다`() {
        ui.setContent { RodiTheme {
            val selected = place.value
            val id = selected.id
            ParkingDetailContent(selected, saving.value, { actions.add("close-$id") },
                { actions.add("save-$id") }, { actions.add("go-$id") }, Modifier.fillMaxWidth(),
                Modifier, initialAddressExpanded = true, initialHoursExpanded = false)
        } }
        text("공원로 1").assertExists()
        desc("장소 저장").performClick()
        place.value = item.copy(id = 13, name = "나루", address = "서울특별시 강서구 나루로 2",
            isBookmarked = true, parking = parking.copy(roadAddress = "서울특별시 강서구 나루로 2",
                lotAddress = null, isFree = true, operatingHours = ParkingOperatingHours(" ", null, null)))
        text("공원로 1").assertDoesNotExist()
        text("나루로 2").assertExists()
        text("영업시간 정보 없음").assertDoesNotExist()
        text("서울 강서구").performClick()
        text("영업시간 정보 없음").assertExists()
        desc("저장 취소").performClick()
        text("연습하러 가기").performClick()
        desc("닫기").performClick()
        ui.runOnIdle { assertEquals(listOf("save-7", "save-13", "go-13", "close-13"), actions) }
    }

    @Test
    fun `검색어가 지워져도 목록에서 들어온 상세는 검색 대신 뒤로가기를 노출한다`() {
        val keyword = mutableStateOf<String?>(null)
        val fromList = mutableStateOf(false)
        ui.setContent { RodiTheme {
            val query = keyword.value
            if (fromList.value) HomeSearchBar({ actions.add("list") }, query, true, Modifier.fillMaxWidth())
            else HomeSearchBar({ actions.add(query ?: "open") }, query)
        } }
        desc("지역 또는 코스 검색").performClick()
        keyword.value = "강서구"
        text("강서구").assertExists()
        desc("뒤로가기").performClick()
        ui.runOnIdle { fromList.value = true; keyword.value = null }
        text("강서구").assertDoesNotExist()
        desc("뒤로가기").performClick()
        ui.runOnIdle { assertEquals(listOf("open", "강서구", "list"), actions) }
    }

}
