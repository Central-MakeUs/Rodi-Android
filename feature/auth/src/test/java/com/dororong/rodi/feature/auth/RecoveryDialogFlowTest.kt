package com.dororong.rodi.feature.auth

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
import androidx.activity.compose.LocalActivity
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.time.Instant
import io.mockk.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class RecoveryDialogFlowTest {
    @get:Rule val ui = createComposeRule()
    private val state = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
    private val effects = Channel<LoginEffect>(Channel.UNLIMITED)
    private val vm = mockk<LoginViewModel>(relaxUnitFun = true) {
        every { uiState } returns state
        every { effect } returns effects.receiveAsFlow()
    }
    private val navigation = mutableListOf<Boolean?>()
    private fun text(x: String) = ui.onNodeWithText(x)
    private fun show() {
        ui.setContent {
            CompositionLocalProvider(LocalActivity provides null) {
                RodiTheme { LoginScreen({ navigation.add(it) }, false, viewModel = vm) }
            }
        }
    }

    @Test
    fun `복구 진행 중 양쪽 버튼을 잠그고 재가입 제한으로 전환하면 이전 복구 버튼을 제거한다`() {
        show()
        state.value = LoginUiState.RecoveryRequired()
        text("예").performClick()
        state.value = LoginUiState.RecoveryRequired(true)
        text("복구 중").assertIsNotEnabled().performClick()
        text("아니오").assertIsNotEnabled().performClick()
        verify(exactly = 1) { vm.onRecoveryConfirm() }
        verify(exactly = 0) { vm.onRecoveryDismiss() }
        state.value = LoginUiState.RecoveryRequired()
        text("아니오").performClick()
        verify(exactly = 1) { vm.onRecoveryDismiss() }
        state.value = LoginUiState.WithdrawalLocked(Instant.parse("2027-05-10T00:00:00Z"))
        text("아니오").assertDoesNotExist()
        text("확인").performClick()
        verify(exactly = 1) { vm.onWithdrawalLockedDismiss() }
        ui.runOnIdle { assertEquals(emptyList<Boolean?>(), navigation) }
    }

    @Test
    fun `호스트 없는 로그인은 실패로 알리고 다음 화면 이벤트만 화면 이동을 발생시킨다`() {
        show()
        text("카카오로 시작하기").performClick()
        verify(exactly = 1) { vm.onKakaoLoginFailed("로그인을 진행할 수 없습니다. 다시 시도해주세요.") }
        verify(exactly = 0) { vm.onKakaoLoginResult(any()) }
        ui.runOnIdle { effects.trySend(LoginEffect.ShowSnackbar("인증 오류")).getOrThrow() }
        text("인증 오류").assertExists()
        ui.runOnIdle {
            assertEquals(emptyList<Boolean?>(), navigation)
            effects.trySend(LoginEffect.NavigateNext(false)).getOrThrow()
        }
        ui.runOnIdle { assertEquals(listOf(false), navigation) }
    }
}
