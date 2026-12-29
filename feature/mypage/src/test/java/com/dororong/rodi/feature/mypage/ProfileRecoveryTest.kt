package com.dororong.rodi.feature.mypage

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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.dororong.rodi.feature.mypage.components.*
import com.dororong.rodi.feature.mypage.practicerecords.*
import com.dororong.rodi.feature.mypage.nickname.*
import com.dororong.rodi.feature.mypage.registeredcourses.*
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.core.domain.model.practice.PracticeStatus
import com.dororong.rodi.core.domain.model.course.*
import java.time.Instant

@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class ProfileRecoveryTest {
    @get:Rule val ui = createComposeRule()
    private val events = mutableListOf<String>()
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)
    private val record = PracticeRecord(1, 7, "강변", listOf(PracticeType.ROUNDABOUT), 2, Instant.EPOCH, false, PracticeStatus.VISITED)

    @Test
    fun `연습기록의 다음 페이지 실패는 기존 항목을 보존하고 첫 페이지 새로고침을 호출하지 않는다`() {
        var page by mutableStateOf(PracticeRecordsUiState(records = listOf(record), isLoadingMore = true))
        ui.setContent { RodiTheme {
            val current = page
            PracticeRecordsContent(current, { events.add("back") }, { events.add("reload") },
                { events.add("append") }, { id, name -> events.add("$id-$name") }, Modifier.fillMaxWidth())
        } }
        text("강변").assertIsDisplayed()
        text("다시 시도").assertDoesNotExist()
        page = page.copy(isLoadingMore = false, nextPageError = "다음 페이지 실패")
        text("다음 페이지 실패").assertIsDisplayed()
        ui.runOnIdle { events.clear() }
        text("다시 시도").performClick()
        text("후기 작성").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        desc("뒤로").performClick()
        ui.runOnIdle { assertEquals(listOf("append", "7-강변", "back"), events) }
    }

    @Test
    fun `프로필 연습 기록 오류와 정상 빈 목록을 구분하고 삭제된 장소에는 후기를 받지 않는다`() {
        var rows by mutableStateOf(emptyList<PracticeRecord>())
        var failure by mutableStateOf<String?>("기록 조회 실패")
        ui.setContent { RodiTheme {
            val current = rows
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                PracticeRecordSection(current, { events.add("all") }, { id, name -> events.add("$id-$name") },
                    failure, { events.add("retry") }, Modifier.fillMaxWidth())
            }
        } }
        text("다시 시도").performClick()
        failure = null
        text("아직 연습기록이 없어요!").assertExists()
        rows = listOf(record.copy(isDeleted = true))
        text("삭제된 코스").assertIsNotEnabled().performClick()
        rows = listOf(record)
        text("후기 작성").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        text("전체보기").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("retry", "7-강변", "all"), events) }
    }

    @Test
    fun `프로필 변경 뒤 닉네임과 목표 수정은 새 프로필로 연결되고 이전 연습유형은 사라진다`() {
        var profile by mutableStateOf(MyPageProfile(nickname = "초보", practiceTypes = listOf("차선변경"), drivingGoal = "주차"))
        ui.setContent { RodiTheme {
            val p = profile
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ProfileCard(p, { events.add(p.nickname + "-goal") }, { events.add(p.nickname + "-nick") })
            }
        } }
        text("차선변경").assertExists()
        desc("운전 목표 수정").performScrollTo().assertIsDisplayed().performClick()
        profile = MyPageProfile(nickname = "숙련", drivingGoal = "고속도로", distanceLabel = "20km")
        text("차선변경").assertDoesNotExist()
        text("초보").assertDoesNotExist()
        text("20km").assertExists()
        desc("닉네임 수정").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("초보-goal", "숙련-nick"), events) }
    }

    @Test
    fun `닉네임 조회 재시도 후 중복 검사와 다른 값은 저장하지 않고 같은 값도 전송 중에는 잠근다`() {
        var state by mutableStateOf(NicknameUiState(isLoading = false, loadFailed = true))
        ui.setContent { RodiTheme {
            val loaded = state
            NicknameContent(loaded, { events.add("back") }, {}, {}, { events.add("save-" + loaded.nickname) },
                { events.add("retry") }, Modifier.fillMaxWidth())
        } }
        text("다시 시도").performClick()
        state = NicknameUiState(isLoading = false, initialNickname = "옛이름", nickname = "다른값",
            validatedNickname = "새이름", normalizedNickname = "새이름")
        desc("완료").assertIsNotEnabled().performClick()
        state = state.copy(nickname = "새이름", isChecking = true)
        text("닉네임을 확인하고 있어요.").assertExists()
        desc("완료").assertIsNotEnabled()
        state = state.copy(isChecking = false)
        desc("완료").assertIsEnabled().performClick()
        state = state.copy(isSaving = true)
        desc("완료").assertIsNotEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf("retry", "save-새이름"), events) }
    }

    @Test
    fun `다른 심사 목록으로 바뀌면 이전에 열린 삭제 메뉴의 대상이 사라지고 신규 등록만 허용한다`() {
        val item = RegisteredCourse(901L, "초보 코스", CourseApprovalStatus.APPROVED, Instant.EPOCH)
        var page by mutableStateOf(RegisteredCoursesUiState(courses = listOf(item)))
        ui.setContent { RodiTheme {
            val current = page
            RegisteredCoursesContent(current, { events.add(it.name) }, { events.add("new") }, {}, {}, {}, {},
                { events.add(it.name) }, Modifier.fillMaxWidth(), androidx.compose.foundation.lazy.rememberLazyListState(),
                initiallyOpenCourseId = item.courseId, initiallyExpandFilterMenu = false, applyNavigationBarsPadding = false)
        } }
        text("삭제하기").performClick()
        text("정말 삭제하시겠습니까?").assertExists()
        page = RegisteredCoursesUiState(selectedFilter = RegisteredCourseFilter.PENDING)
        text("정말 삭제하시겠습니까?").assertDoesNotExist()
        text("코스 등록하기").assertDoesNotExist()
        page = RegisteredCoursesUiState()
        text("코스 등록하기").performClick()
        ui.runOnIdle { assertEquals(listOf("new"), events) }
    }
}
