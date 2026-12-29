package com.dororong.rodi.feature.settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import kotlinx.coroutines.flow.receiveAsFlow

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
import com.dororong.rodi.feature.settings.account.*
import com.dororong.rodi.feature.settings.blocked.*
import com.dororong.rodi.feature.settings.permission.*
import com.dororong.rodi.core.domain.model.driving.LiveUpdateSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.emptyFlow

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class SettingsSafetyTest {
    @get:Rule val ui = createComposeRule()
    private fun text(label: String) = ui.onNodeWithText(label)
    private fun back() = ui.onNodeWithContentDescription("뒤로").performClick()

    @Test
    fun `계정 삭제와 로그아웃은 취소 시 요청을 보내지 않고 확인 시에만 구분해서 전달한다`() {
        val state = MutableStateFlow(AccountSettingsUiState())
        val vm = mockk<AccountSettingsViewModel>(relaxUnitFun = true) {
            every { uiState } returns state
            every { effect } returns emptyFlow()
        }
        var inquiries = 0
        ui.setContent { RodiTheme { AccountSettingsScreen({}, { inquiries++ }, vm) } }
        text("문의하기").performClick()
        ui.runOnIdle { assertEquals(1, inquiries) }
        text("계정 삭제하기").performClick()
        text("정말 계정을 삭제하시겠습니까?").assertIsDisplayed()
        text("아니오").performClick()
        verify(exactly = 0) { vm.confirm(any()) }
        text("로그아웃").performClick()
        text("로그아웃 하시겠습니까?").assertIsDisplayed()
        state.value = AccountSettingsUiState(isSubmitting = true)
        text("예").assertIsNotEnabled()
        text("아니오").assertIsNotEnabled()
        state.value = AccountSettingsUiState()
        text("예").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.confirm(AccountAction.Logout) }
        verify(exactly = 0) { vm.confirm(AccountAction.Withdraw) }
        text("계정 삭제하기").performClick()
        text("예").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.confirm(AccountAction.Withdraw) }
    }

    @Test
    fun `차단목록에서 초기 오류와 빈 상태를 구분하고 선택한 회원에게만 해제를 요청한다`() {
        val state = MutableStateFlow(BlockedMembersUiState(isLoading = true))
        val vm = mockk<BlockedMembersViewModel>(relaxUnitFun = true) { every { uiState } returns state }
        ui.setContent { RodiTheme { BlockedMembersScreen(onBack = {}, viewModel = vm) } }
        text("불러오는 중…").assertIsDisplayed()
        state.value = BlockedMembersUiState(initialError = "조회 실패")
        text("차단한 사용자가 없습니다.").assertDoesNotExist()
        text("다시 시도").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.loadInitial() }
        state.value = BlockedMembersUiState()
        text("차단한 사용자가 없습니다.").assertIsDisplayed()
        val a = BlockedMember(7L, "첫째", Instant.EPOCH)
        val b = BlockedMember(11L, "둘째", Instant.EPOCH)
        state.value = BlockedMembersUiState(members = listOf(a, b))
        text("둘째").assertIsDisplayed()
        ui.onAllNodesWithText("차단해제")[1].performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.unblock(b) }
        verify(exactly = 0) { vm.unblock(a) }
    }

    @Test
    fun `약관과 출처에서 뒤로 가면 앱을 나가지 않고 설정 목록으로 복귀한다`() {
        var exits = 0
        ui.setContent { RodiTheme { SettingsScreen({ exits++ }, "1.2.3") } }
        text("약관 다시보기").performClick()
        for (label in listOf("서비스 이용약관", "개인정보처리방침", "위치기반 서비스 이용약관")) {
            text(label).assertIsDisplayed()
        }
        back()
        text("데이터 출처").performClick()
        text("차단목록").assertDoesNotExist()
        back()
        text("차단목록").assertExists()
        ui.runOnIdle { assertEquals(0, exits) }
        back()
        ui.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun `실시간 업데이트 스위치가 권한 요청과 분리되어 설정 변경만 전달한다`() {
        val updates = MutableStateFlow(LiveUpdateSettings(isEnabled = false))
        val vm = mockk<PermissionSettingsViewModel>(relaxUnitFun = true) {
            every { hasRequestedLocationPermission } returns flowOf(false)
            every { hasRequestedNotificationPermission } returns flowOf(false)
            every { liveUpdateSettings } returns updates
        }
        ui.setContent { RodiTheme { PermissionSettingsScreen(onBack = {}, viewModel = vm) } }
        text("위치").assertIsDisplayed()
        text("주행 상태 알림").assertIsDisplayed()
        text("실시간 업데이트").assertIsDisplayed()
        ui.onNode(isToggleable()).assertIsOff().performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.setLiveUpdateEnabled(true) }
        updates.value = LiveUpdateSettings(isEnabled = true)
        ui.onNode(isToggleable()).assertIsOn()
        verify(exactly = 0) { vm.markLocationPermissionRequested() }
        verify(exactly = 0) { vm.markNotificationPermissionRequested() }
    }
    @Test
    fun `지원 정보에는 버전과 기기와 OS만 포함하고 버전 코드 조회가 실패해도 복사할 정보를 유지한다`() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val version = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
        val device = "기기: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
        val api = "Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"
        assertEquals(listOf("앱 버전: 3.2 ($version)", device, api), appSupportInfo(app, "3.2").lines())
        val missing = object : android.content.ContextWrapper(app) {
            override fun getPackageName() = "invalid.fixture.unknown"
        }
        assertEquals(listOf("앱 버전: 3.2", device, api), appSupportInfo(missing, "3.2").lines())
    }

    @Test
    fun `문의는 계정 정보나 첨부 파일이 없는 메일 초안만 요청하며 앱이 없으면 대안을 안내한다`() {
        val actions = mutableListOf<android.content.Intent>()
        val fake = object : android.content.ContextWrapper(org.robolectric.RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: android.content.Intent) {
                actions += intent
                throw android.content.ActivityNotFoundException()
            }
        }
        var exits = 0
        ui.setContent {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides fake) {
                RodiTheme { InquiryScreen { exits++ } }
            }
        }
        text("문의 이메일").performClick()
        ui.onNodeWithText("메일 앱을 열 수 없습니다", substring = true).assertIsDisplayed()
        val request = actions.single()
        assertEquals(android.content.Intent.ACTION_SENDTO, request.action)
        assertEquals("mailto", request.data?.scheme)
        assertEquals(null, request.extras)
        assertEquals(null, request.clipData)
        assertEquals(false, request.dataString!!.contains("?"))
        back()
        ui.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun `최초 요청은 위치 두 항목과 알림 하나를 구분하고 거부 뒤 다음 탭은 앱 설정만 연다`() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
        val notify = android.Manifest.permission.POST_NOTIFICATIONS
        val shadow = org.robolectric.Shadows.shadowOf(app)
        shadow.denyPermissions(fine, coarse, notify)
        val locationHistory = MutableStateFlow(false)
        val notificationHistory = MutableStateFlow(false)
        val vm = mockk<PermissionSettingsViewModel>(relaxUnitFun = true) {
            every { hasRequestedLocationPermission } returns locationHistory
            every { hasRequestedNotificationPermission } returns notificationHistory
            every { liveUpdateSettings } returns flowOf(LiveUpdateSettings(isEnabled = false))
        }
        val calls = mutableListOf<Set<String>>()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
                ) {
                    if (input is String) {
                        calls.add(setOf(input))
                        dispatchResult(requestCode, true)
                    } else {
                        val group = (input as Array<*>).map { it as String }.toSet()
                        calls.add(group)
                        dispatchResult(requestCode, group.associateWith { false })
                    }
                }
            }
        }
        ui.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
            RodiTheme { PermissionSettingsScreen(onBack = {}, viewModel = vm) }
        } }
        text("위치").performClick()
        text("주행 상태 알림").performClick()
        ui.waitForIdle()
        assertEquals(listOf(setOf(fine, coarse), setOf(notify)), calls)
        ui.onAllNodesWithText("허용됨", useUnmergedTree = true).assertCountEquals(1)
        ui.onAllNodesWithText("미허용", useUnmergedTree = true).assertCountEquals(1)
        locationHistory.value = true
        notificationHistory.value = true
        for (name in listOf("위치", "주행 상태 알림")) {
            text(name).performClick()
            ui.waitForIdle()
            val intent = requireNotNull(shadow.nextStartedActivity)
            assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
            assertEquals("package:" + app.packageName, intent.dataString)
        }
        verify(exactly = 1) { vm.markLocationPermissionRequested() }
        verify(exactly = 1) { vm.markNotificationPermissionRequested() }
        assertEquals(2, calls.size)
    }

    @Test
    fun `계정 작업 실패를 안내하고 화면 재연결 후 새 계정의 문의와 로그아웃만 처리한다`() {
        val effects = kotlinx.coroutines.channels.Channel<AccountSettingsEffect>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val first = mockk<AccountSettingsViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(AccountSettingsUiState())
            every { effect } returns effects.receiveAsFlow()
        }
        val second = mockk<AccountSettingsViewModel>(relaxUnitFun = true) {
            every { uiState } returns MutableStateFlow(AccountSettingsUiState())
            every { effect } returns emptyFlow()
        }
        val owner = mutableStateOf(first)
        val events = mutableListOf<String>()
        ui.setContent { RodiTheme {
            val vm = owner.value
            val id = if (vm === first) "A" else "B"
            AccountSettingsScreen({ events.add("back-" + id) }, { events.add("support-" + id) }, vm)
        } }
        text("로그아웃").performClick()
        text("예").performClick()
        ui.runOnIdle { effects.trySend(AccountSettingsEffect.ShowError("요청을 처리하지 못했습니다")) }
        text("요청을 처리하지 못했습니다").assertExists()
        ui.mainClock.advanceTimeBy(6000)
        owner.value = second
        text("문의하기").performClick()
        text("로그아웃").performClick()
        text("예").performClick()
        back()
        ui.waitForIdle()
        verify(exactly = 1) { first.confirm(AccountAction.Logout) }
        verify(exactly = 1) { second.confirm(AccountAction.Logout) }
        assertEquals(listOf("support-B", "back-B"), events)
    }

}
