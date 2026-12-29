package com.dororong.rodi.feature.entry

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
import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel
import com.dororong.rodi.core.domain.model.onboarding.OnboardingAnalysisCopy
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class EntryTransitionsTest {
    @get:Rule val ui = createComposeRule()
    private val state = MutableStateFlow(EntryUiState())
    private val events = Channel<EntryEffect>(Channel.UNLIMITED)
    private val vm by lazy { mockk<EntryViewModel>(relaxUnitFun = true) {
        every { uiState } returns state
        every { effect } returns events.receiveAsFlow()
    } }
    private var completed = 0
    private fun show() = ui.setContent { RodiTheme { EntryFlow({ completed++ }, vm) } }
    private fun text(label: String) = ui.onNodeWithText(label)

    @Test
    fun `복원 전에는 약관을 노출하지 않고 운전 자격 세 가지를 모두 확인해야 다음으로 이동한다`() {
        show()
        text("로디 서비스 시작하기").assertDoesNotExist()
        state.value = EntryUiState(isRestored = true)
        text("다음").assertIsNotEnabled()
        state.value = state.value.copy(serviceTermsChecked = true, privacyTermsChecked = true)
        text("다음").assertIsNotEnabled()
        state.value = state.value.copy(locationTermsChecked = true)
        text("다음").assertIsEnabled()
        state.value = state.value.copy(step = EntryStep.PRECAUTIONS)
        text("운전 자격 및 주의 사항").assertExists()
        for (missing in 0..2) {
            state.value = state.value.copy(licenseChecked = missing != 0, companionChecked = missing != 1,
                precautionAgreementChecked = missing != 2)
            text("다음").assertIsNotEnabled()
        }
        text("위 내용을 확인하고 동의합니다.").performScrollTo().performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.togglePrecautionAgreement() }
        state.value = state.value.copy(precautionAgreementChecked = true)
        text("다음").assertIsEnabled().performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.next() }
        assertEquals(0, completed)
    }

    @Test
    fun `설문을 불러오는 중에는 재요청을 막고 실패에서만 재시도를 허용한다`() {
        state.value = EntryUiState(isRestored = true, step = EntryStep.CAREER, isOnboardingFormLoading = true)
        show()
        text("다시 불러오기").assertIsNotEnabled()
        state.value = state.value.copy(isOnboardingFormLoading = false, hasOnboardingFormError = true)
        text("다시 불러오기").assertIsEnabled().performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.retryOnboardingForm() }
        state.value = state.value.copy(hasOnboardingFormError = false)
        text("다시 불러오기").assertDoesNotExist()
        text("다음").assertIsNotEnabled()
    }

    @Test
    fun `분석 결과 확인과 실제 가입 완료 이벤트를 구분하고 최고 단계는 추천 활동으로 표시한다`() {
        state.value = EntryUiState(isRestored = true, step = EntryStep.PREFERENCE,
            onboardingAnalysisState = OnboardingAnalysisState.ANALYZING, onboardingLevel = OnboardingLevel.ROOKIE,
            onboardingAnalysisCopy = OnboardingAnalysisCopy(null, null, "추천 단계"))
        show()
        text("연습 유형 분석 중").assertExists()
        text("확인").assertDoesNotExist()
        state.value = state.value.copy(onboardingAnalysisState = OnboardingAnalysisState.RESULT)
        text("연습 유형 분석 완료!").assertExists()
        text("추천 연습 유형").assertExists()
        state.value = state.value.copy(onboardingLevel = OnboardingLevel.NAVIGATOR,
            onboardingAnalysisCopy = OnboardingAnalysisCopy("근거리", "주말마다", "추천 단계"))
        text("추천 활동").assertExists()
        text("확인").performClick()
        ui.waitForIdle()
        verify(exactly = 1) { vm.continueAfterOnboardingAnalysis() }
        ui.runOnIdle {
            assertEquals(0, completed)
            events.trySend(EntryEffect.CompleteEntry).getOrThrow()
        }
        ui.runOnIdle { assertEquals(1, completed) }
    }
}
