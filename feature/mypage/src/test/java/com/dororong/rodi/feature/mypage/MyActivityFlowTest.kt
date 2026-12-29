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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.dororong.rodi.core.domain.model.course.CourseApprovalStatus
import com.dororong.rodi.core.domain.model.course.RegisteredCourse
import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel
import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.feature.mypage.myposts.*
import com.dororong.rodi.feature.mypage.registeredcourses.*
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import com.dororong.rodi.feature.mypage.testmenu.*
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class MyActivityFlowTest {
    @get:Rule val ui = createComposeRule()
    private val courses = MutableStateFlow(RegisteredCoursesUiState())
    private val reviews = MutableStateFlow(MyPostsUiState())
    private val postsVm by lazy { mockk<MyPostsViewModel>(relaxUnitFun = true) { every { uiState } returns reviews } }
    private val coursesVm by lazy { mockk<RegisteredCoursesViewModel>(relaxUnitFun = true) { every { uiState } returns courses } }
    private val clicks = mutableListOf<String>()
    private val review = MyPost(8L, "동쪽 공원", Review(13, 8, "필자", OnboardingLevel.ROOKIE, true,
        ReviewDifficulty.EASY, ReviewCongestion.QUIET, PracticeMethod.SOLO, "운전하기 좋은 도로", null,
        true, true, false, Instant.parse("2026-05-10T00:00:00Z"), true))
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)

    private fun show() {
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(coursesVm)!!
        }
        val owner = object : androidx.lifecycle.ViewModelStoreOwner {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
        }
        ui.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            ViewModelProvider(owner, factory)[RegisteredCoursesViewModel::class.java]
            RodiTheme {
                MyPostsScreen(
                    onBack = { clicks.add("back") }, onPracticeRecordsClick = { clicks.add("records") },
                    onEditReviewClick = { clicks.add("edit-" + it.placeId) }, viewModel = postsVm,
                    onRegisterCourseClick = { clicks.add("register") },
                )
            }
            }
        }
    }

    @Test
    fun `후기 수정은 해당 장소를 전달하고 삭제는 확인하기 전까지 요청되지 않는다`() {
        reviews.value = MyPostsUiState(posts = listOf(review))
        show()
        text("작성한 후기").performClick()
        text("동쪽 공원").assertIsDisplayed()
        desc("더보기").performClick()
        text("수정하기").performClick()
        ui.runOnIdle { assertEquals(listOf("edit-8"), clicks) }
        desc("더보기").performClick()
        text("삭제하기").performClick()
        text("정말 삭제하시겠습니까?").assertIsDisplayed()
        text("취소").performClick()
        verify(exactly = 0) { postsVm.delete(any()) }
        desc("더보기").performClick()
        text("삭제하기").performClick()
        text("삭제하기").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { postsVm.delete(review) }
    }

    @Test
    fun `빈 목록은 등록과 연습 이력 이동을 구분하고 후기 오류 재시도는 초기 목록만 요청한다`() {
        show()
        text("코스 등록하기").performClick()
        text("작성한 후기").performClick()
        text("연습기록 보러가기").assertDoesNotExist()
        reviews.value = MyPostsUiState(hasPracticeRecords = true)
        text("연습기록 보러가기").performClick()
        ui.runOnIdle { assertEquals(listOf("register", "records"), clicks) }
        reviews.value = MyPostsUiState(isLoading = true)
        text("아직 작성한 후기가 없어요!").assertDoesNotExist()
        reviews.value = MyPostsUiState(errorMessage = "동기화 실패")
        text("다시 시도").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { postsVm.clearError() }
        verify(exactly = 1) { postsVm.loadInitial() }
    }

    @Test
    fun `심사 상태별 빈 필터 안내를 구분하고 목록에서 사라진 코스는 삭제하지 않는다`() {
        show()
        desc("필터 열기").performClick()
        text("검토중").performClick()
        verify(exactly = 1) { coursesVm.selectFilter(RegisteredCourseFilter.PENDING) }
        for ((filter, message) in listOf(
            RegisteredCourseFilter.PENDING to "검토중인 코스가 없어요!",
            RegisteredCourseFilter.APPROVED to "승인된 코스가 없어요!",
            RegisteredCourseFilter.REJECTED to "반려된 코스가 없어요!",
        )) {
            courses.value = RegisteredCoursesUiState(selectedFilter = filter)
            text(message).assertIsDisplayed()
            text("코스 등록하기").assertDoesNotExist()
        }
        val course = RegisteredCourse(91L, "시내 연습", CourseApprovalStatus.PENDING, Instant.EPOCH)
        courses.value = RegisteredCoursesUiState(courses = listOf(course))
        text("시내 연습").assertIsDisplayed()
        desc("더보기").performClick()
        text("삭제하기").performClick()
        text("정말 삭제하시겠습니까?").assertIsDisplayed()
        courses.value = RegisteredCoursesUiState()
        text("정말 삭제하시겠습니까?").assertDoesNotExist()
        verify(exactly = 0) { coursesVm.delete(any()) }
    }

    @Test
    fun `프로필을 처음 불러오지 못하면 재시도하고 새로고침 실패 시 기존 메뉴는 유지한다`() {
        val page = MutableStateFlow(MyPageUiState())
        val vm = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns page
            every { effect } returns emptyFlow()
        }
        ui.setContent { RodiTheme {
            MyPageScreen({ clicks.add("settings") }, {}, { clicks.add("saved") }, {},
                { clicks.add("posts") }, { _, _ -> }, viewModel = vm)
        } }
        text("내 활동").assertDoesNotExist()
        page.value = MyPageUiState(isLoading = false, errorMessage = "일시 오류")
        text("다시 시도").performClick()
        ui.waitForIdle()
        verify(atLeast = 2) { vm.refresh() }
        page.value = MyPageUiState(profile = MyPageProfile(nickname = "운전자", savedPlaceCount = 7),
            isLoading = false, errorMessage = "일시 오류")
        desc("설정").performClick()
        text("저장목록 (7)").performScrollTo().performClick()
        text("내 활동").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("settings", "saved", "posts"), clicks) }
    }
    @Test
    fun `닉네임 제한 일자를 알리고 편집 허용 전에는 편집 화면을 열지 않는다`() {
        val channel = kotlinx.coroutines.channels.Channel<MyPageEffect>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val vm = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPageUiState(profile = MyPageProfile(nickname = "운전자"), isLoading = false))
            every { effect } returns channel.receiveAsFlow()
        }
        ui.setContent { RodiTheme {
            MyPageScreen({}, {}, {}, {}, {}, { _, _ -> }, onNicknameClick = { clicks.add("edit") }, viewModel = vm)
        } }
        text("테스트").assertDoesNotExist()
        ui.runOnIdle { channel.trySend(MyPageEffect.NicknameChangeRestricted(java.time.LocalDate.of(2027, 1, 9))) }
        text("1/9일부터 닉네임 변경이 가능해요.").assertExists()
        ui.runOnIdle {
            assertEquals(emptyList<String>(), clicks)
            channel.trySend(MyPageEffect.OpenNicknameEditor)
        }
        ui.mainClock.advanceTimeBy(5500)
        ui.runOnIdle { assertEquals(listOf("edit"), clicks) }
    }

    @Test
    fun `진단 중 연속 선택은 한 번만 처리하고 계정 확인 창을 취소하면 삭제 요청을 보내지 않는다`() {
        val completion = kotlinx.coroutines.CompletableDeferred<String>()
        val action = TestMenuAction("상태 조회") {
            clicks.add("read")
            completion.await()
        }
        val vm = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(MyPageUiState(profile = MyPageProfile(nickname = "운전자"), isLoading = false))
            every { effect } returns emptyFlow()
        }
        ui.setContent { RodiTheme {
            MyPageScreen({}, {}, {}, {}, {}, { _, _ -> },
                testMenuSections = listOf(TestMenuSection("진단", listOf(action))), viewModel = vm)
        } }
        text("테스트").performScrollTo().performClick()
        text("진단").performClick()
        text("상태 조회").performClick()
        text("상태 조회").performClick()
        ui.runOnIdle {
            assertEquals(listOf("read"), clicks)
            completion.complete("정상")
        }
        text("정상").assertIsDisplayed()
        text("확인").performClick()
        text("뒤로").performClick()
        text("계정").performClick()
        text("계정 즉시 삭제").performClick()
        text("DEBUG 계정을 즉시 삭제할까요?").assertIsDisplayed()
        text("취소").performClick()
        text("DEBUG 계정을 즉시 삭제할까요?").assertDoesNotExist()
        verify(exactly = 0) { vm.hardDelete() }
    }


    @Test
    fun `첫 코스 실패와 추가 실패의 재시도를 구분하고 기존 항목이 있으면 화면을 지우지 않는다`() {
        courses.value = RegisteredCoursesUiState(isLoading = true)
        show()
        text("코스 등록하기").assertDoesNotExist()
        courses.value = RegisteredCoursesUiState(errorMessage = "첫 화면 실패")
        ui.onAllNodesWithText("첫 화면 실패").assertCountEquals(1)
        text("다시 시도").performClick()
        verify(exactly = 1) { coursesVm.retry() }
        verify(exactly = 0) { coursesVm.clearError() }
        val course = RegisteredCourse(23L, "서울 주행", CourseApprovalStatus.APPROVED, Instant.EPOCH)
        val page = RegisteredCoursesUiState(courses = listOf(course), hasNext = true, nextCursor = "second")
        courses.value = page.copy(isLoadingMore = true)
        text(course.name).assertIsDisplayed()
        text("다시 시도").assertDoesNotExist()
        courses.value = page.copy(appendErrorMessage = "추가 실패")
        ui.onAllNodesWithText("추가 실패").assertCountEquals(1)
        text("다시 시도").performClick()
        verify(exactly = 1) { coursesVm.clearError() }
        verify(exactly = 2) { coursesVm.retry() }
        courses.value = page.copy(errorMessage = "삭제 실패")
        text(course.name).assertIsDisplayed()
        text("삭제 실패").assertExists()
        text("다시 시도").assertDoesNotExist()
    }

    @Test
    fun `삭제 취소 후 재선택한 반려 코스만 요청하고 응답 대기 중 재확인을 막는다`() {
        val course = RegisteredCourse(28L, "바닷가", CourseApprovalStatus.REJECTED, Instant.EPOCH)
        courses.value = RegisteredCoursesUiState(courses = listOf(course))
        show()
        desc("더보기").performClick()
        text("삭제하기").performClick()
        text("취소").performClick()
        verify(exactly = 0) { coursesVm.delete(any()) }
        desc("더보기").performClick()
        text("삭제하기").performClick()
        text("정말 삭제하시겠습니까?").assertIsDisplayed()
        ui.onNode(hasText("삭제하기") and hasAnyAncestor(isDialog())).performClick()
        courses.value = courses.value.copy(deletingCourseId = course.courseId)
        ui.onNode(hasText("삭제하기") and hasAnyAncestor(isDialog())).performClick()
        verify(exactly = 1) { coursesVm.delete(course) }
    }


    @Test
    fun `코스 단독 화면에서 다시 불러온 목록의 재시도와 삭제 요청은 현재 목록만 사용한다`() {
        val owner = mutableStateOf(coursesVm)
        val rows = MutableStateFlow(RegisteredCoursesUiState(errorMessage = "동기화 실패"))
        val replacement = mockk<RegisteredCoursesViewModel>(relaxUnitFun = true) {
            every { uiState } returns rows
        }
        ui.setContent { RodiTheme {
            val current = owner.value
            RegisteredCoursesScreen(
                onRegisterCourseClick = { clicks.add(if (current === coursesVm) "first" else "next") },
                viewModel = current,
            )
        } }
        text("코스 등록하기").performClick()
        owner.value = replacement
        text("다시 시도").performClick()
        verify(exactly = 0) { replacement.clearError() }
        verify(exactly = 1) { replacement.retry() }
        verify(exactly = 0) { coursesVm.retry() }
        val item = RegisteredCourse(12, "서쪽 교차로", CourseApprovalStatus.PENDING, Instant.EPOCH)
        rows.value = RegisteredCoursesUiState(courses = listOf(item))
        desc("더보기").performClick()
        text("삭제하기").performClick()
        ui.onNode(hasText("삭제하기") and hasAnyAncestor(isDialog())).performClick()
        ui.waitForIdle()
        verify(exactly = 1) { replacement.delete(item) }
        verify(exactly = 0) { coursesVm.delete(any()) }
        rows.value = RegisteredCoursesUiState()
        text("코스 등록하기").performClick()
        ui.runOnIdle { assertEquals(listOf("first", "next"), clicks) }
    }

    @Test
    fun `내 활동의 표시 계정이 바뀌면 전 계정 후기와 수정 대상이 남지 않는다`() {
        val owner = mutableStateOf(postsVm)
        val next = review.copy(placeId = 32, placeName = "서쪽 광장", review = review.review.copy(reviewId = 46, memberId = 32))
        val rows = MutableStateFlow(MyPostsUiState(posts = listOf(next)))
        val replacement = mockk<MyPostsViewModel>(relaxUnitFun = true) { every { uiState } returns rows }
        reviews.value = MyPostsUiState(posts = listOf(review))
        val store = object : androidx.lifecycle.ViewModelStoreOwner {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
        }
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>) = modelClass.cast(coursesVm)!!
        }
        ViewModelProvider(store, factory)[RegisteredCoursesViewModel::class.java]
        ui.setContent { CompositionLocalProvider(LocalViewModelStoreOwner provides store) {
            RodiTheme {
                val current = owner.value
                val account = if (current === postsVm) "A" else "B"
                MyPostsScreen(
                    onBack = { clicks.add(account + "-back") },
                    onPracticeRecordsClick = { clicks.add(account + "-records") },
                    onEditReviewClick = { clicks.add(account + "-" + it.placeId) },
                    onRegisterCourseClick = { clicks.add(account + "-register") },
                    viewModel = current,
                )
            }
        } }
        text("작성한 후기").performClick()
        text("동쪽 공원").assertIsDisplayed()
        owner.value = replacement
        ui.waitForIdle()
        text("서쪽 광장").assertIsDisplayed()
        text("동쪽 공원").assertDoesNotExist()
        desc("더보기").performClick()
        text("수정하기").performClick()
        rows.value = MyPostsUiState(hasPracticeRecords = true)
        text("연습기록 보러가기").performClick()
        ui.runOnIdle { assertEquals(listOf("B-32", "B-records"), clicks) }
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test
    fun `회원 교체 뒤 저장목록과 운전 목표와 설정 이동에 이전 회원 정보가 섞이지 않는다`() {
        val page = MutableStateFlow(MyPageUiState(profile = MyPageProfile(nickname = "가", savedPlaceCount = 1), isLoading = false))
        val vm = mockk<MyPageViewModel>(relaxUnitFun = true) {
            every { uiState } returns page
            every { effect } returns emptyFlow()
        }
        val account = mutableStateOf("가")
        ui.setContent { RodiTheme {
            val id = account.value
            MyPageScreen(
                { clicks.add(id+"설정") }, { clicks.add(id+"목표") }, { clicks.add(id+"저장") },
                { clicks.add(id+"기록") }, { clicks.add(id+"활동") }, { _, _ -> clicks.add(id+"후기") },
                onNicknameClick = { clicks.add(id+"편집") }, viewModel = vm)
        } }
        text("저장목록 (1)").performScrollTo().performClick()
        ui.runOnIdle {
            account.value = "나"
            page.value = MyPageUiState(profile = MyPageProfile(nickname = "나", drivingGoal = "주차", savedPlaceCount = 4), isLoading = false)
        }
        text("저장목록 (1)").assertDoesNotExist()
        text("저장목록 (4)").performScrollTo().performClick()
        desc("운전 목표 수정").performScrollTo().assertIsDisplayed().performClick()
        desc("설정").performClick()
        ui.runOnIdle { assertEquals(listOf("가저장","나저장","나목표","나설정"), clicks) }
    }


    @Test
    fun `목록을 교체하면 열린 삭제 확인을 닫고 오류 복구와 다음 등록은 새 목록으로 전달한다`() {
        val old = RegisteredCourse(91L, "이전 코스", CourseApprovalStatus.PENDING, Instant.EPOCH)
        val current = RegisteredCourse(44L, "현재 코스", CourseApprovalStatus.APPROVED, Instant.EPOCH)
        val owner = mutableStateOf("A")
        val rows = mutableStateOf(RegisteredCoursesUiState(courses = listOf(old)))
        val paging = mutableListOf<String>()
        ui.setContent {
            RodiTheme {
                val id = owner.value
                val list = androidx.compose.runtime.key(id) { androidx.compose.foundation.lazy.rememberLazyListState() }
                RegisteredCoursesContent(
                    state = rows.value,
                    onFilterSelected = { clicks.add(id + it.name) },
                    onRegisterCourseClick = { clicks.add(id + "등록") },
                    onLoadInitial = { clicks.add(id + "첫화면") },
                    onLoadNext = { paging.add(id) },
                    onRetry = { clicks.add(id + "재시도") },
                    onClearError = { clicks.add(id + "해제") },
                    onDelete = { clicks.add(id + it.courseId) },
                    listState = list,
                    applyNavigationBarsPadding = id == "A",
                )
            }
        }
        desc("더보기").performClick()
        text("삭제하기").performClick()
        text("정말 삭제하시겠습니까?").assertIsDisplayed()
        ui.runOnIdle {
            owner.value = "B"
            rows.value = RegisteredCoursesUiState(courses = listOf(current), hasNext = true,
                nextCursor = "new", appendErrorMessage = "다음 코스 실패")
        }
        text("이전 코스").assertDoesNotExist()
        text("정말 삭제하시겠습니까?").assertDoesNotExist()
        text("현재 코스").assertIsDisplayed()
        text("다시 시도").performClick()
        ui.runOnIdle {
            assertEquals("B", paging.last())
            assertEquals(listOf("B해제", "B재시도"), clicks)
        }
        rows.value = RegisteredCoursesUiState(courses = listOf(current))
        desc("더보기").performClick()
        text("삭제하기").performClick()
        ui.onNode(hasText("삭제하기") and hasAnyAncestor(isDialog())).performClick()
        rows.value = RegisteredCoursesUiState()
        text("코스 등록하기").performClick()
        desc("필터 열기").performClick()
        text("검토중").performClick()
        ui.runOnIdle {
            assertEquals(listOf("B해제", "B재시도", "B44", "B등록", "BPENDING"), clicks)
        }
    }

}
