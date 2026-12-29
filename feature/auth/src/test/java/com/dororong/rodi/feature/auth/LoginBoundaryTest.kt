package com.dororong.rodi.feature.auth

import app.cash.turbine.test
import com.dororong.rodi.core.domain.model.auth.*
import com.dororong.rodi.core.domain.usecase.auth.*
import io.mockk.*
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginBoundaryTest {
    private val dispatcher = StandardTestDispatcher()
    private val login = mockk<LoginWithKakaoUseCase>()
    private val restore = mockk<RestoreWithKakaoUseCase>()
    private val guest = mockk<GrantGuestAccessUseCase>()
    private val vm = LoginViewModel(login, restore, guest)
    @BeforeEach fun setup() {
        Dispatchers.setMain(dispatcher)
        coEvery { login("pending") } returns Result.success(LoginResult.WithdrawalPending(null, null))
    }
    @AfterEach fun reset() = Dispatchers.resetMain()

    @Test
    fun `복구 취소 후 재확인해도 이전 로그인 정보를 사용하지 않는다`() = runTest(dispatcher) {
        vm.onRecoveryDismiss()
        vm.onRecoveryConfirm()
        vm.onKakaoLoginResult("pending")
        runCurrent()
        assertEquals(LoginUiState.RecoveryRequired(), vm.uiState.value)
        vm.onRecoveryDismiss()
        vm.onRecoveryConfirm()
        advanceUntilIdle()
        assertEquals(LoginUiState.Idle, vm.uiState.value)
        coVerify(exactly = 0) { restore(any()) }
    }

    @Test
    fun `계정 복구 요청 중 닫기와 중복 요청을 막고 복구 기한이 지나면 재시도를 중단한다`() = runTest(dispatcher) {
        val response = CompletableDeferred<AccountRestoreResult>()
        coEvery { restore("pending") } coAnswers { Result.success(response.await()) }
        vm.onKakaoLoginResult("pending")
        runCurrent()
        vm.onRecoveryConfirm()
        vm.onRecoveryDismiss()
        vm.onRecoveryConfirm()
        runCurrent()
        assertEquals(LoginUiState.RecoveryRequired(isRestoring = true), vm.uiState.value)
        response.complete(AccountRestoreResult.WithdrawalLocked(Instant.EPOCH))
        advanceUntilIdle()
        assertEquals(LoginUiState.WithdrawalLocked(Instant.EPOCH), vm.uiState.value)
        vm.onWithdrawalLockedDismiss()
        vm.onRecoveryConfirm()
        advanceUntilIdle()
        assertEquals(LoginUiState.Idle, vm.uiState.value)
        coVerify(exactly = 1) { restore("pending") }
    }

    @Test
    fun `복구 실패와 처리 대기에는 재시도를 허용하고 재가입 날짜 누락은 이동 없이 알린다`() = runTest(dispatcher) {
        coEvery { restore("pending") } returnsMany listOf(Result.failure(IllegalStateException()),
            Result.success(AccountRestoreResult.WithdrawalPending(null, null)),
            Result.success(AccountRestoreResult.WithdrawalLocked(null)))
        vm.effect.test {
            vm.onKakaoLoginResult("pending")
            runCurrent()
            for (message in listOf("계정 복구에 실패했습니다.", "계정 복구를 완료하지 못했습니다.", "재가입 가능 날짜를 불러오지 못했어요.")) {
                assertEquals(LoginUiState.RecoveryRequired(), vm.uiState.value)
                vm.onRecoveryConfirm()
                advanceUntilIdle()
                assertEquals(LoginEffect.ShowSnackbar(message), awaitItem())
            }
            assertEquals(LoginUiState.Idle, vm.uiState.value)
            expectNoEvents()
        }
    }

    @Test
    fun `게스트 접근 취소에는 이동하지 않고 저장 실패와 외부 로그인 오류는 각각 한 번 알린다`() = runTest(dispatcher) {
        coEvery { guest() } throws CancellationException()
        vm.effect.test {
            vm.onSkipClick()
            advanceUntilIdle()
            expectNoEvents()
            coEvery { guest() } throws IllegalStateException()
            vm.onSkipClick()
            advanceUntilIdle()
            assertEquals(LoginEffect.ShowSnackbar("둘러보기를 시작할 수 없습니다. 다시 시도해주세요."), awaitItem())
            vm.onKakaoLoginFailed("외부 로그인 실패")
            advanceUntilIdle()
            assertEquals(LoginEffect.ShowSnackbar("외부 로그인 실패"), awaitItem())
            expectNoEvents()
        }
    }
}
