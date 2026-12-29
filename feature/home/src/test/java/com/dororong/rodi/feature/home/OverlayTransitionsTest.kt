package com.dororong.rodi.feature.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.place.PlaceDetail
import com.dororong.rodi.core.domain.model.review.ReviewSubmissionResult
import com.dororong.rodi.feature.home.detail.reviewactions.*
import com.dororong.rodi.feature.home.detail.coursereport.*
import com.dororong.rodi.feature.home.review.*
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import com.dororong.rodi.feature.home.filter.*
import com.dororong.rodi.core.domain.model.place.PracticeType
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dororong.rodi.core.domain.model.navi.NaviApp
import com.dororong.rodi.core.domain.model.review.Review
import com.dororong.rodi.core.ui.theme.RodiTheme
import com.dororong.rodi.feature.home.detail.CourseReviewUiState
import java.time.Instant
import com.dororong.rodi.core.domain.model.place.PlaceType
import com.dororong.rodi.core.domain.model.member.PracticeRecordItem
import com.dororong.rodi.core.domain.model.practice.ActivePracticeSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w375dp-h812dp")
class OverlayTransitionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val intents = mutableListOf<HomeIntent>()
    private val deletedReviewIds = mutableListOf<Long>()

    private val state = androidx.compose.runtime.mutableStateOf(HomeUiState())
    private val blocked = mutableListOf<Long>()
    private val busy = androidx.compose.runtime.mutableStateOf(false)
    private val overlay = HomeOverlayState()
    private fun show(initial: HomeUiState) {
        state.value = initial
        setHost(overlay, isDeleting = false)
    }
    private fun choose(text: String, expected: HomeIntent) {
        composeRule.onNodeWithText(text).assertIsDisplayed().performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(expected), intents)
            intents.clear()
        }
    }

    @Test
    fun `세션이 없을 때 종료를 막고 세션을 복원하면 계속과 종료를 구분한다`() {
        val pending = HomeUiState(isPracticeContinueDialogVisible = true)
        show(pending)
        composeRule.onNodeWithText("측정 종료").assertDoesNotExist()
        state.value = pending.copy(activePracticeSession = ActivePracticeSession(7L, "학교", PlaceType.COURSE, Instant.EPOCH))
        choose("계속 측정", HomeIntent.PracticeContinueClicked)
        choose("측정 종료", HomeIntent.PracticeStopClicked)
        state.value = state.value.copy(isPracticeContinueDialogVisible = false)
        composeRule.onNodeWithText("계속 측정").assertDoesNotExist()
    }

    @Test
    fun `경로만 보기는 권한 요청과 분리되고 방문 답변은 두 선택을 구분한다`() {
        show(HomeUiState(isNotificationPermissionRationaleVisible = true))
        choose("경로만 보기", HomeIntent.NotificationPermissionRouteOnlyClicked)
        choose("알림 허용하기", HomeIntent.NotificationPermissionAllowClicked)
        state.value = HomeUiState(practicePrompt = PracticeRecordItem(2L, 8L, "학교", emptyList(), 0, null, false))
        composeRule.onNodeWithText("경로만 보기").assertDoesNotExist()
        choose("안 했어요", HomeIntent.PracticeNotVisitedAnswered)
        choose("다녀왔어요", HomeIntent.PracticeVisitedAnswered)
    }

    @Test
    fun `차단은 후기 번호 대신 작성자 번호만 보내며 처리 중 재요청과 취소를 막는다`() {
        val target = review(false).copy(reviewId = 881L)
        overlay.requestBlock(target)
        show(HomeUiState())
        composeRule.onNodeWithText("차단").performClick()
        busy.value = true
        composeRule.onNodeWithText("차단 중").performClick()
        composeRule.onNodeWithText("취소").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(7L), blocked)
            assertEquals(target, overlay.reviewToBlock)
            busy.value = false
        }
        composeRule.onNodeWithText("취소").performClick()
        composeRule.runOnIdle { assertNull(overlay.reviewToBlock) }
    }

    @Test
    fun `내비 설치 선택은 주행 요청을 보내지 않고 메뉴를 닫는다`() {
        overlay.installNaviPlaceId = 2L
        show(HomeUiState())
        composeRule.onNodeWithText("카카오내비").performClick()
        choose("설치하기", HomeIntent.NaviAppInstallSelected(NaviApp.KAKAONAVI))
        assertNull(overlay.installNaviPlaceId)
    }

    @Test
    fun `내비 항상 선택 시 알림 미허용 상태를 잃지 않는다`() {
        overlay.naviPlaceId = 3L
        show(HomeUiState())
        composeRule.onNodeWithText("카카오내비").performClick()
        choose("항상", HomeIntent.NaviAppSelected(NaviApp.KAKAONAVI, always = true, notificationPermissionGranted = false))
        assertNull(overlay.naviPlaceId)
    }

    private fun setHost(overlay: HomeOverlayState, isDeleting: Boolean) {
        composeRule.setContent {
            RodiTheme {
                HomeOverlayHost(
                    state = state.value,
                    reviewState = CourseReviewUiState(),
                    isBlocking = busy.value,
                    isDeleting = isDeleting,
                    overlay = overlay,
                    onIntent = { intents += it },
                    reviewActions = HomeReviewOverlayActions(
                        onSelectLevel = {},
                        onLoadInitialReviews = {},
                        onLoadNextReviews = {},
                        onReviewReported = {},
                        onReviewSubmitted = {},
                        onBlockMember = { blocked += it },
                        onDeleteReview = { deletedReviewIds += it },
                    ),
                    onNavigate = {},
                    onDismissLogin = {},
                    onKakaoLoginClick = {},
                    notificationPermissionGranted = { false },
                )
            }
        }
    }

    private fun review(isMine: Boolean) = Review(
        reviewId = REVIEW_ID,
        memberId = 7L,
        nickname = "운전자",
        memberLevel = null,
        isRecommended = null,
        difficulty = null,
        congestion = null,
        practiceMethod = null,
        content = "후기",
        caution = null,
        isMine = isMine,
        isEditable = isMine,
        isHidden = false,
        createdAt = Instant.EPOCH,
        isVerifiedVisit = null,
    )

    private companion object {
        const val REVIEW_ID = 42L
    }
    @Test
    fun `저장 도중에는 필터 변경과 재적용을 막고 주차 전환 후에는 이전 연습유형을 감춘다`() {
        val draft = HomeUiState(isFilterSheetVisible = true)
        show(draft)
        choose("차선변경", HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.LANE_CHANGE))
        state.value = draft.copy(selectedFilterPracticeTypes = setOf(PracticeType.LANE_CHANGE))
        choose("전체", HomeIntent.FilterPracticeOptionToggled(FilterPracticeOption.ALL))
        state.value = draft.copy(selectedFilterPracticeTypes = setOf(PracticeType.LANE_CHANGE,
            PracticeType.LEFT_RIGHT_TURN, PracticeType.STRAIGHT))
        choose("결과보기", HomeIntent.FilterApplyClicked)
        state.value = state.value.copy(isFilterSaving = true)
        for (label in listOf("결과보기", "주차", "전체", "초기화", "직선주행")) {
            composeRule.onNodeWithText(label).assertIsNotEnabled().performClick()
        }
        composeRule.runOnIdle { assertTrue(intents.isEmpty()) }
        state.value = draft
        choose("주차", HomeIntent.FilterCategorySelected(FilterCategory.PARKING))
        state.value = draft.copy(activeFilterCategory = FilterCategory.PARKING)
        composeRule.onNodeWithText("연습유형").assertDoesNotExist()
        composeRule.onNodeWithText("차선변경").assertDoesNotExist()
        choose("초기화", HomeIntent.FilterResetClicked)
        state.value = draft.copy(activeFilterCategory = null)
        composeRule.onNodeWithText("전체").assertDoesNotExist()
    }

    @Test
    fun `복구 대기 중에는 로그인 안내를 겹쳐 띄우지 않고 복구 진행 중에는 양쪽 버튼을 막는다`() {
        val pending = HomeUiState(pendingAction = PendingHomeAction.ToggleBookmark)
        show(pending)
        val login = composeRule.onNodeWithText("로그인 후\n이용 가능한 기능이에요.")
        login.assertIsDisplayed()
        state.value = pending.copy(hasPendingRestore = true)
        login.assertDoesNotExist()
        choose("예", HomeIntent.AccountRestoreClicked)
        state.value = state.value.copy(isRestoreInProgress = true)
        composeRule.onNodeWithText("복구 중").performClick()
        composeRule.onNodeWithText("아니오").performClick()
        composeRule.runOnIdle { assertTrue(intents.isEmpty()) }
        state.value = pending.copy(hasPendingRestore = true)
        choose("아니오", HomeIntent.AccountRestoreDismissed)
        state.value = HomeUiState()
        login.assertDoesNotExist()
        composeRule.onNodeWithText("계정을 복구하시겠습니까?").assertDoesNotExist()
    }


    @Test
    fun `레벨 안내는 등급 변경을 즉시 반영하고 확인 후 이전 등급을 남기지 않는다`() {
        show(HomeUiState())
        for ((level, name) in listOf(OnboardingLevel.SEED to "Seed", OnboardingLevel.ROOKIE to "Rookie",
            OnboardingLevel.OWNER to "Owner", OnboardingLevel.EXPLORER to "Explorer", OnboardingLevel.NAVIGATOR to "Navigator")) {
            state.value = HomeUiState(levelUp = level)
            composeRule.onNodeWithText(name).assertIsDisplayed()
            choose("확인", HomeIntent.LevelUpDismissed)
            state.value = HomeUiState()
            composeRule.onNodeWithText(name).assertDoesNotExist()
        }
    }


    private val writerState = MutableStateFlow(ReviewWriteUiState())
    private val reportState = MutableStateFlow(ReviewActionsUiState())
    private val courseState = MutableStateFlow(CourseReportUiState())
    private val reviewRows = mutableStateOf(CourseReviewUiState())
    private val writer by lazy { mockk<ReviewWriteViewModel>(relaxUnitFun = true) {
        every { uiState } returns writerState
    } }
    private val reports by lazy { mockk<ReviewActionsViewModel>(relaxUnitFun = true) {
        every { uiState } returns reportState
    } }
    private val reporter by lazy { mockk<CourseReportViewModel>(relaxUnitFun = true) {
        every { uiState } returns courseState
    } }
    private val actions = mutableListOf<String>()
    private val target = PlaceDetail(12L, PlaceType.COURSE, "강변", "서울", GeoPoint(37.5, 127.1),
        emptyList(), 0, false, null, null)

    private fun interactiveHost() {
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(when (modelClass) {
                    ReviewWriteViewModel::class.java -> writer
                    CourseReportViewModel::class.java -> reporter
                    ReviewActionsViewModel::class.java -> reports
                    else -> error("unexpected model")
                })!!
        }
        val provider = ViewModelProvider(owner, factory)
        provider[ReviewWriteViewModel::class.java]
        provider[CourseReportViewModel::class.java]
        provider[ReviewActionsViewModel::class.java]
        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { RodiTheme {
                val screen = state.value
                val id = screen.selectedPlaceId
                HomeOverlayHost(screen, reviewRows.value, busy.value, busy.value, overlay,
                    { intents.add(it) }, HomeReviewOverlayActions(
                        { actions.add("level-$it") }, { actions.add("load-$id") }, {},
                        { actions.add("report-$it") }, { actions.add("submitted-" + it.reviewId) },
                        { blocked.add(it) }, { deletedReviewIds.add(it) }),
                    { actions.add("navigate-$id") }, { actions.add("dismiss") }, { actions.add("login") }, { true })
            } }
        }
    }
    private fun text(s: String) = composeRule.onNodeWithText(s)
    private fun desc(s: String) = composeRule.onNodeWithContentDescription(s)

    @Test
    fun `레벨별 후기 목록은 코스에서만 열리고 내 후기 삭제는 요청 중 재확인과 취소를 차단한다`() {
        val detail = HomeUiState(selectedPlaceId = target.id, selectedPlace = target, isLevelReviewsVisible = true)
        state.value = detail.copy(selectedPlace = target.copy(type = PlaceType.PARKING))
        reviewRows.value = CourseReviewUiState(reviews = listOf(review(true)))
        interactiveHost()
        text("연습하러 가기").assertDoesNotExist()
        state.value = detail
        text("연습하러 가기").performClick()
        desc("장소 저장").performClick()
        desc("후기 더보기").performClick()
        text("삭제하기").performClick()
        text("삭제").performClick()
        busy.value = true
        text("삭제 중").assertIsNotEnabled().performClick()
        text("취소").assertIsNotEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(REVIEW_ID), deletedReviewIds)
            assertEquals(REVIEW_ID, overlay.reviewToDelete?.reviewId)
        }
        busy.value = false
        text("취소").performClick()
        desc("뒤로가기").performClick()
        composeRule.runOnIdle {
            assertNull(overlay.reviewToDelete)
            assertEquals(listOf("load-12", "navigate-12"), actions)
            assertEquals(listOf(HomeIntent.BookmarkClicked, HomeIntent.LevelReviewsClosed), intents)
        }
    }

    @Test
    fun `후기 신고와 코스 신고를 연이어 열면 각 번호로 요청하고 완료 후 해당 화면만 닫는다`() {
        overlay.requestReport(review(false))
        interactiveHost()
        composeRule.waitForIdle()
        verify(exactly = 1) { reports.loadReportForm(REVIEW_ID) }
        reportState.value = ReviewActionsUiState(isReportSubmitted = true)
        text("신고가 접수되었습니다.").assertExists()
        text("확인").performClick()
        composeRule.runOnIdle {
            assertNull(overlay.reviewToReport)
            assertEquals(listOf("report-42"), actions)
            overlay.courseToReport = target.id
        }
        composeRule.waitForIdle()
        verify(exactly = 1) { reporter.load(target.id) }
        courseState.value = CourseReportUiState(isSubmitted = true)
        text("확인").performClick()
        composeRule.runOnIdle {
            assertNull(overlay.courseToReport)
            assertEquals(listOf("report-42"), actions)
        }
    }

    @Test
    fun `후기 수정은 원래 후기 번호를 사용하고 완료 결과가 아직 없으면 편집기를 유지한다`() {
        val result = mockk<ReviewSubmissionResult> { every { reviewId } returns REVIEW_ID }
        val editing = writer
        every { editing.consumeSubmittedResult() } returnsMany listOf(null, result)
        val subject = review(true)
        overlay.reviewToWrite = ReviewWriteTarget(target.id, target.name, subject)
        interactiveHost()
        composeRule.waitForIdle()
        verify(exactly = 1) { writer.startForReviewId(target.id, target.name, REVIEW_ID) }
        writerState.value = ReviewWriteUiState(editingReviewId = REVIEW_ID, isSubmitted = true)
        text("후기 수정을 완료했어요!").assertExists()
        text("확인").performClick()
        composeRule.runOnIdle { assertTrue(actions.isEmpty()); assertEquals(subject, overlay.reviewToWrite?.review) }
        text("확인").performClick()
        composeRule.runOnIdle { assertNull(overlay.reviewToWrite); assertEquals(listOf("submitted-42"), actions) }
    }

    @Test
    fun `로그인 진행 중에는 중복 요청과 닫기를 무시하고 탈퇴 제한 확인은 복구를 시작하지 않는다`() {
        state.value = HomeUiState(pendingAction = PendingHomeAction.ToggleBookmark)
        interactiveHost()
        text("카카오로 시작하기").performClick()
        state.value = state.value.copy(isLoginInProgress = true)
        text("카카오로 시작하기").assertIsNotEnabled().performClick()
        desc("닫기").assertIsNotEnabled().performClick()
        state.value = state.value.copy(isLoginInProgress = false)
        desc("닫기").performClick()
        state.value = HomeUiState(withdrawalLockedUntil = Instant.parse("2027-01-10T00:00:00Z"))
        choose("확인", HomeIntent.WithdrawalLockedDismissed)
        composeRule.runOnIdle { assertEquals(listOf("login", "dismiss"), actions) }
    }


    @Test
    fun `로그인 창이 열린 동안 사용자가 교체되면 닫기와 로그인과 차단 동작은 현재 화면에만 전달된다`() {
        class Owner(val id: String) {
            val events = mutableListOf<String>()
            val holder = HomeOverlayState()
            val reviewActions = HomeReviewOverlayActions(
                { events.add("level-$it") }, { events.add("initial") }, { events.add("next") },
                { events.add("report-$it") }, { events.add("review-" + it.reviewId) },
                { events.add("block-$it") }, { events.add("delete-$it") })
            val intent: (HomeIntent) -> Unit = { events.add(it.toString()) }
            val go: () -> Unit = { events.add("go") }
            val dismiss: () -> Unit = { events.add("close") }
            val login: () -> Unit = { events.add("login") }
            val permission: () -> Boolean = { id == "second" }
        }
        val first = Owner("first")
        val second = Owner("second")
        val active = mutableStateOf(first)
        state.value = HomeUiState(pendingAction = PendingHomeAction.OpenMyPage)
        composeRule.setContent { RodiTheme {
            val handler = active.value
            HomeOverlayHost(state.value, reviewRows.value, busy.value, busy.value, handler.holder,
                handler.intent, handler.reviewActions, handler.go, handler.dismiss, handler.login, handler.permission)
        } }
        text("카카오로 시작하기").performClick()
        active.value = second
        desc("닫기").performClick()
        text("카카오로 시작하기").performClick()
        composeRule.runOnIdle {
            state.value = HomeUiState()
            reviewRows.value = CourseReviewUiState(placeId = 78)
            second.holder.requestBlock(review(false).copy(memberId = 999))
            busy.value = true
        }
        text("차단 중").assertIsNotEnabled()
        busy.value = false
        text("차단").performClick()
        text("취소").performClick()
        composeRule.runOnIdle { second.holder.naviPlaceId = 78L }
        text("카카오내비").performClick()
        text("항상").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("login"), first.events)
            assertEquals(listOf("close", "login", "block-999",
                HomeIntent.NaviAppSelected(NaviApp.KAKAONAVI, true, true).toString()), second.events)
            assertNull(second.holder.naviPlaceId)
        }
    }

}
