package com.dororong.rodi.ui
import com.dororong.rodi.feature.home.review.notvisited.*
import com.dororong.rodi.feature.mypage.practicerecords.*
import com.dororong.rodi.feature.mypage.nickname.*
import com.dororong.rodi.feature.mypage.myposts.*
import com.dororong.rodi.feature.mypage.registeredcourses.*
import com.dororong.rodi.core.domain.model.place.*
import com.dororong.rodi.feature.mypage.savedcourses.*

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
import android.app.Application
import androidx.activity.compose.LocalActivity
import androidx.hilt.navigation.HiltViewModelFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.dororong.rodi.core.domain.model.course.CourseDraft
import com.dororong.rodi.feature.auth.*
import com.dororong.rodi.feature.entry.*
import com.dororong.rodi.feature.home.*
import com.dororong.rodi.feature.mypage.*
import com.dororong.rodi.feature.home.search.*
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.feature.course.registration.*
import com.dororong.rodi.feature.home.detail.*
import com.dororong.rodi.feature.home.detail.reviewactions.*
import com.kakao.vectormap.MapView
import com.microsoft.clarity.Clarity
import io.mockk.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.junit.Before
import org.junit.After
import org.robolectric.annotation.Implements

@Implements(value = MapView::class, isInAndroidSdk = false, callThroughByDefault = false)
class InertMapShadow : org.robolectric.shadows.ShadowViewGroup()

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp", shadows = [InertMapShadow::class])
class AppFlowSafetyTest {
    @get:Rule val ui = createComposeRule()
    private val loginEvents = Channel<LoginEffect>(Channel.UNLIMITED)
    private val appEvents = Channel<RodiAppEffect>(Channel.UNLIMITED)
    private val entryEvents = Channel<EntryEffect>(Channel.UNLIMITED)
    private val homeEvents = Channel<HomeEffect>(Channel.UNLIMITED)
    private val session = MutableStateFlow(RodiAppUiState())
    private val draft = MutableStateFlow<CourseRegistrationEntryUiState>(CourseRegistrationEntryUiState.Loading)
    private val root by lazy { mockk<RodiAppViewModel>(relaxUnitFun = true) {
        every { uiState } returns session
        every { effect } returns appEvents.receiveAsFlow()
    } }
    private val models = mutableMapOf<Class<*>, ViewModel>()
    private fun text(label: String) = ui.onNodeWithText(label)

    @Before
    fun prepare() {
        models[LoginViewModel::class.java] = mockk<LoginViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow<LoginUiState>(LoginUiState.Idle)
            every { effect } returns loginEvents.receiveAsFlow()
        }
        models[EntryViewModel::class.java] = mockk<EntryViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(EntryUiState(isRestored = true))
            every { effect } returns entryEvents.receiveAsFlow()
        }
        models[HomeViewModel::class.java] = mockk<HomeViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(HomeUiState())
            every { effect } returns homeEvents.receiveAsFlow()
            every { permissionEffect } returns emptyFlow()
        }
        models[CourseReviewViewModel::class.java] = mockk<CourseReviewViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(CourseReviewUiState())
        }
        models[ReviewActionsViewModel::class.java] = mockk<ReviewActionsViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(ReviewActionsUiState())
            every { effect } returns emptyFlow()
        }
        models[CourseRegistrationEntryViewModel::class.java] = mockk<CourseRegistrationEntryViewModel>(relaxUnitFun = true) {
            every { uiState } returns draft
        }
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(models.getValue(modelClass))!!
        }
        mockkStatic("androidx.hilt.navigation.HiltViewModelFactory")
        every { HiltViewModelFactory(any(), any<ViewModelProvider.Factory>()) } returns factory
        mockkStatic(Clarity::class)
        every { Clarity.setCurrentScreenName(any()) } returns true
    }

    @After
    fun restore() {
        unmockkStatic("androidx.hilt.navigation.HiltViewModelFactory")
        unmockkStatic(Clarity::class)
    }

    @Test
    fun `준비 전 로그인 노출을 막고 로그인과 약관 완료 후 세션이 만료되면 로그인 화면으로 복귀한다`() {
        ui.setContent { CompositionLocalProvider(LocalActivity provides null) {
            RodiTheme { RodiApp(viewModel = root) }
        } }
        ui.mainClock.advanceTimeBy(1200)
        text("카카오로 시작하기").assertDoesNotExist()
        session.value = RodiAppUiState(isReady = true)
        text("카카오로 시작하기").assertExists()
        ui.runOnIdle { loginEvents.trySend(LoginEffect.NavigateNext(true)).getOrThrow() }
        text("로디 서비스 시작하기").assertExists()
        verify(exactly = 1) { root.onLoginSucceeded() }
        ui.runOnIdle { entryEvents.trySend(EntryEffect.CompleteEntry).getOrThrow() }
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        ui.runOnIdle { appEvents.trySend(RodiAppEffect.NavigateToLogin(true)).getOrThrow() }
        text("카카오로 시작하기").assertExists()
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertDoesNotExist()
    }

    @Test
    fun `같은 시점에 도착 알림이 들어오면 코스 등록 재개보다 먼저 처리하고 늦은 초안은 열지 않는다`() {
        var arrived = 0
        var opened = 0
        val pending = mutableStateOf(true)
        ui.setContent { CompositionLocalProvider(LocalActivity provides null) {
            RodiTheme {
                MainScreen(onGuestSignUp = {}, openCourseRegistrationOnStart = true,
                    onCourseRegistrationOpened = { opened++ }, openArrivalOnStart = pending.value,
                    onArrivalHandled = { arrived++ })
            }
        } }
        ui.runOnIdle {
            assertEquals(1, arrived)
            pending.value = false
            draft.value = CourseRegistrationEntryUiState.Ready(CourseDraft(description = "이전 코스"))
        }
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        text("이어서 하기").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(1, arrived)
            assertEquals(0, opened)
        }
    }
    private val arrival = mutableStateOf(false)
    private var opened = 0
    private var handled = 0
    private val entry get() = models.getValue(CourseRegistrationEntryViewModel::class.java) as CourseRegistrationEntryViewModel
    private val registration by lazy {
        mockk<CourseRegistrationViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(CourseRegistrationUiState(
                isDraftRestored = true, isLoggedIn = true, isAuthResolved = true,
                dialog = CourseRegistrationDialog.ResumeDraft,
            ))
            every { effect } returns emptyFlow()
        }
    }
    private fun withDraft() {
        models[CourseRegistrationViewModel::class.java] = registration
        ui.setContent { CompositionLocalProvider(LocalActivity provides null) {
            RodiTheme {
                MainScreen(onGuestSignUp = {}, openCourseRegistrationOnStart = true,
                    onCourseRegistrationOpened = { opened++ }, openArrivalOnStart = arrival.value,
                    onArrivalHandled = { handled++ })
            }
        } }
        text("이어서 하기").assertDoesNotExist()
        draft.value = CourseRegistrationEntryUiState.Ready(CourseDraft(description = "공원 앞 교차로"))
        text("이어서 하기").assertIsDisplayed()
    }

    @Test
    fun `초안 삭제가 실패하면 등록을 열지 않고 기존 초안을 이어서 작성할 수 있다`() {
        coEvery { entry.clearDraft() } returns Result.failure(IllegalStateException("저장소 사용 불가"))
        withDraft()
        text("새로 하기").performClick()
        text("이어서 하기").assertIsDisplayed()
        assertEquals(0, opened)
        text("이어서 하기").performClick()
        ui.waitForIdle()
        coVerify(exactly = 1) { entry.clearDraft() }
        verify(exactly = 1) { registration.onIntent(CourseRegistrationIntent.DraftContinueClicked) }
        verify(exactly = 0) { registration.onIntent(CourseRegistrationIntent.DraftDiscardClicked) }
        assertEquals(1, opened)
    }

    @Test
    fun `새로 작성할 때는 삭제가 끝날 때까지 기다리고 복원 이벤트를 버린다`() {
        val completion = kotlinx.coroutines.CompletableDeferred<Result<Unit>>()
        coEvery { entry.clearDraft() } coAnswers { completion.await() }
        withDraft()
        text("새로 하기").performClick()
        ui.runOnIdle {
            assertEquals(0, opened)
            completion.complete(Result.success(Unit))
        }
        ui.waitForIdle()
        coVerify(exactly = 1) { entry.clearDraft() }
        verify(exactly = 1) { registration.onIntent(CourseRegistrationIntent.DraftDiscardClicked) }
        verify(exactly = 0) { registration.onIntent(CourseRegistrationIntent.DraftContinueClicked) }
        assertEquals(1, opened)
    }

    @Test
    fun `재개 여부를 묻는 중 도착 알림을 받으면 초안을 지우지 않고 홈을 유지한다`() {
        withDraft()
        arrival.value = true
        text("이어서 하기").assertDoesNotExist()
        arrival.value = false
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        assertEquals(1, handled)
        assertEquals(0, opened)
        coVerify(exactly = 0) { entry.clearDraft() }
    }

    @Test
    fun `라이선스를 열었다 닫으면 설정 목록으로 복귀하고 이전 화면으로 이탈하지 않는다`() {
        var exits = 0
        ui.setContent { RodiTheme { com.dororong.rodi.feature.settings.SettingsScreen({ exits++ }, "1.2.3") } }
        text("오픈소스 라이센스").performClick()
        text("차단목록").assertDoesNotExist()
        text("오픈소스 라이센스").assertIsDisplayed()
        ui.onNodeWithContentDescription("뒤로").performClick()
        text("권한 설정 변경").assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, exits) }
    }

    private fun openMain() {
        ui.setContent { CompositionLocalProvider(LocalActivity provides null) {
            RodiTheme {
                MainScreen(onGuestSignUp = {}, openCourseRegistrationOnStart = false,
                    onCourseRegistrationOpened = { opened++ }, openArrivalOnStart = arrival.value,
                    onArrivalHandled = { handled++ })
            }
        } }
        ui.waitForIdle()
    }

    @Test
    fun `홈에서 검색한 장소는 목록 진입으로 전달하고 검색 화면을 한 번만 닫는다`() {
        val result = Channel<SearchEffect>(Channel.UNLIMITED)
        val search = mockk<SearchViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(SearchUiState(isRecentSearchesLoading = false))
            every { effect } returns result.receiveAsFlow()
        }
        models[SearchViewModel::class.java] = search
        val home = models.getValue(HomeViewModel::class.java) as HomeViewModel
        openMain()
        val point = GeoPoint(37.1, 127.5)
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateSearch(point)).getOrThrow() }
        text("최근 검색 내역이 없습니다").assertExists()
        verify(exactly = 1) { search.initialize(point) }
        ui.runOnIdle { result.trySend(SearchEffect.NavigatePlace(109L)).getOrThrow() }
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        text("최근 검색 내역이 없습니다").assertDoesNotExist()
        verify(exactly = 1) { home.onIntent(HomeIntent.PlaceClicked(109L, HomeDetailOrigin.List)) }
    }

    @Test
    fun `마이페이지와 설정에서 도착 알림이 오면 홈으로 한 번 복귀하고 뒤에 설정이 남지 않는다`() {
        val page = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPageUiState(profile = MyPageProfile(nickname = "연습자"), isLoading = false))
            every { effect } returns emptyFlow()
        }
        models[MyPageViewModel::class.java] = page
        val home = models.getValue(HomeViewModel::class.java) as HomeViewModel
        openMain()
        text("홈").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        text("등록").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        text("마이").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        verify(exactly = 1) { home.onIntent(HomeIntent.ListOpenClicked) }
        verify(exactly = 1) { home.onIntent(HomeIntent.RegisterClicked) }
        verify(exactly = 1) { home.onIntent(HomeIntent.MyPageClicked) }
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateMyPage).getOrThrow() }
        ui.onNodeWithContentDescription("설정").performClick()
        text("약관 다시보기").assertExists()
        arrival.value = true
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        text("약관 다시보기").assertDoesNotExist()
        text("내 활동").assertDoesNotExist()
        assertEquals(1, handled)
        assertEquals(0, opened)
    }


    private val saved = PlaceSummary(9, PlaceType.COURSE, "시장 코스", "강변로", GeoPoint(37.4, 127.0),
        101, listOf(PracticeType.ROUNDABOUT), "주행 연습", 1200, null, null, false)

    @Test
    fun `지역 검색 뒤로가기는 결과를 무시하고 재진입한 검색 결과는 지역과 첫 목록을 함께 전달한다`() {
        val result = Channel<SearchEffect>(Channel.UNLIMITED)
        val search = mockk<SearchViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(SearchUiState(isRecentSearchesLoading = false))
            every { effect } returns result.receiveAsFlow()
        }
        models[SearchViewModel::class.java] = search
        val home = models.getValue(HomeViewModel::class.java) as HomeViewModel
        val region = RegionOfficeLocation("fixture", "시장", saved.point, 12)
        openMain()
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateSearch(saved.point)).getOrThrow() }
        text("최근 검색 내역이 없습니다").assertExists()
        ui.onNodeWithContentDescription("뒤로가기").performClick()
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        verify(exactly = 0) { home.onIntent(ofType<HomeIntent.RegionSearchRequested>()) }
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateSearch(saved.point)).getOrThrow() }
        text("최근 검색 내역이 없습니다").assertExists()
        ui.runOnIdle { result.trySend(SearchEffect.NavigateRegion(region, listOf(saved))).getOrThrow() }
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        verify(exactly = 1) { home.onIntent(HomeIntent.RegionSearchRequested(region, listOf(saved))) }
        verify(exactly = 0) { home.onIntent(ofType<HomeIntent.PlaceClicked>()) }
    }

    @Test
    fun `저장 목록 뒤로가기는 마이페이지로 돌아가고 장소를 선택하면 지도 상세로만 연결한다`() {
        models[MyPageViewModel::class.java] = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPageUiState(
                profile = MyPageProfile(nickname = "연습자", savedPlaceCount = 1), isLoading = false))
            every { effect } returns emptyFlow()
        }
        models[SavedCoursesViewModel::class.java] = mockk<SavedCoursesViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(SavedCoursesUiState(isLoading = false, totalCount = 1, places = listOf(saved)))
        }
        val home = models.getValue(HomeViewModel::class.java) as HomeViewModel
        openMain()
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateMyPage).getOrThrow() }
        text("저장목록 (1)").performScrollTo().performClick()
        text(saved.name).assertExists()
        ui.onNodeWithContentDescription("뒤로가기").performClick()
        text("저장목록 (1)").performScrollTo().performClick()
        text(saved.name).performClick()
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        text("마이페이지").assertDoesNotExist()
        verify(exactly = 1) { home.onIntent(HomeIntent.PlaceClicked(saved.id, HomeDetailOrigin.Map)) }
    }


    @Test
    fun `미방문 사유를 닫고 다음 번호로 다시 열면 지난 제출 결과가 새 창을 닫지 않는다`() {
        val state = MutableStateFlow(PracticeSkipReasonUiState(practiceId = 42))
        val vm = mockk<PracticeSkipReasonViewModel>(relaxUnitFun = true) { every { uiState } returns state }
        models[PracticeSkipReasonViewModel::class.java] = vm
        openMain()
        ui.runOnIdle { homeEvents.trySend(HomeEffect.OpenPracticeSkipReason(42)).getOrThrow() }
        text("미방문 사유").assertExists()
        ui.onNodeWithContentDescription("닫기").performClick()
        ui.waitForIdle()
        text("미방문 사유").assertDoesNotExist()
        state.value = PracticeSkipReasonUiState(practiceId = 98)
        ui.runOnIdle { homeEvents.trySend(HomeEffect.OpenPracticeSkipReason(98)).getOrThrow() }
        text("미방문 사유").assertExists()
        state.value = state.value.copy(isSubmitted = true)
        text("소중한 의견 감사해요!").assertIsDisplayed()
        text("확인").performClick()
        ui.waitForIdle()
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
        verify(exactly = 1) { vm.load(42) }
        verify(exactly = 1) { vm.load(98) }
    }

    @Test
    fun `닉네임 저장에 성공하면 마이페이지로 한 번만 돌아가고 홈 탭에 이전 편집기가 남지 않는다`() {
        val page = Channel<MyPageEffect>(Channel.UNLIMITED)
        models[MyPageViewModel::class.java] = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPageUiState(
                profile = MyPageProfile(nickname = "연습자", savedPlaceCount = 1), isLoading = false))
            every { effect } returns page.receiveAsFlow()
        }
        val editor = MutableStateFlow(NicknameUiState(isLoading = false, initialNickname = "연습자", nickname = "연습자"))
        models[NicknameViewModel::class.java] = mockk<NicknameViewModel>(relaxUnitFun = true) {
            every { uiState } returns editor
            every { effect } returns emptyFlow()
        }
        openMain()
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateMyPage).getOrThrow() }
        text("내 활동").assertExists()
        ui.runOnIdle { page.trySend(MyPageEffect.OpenNicknameEditor).getOrThrow() }
        ui.onNodeWithContentDescription("완료").assertIsNotEnabled()
        editor.value = editor.value.copy(saveSucceeded = true)
        ui.waitForIdle()
        text("내 활동").assertExists()
        ui.onNodeWithContentDescription("완료").assertDoesNotExist()
        text("홈").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.waitForIdle()
        text("내 활동").assertDoesNotExist()
        ui.onNodeWithContentDescription("지역 또는 코스 검색").assertExists()
    }

    @Test
    fun `내 활동에서 빈 후기의 연습기록으로 이동한 뒤 뒤로가면 작성한 후기 탭을 복원한다`() {
        models[MyPageViewModel::class.java] = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPageUiState(
                profile = MyPageProfile(nickname = "연습자"), isLoading = false))
            every { effect } returns emptyFlow()
        }
        models[MyPostsViewModel::class.java] = mockk<MyPostsViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPostsUiState(hasPracticeRecords = true))
        }
        models[RegisteredCoursesViewModel::class.java] = mockk<RegisteredCoursesViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(RegisteredCoursesUiState())
        }
        models[PracticeRecordsViewModel::class.java] = mockk<PracticeRecordsViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(PracticeRecordsUiState(initialError = "조회 오류"))
        }
        openMain()
        ui.runOnIdle { homeEvents.trySend(HomeEffect.NavigateMyPage).getOrThrow() }
        text("내 활동").performScrollTo().performClick()
        text("작성한 후기").performClick()
        text("연습기록 보러가기").performClick()
        text("다시 시도").assertExists()
        ui.onNodeWithContentDescription("뒤로").performClick()
        ui.waitForIdle()
        text("연습기록 보러가기").assertExists()
        text("코스 등록하기").assertDoesNotExist()
    }

}
