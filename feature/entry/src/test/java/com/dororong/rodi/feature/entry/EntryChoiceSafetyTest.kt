package com.dororong.rodi.feature.entry
import androidx.compose.ui.graphics.Color
import com.dororong.rodi.feature.entry.content.PreferenceContent
import com.dororong.rodi.feature.entry.components.CheckRow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import com.dororong.rodi.feature.entry.components.EntryScaffold
import com.dororong.rodi.feature.entry.content.CareerContent
import com.dororong.rodi.feature.entry.content.NicknameContent
import com.dororong.rodi.core.ui.components.button.RodiButton
import com.dororong.rodi.core.domain.model.onboarding.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class EntryChoiceSafetyTest {
    @get:Rule val ui = createComposeRule()
    private val events = mutableListOf<String>()
    private fun text(label: String) = ui.onNodeWithText(label)
    private fun back() = ui.onNodeWithContentDescription("뒤로")

    @Test
    fun `기간 선택을 바꾸면 후속 질문과 다음 단계가 함께 바뀌고 선택한 옵션 코드만 전달한다`() {
        val form = localOnboardingForm()
        var input by mutableStateOf(OnboardingProfile())
        ui.setContent { RodiTheme {
            val current = input
            CareerContent(form, current, current.drivingPeriod == DrivingPeriod.OVER_10_YEARS,
                { question, code -> events.add("$question-$code") }, { events.add("goal") },
                { events.add("back") }, { events.add("next-" + current.drivingPeriod) }, Modifier.fillMaxSize())
        } }
        text("다음").assertIsNotEnabled().performClick()
        text("1~2개월").performScrollTo().performClick()
        input = OnboardingProfile(drivingPeriod = DrivingPeriod.MONTHS_1_2)
        text("거의 없음").assertExists()
        text("다음").assertIsNotEnabled()
        text("10년 이상").performScrollTo().performClick()
        input = OnboardingProfile(drivingPeriod = DrivingPeriod.OVER_10_YEARS)
        text("거의 없음").assertDoesNotExist()
        text("다음").assertIsEnabled().performClick()
        back().performClick()
        ui.runOnIdle { assertEquals(listOf("drivingPeriod-MONTHS_1_2", "drivingPeriod-OVER_10_YEARS",
            "next-OVER_10_YEARS", "back"), events) }
    }

    @Test
    fun `처음 닉네임 화면에는 뒤로가기가 없고 복귀 시 바뀐 이름으로만 진행한다`() {
        var nickname by mutableStateOf("첫이름")
        ui.setContent { RodiTheme {
            val current = nickname
            NicknameContent(current, if (current == "첫이름") null else { { events.add("back") } },
                { events.add("next-$current") }, Modifier.fillMaxSize())
        } }
        back().assertDoesNotExist()
        text("‘첫이름’").assertExists()
        nickname = "다음이름"
        text("‘첫이름’").assertDoesNotExist()
        text("‘다음이름’").assertExists()
        back().performClick()
        text("다음").performClick()
        ui.runOnIdle { assertEquals(listOf("back", "next-다음이름"), events) }
    }

    @Test
    fun `하단 오류 복구 동작은 진행 버튼과 동시에 노출되지 않고 복구한 단계로만 이동한다`() {
        var error by mutableStateOf(true)
        ui.setContent { RodiTheme {
            if (error) {
                EntryScaffold(1, null, bottomBar = { RodiButton("재시도", { events.add("retry") }) }) { Text("불러오기 실패") }
            } else {
                EntryScaffold(2, { events.add("back") }, "진행", true, { events.add("next") },
                    Modifier.fillMaxSize(), bottomBar = null, showProgress = true) { Text("복구 완료") }
            }
        } }
        text("진행").assertDoesNotExist()
        text("재시도").performClick()
        error = false
        text("재시도").assertDoesNotExist()
        text("진행").performClick()
        ui.runOnIdle { assertEquals(listOf("retry", "next"), events) }
    }

    @Test
    fun `복구와 설문과 제출 단계를 오갈 때 사라진 버튼과 이전 단계 이벤트가 남지 않는다`() {
        var step by mutableStateOf(1)
        var pending by mutableStateOf(false)
        ui.setContent { RodiTheme {
            val index = step
            val label = if (index == 2) "계속" else "제출"
            val recovery: (@androidx.compose.runtime.Composable () -> Unit)? =
                if (index == 1) { { RodiButton("복원", { events.add("restore") }) } } else null
            EntryScaffold(index, if (index == 1) null else { { events.add("back-" + index) } },
                label, !pending, { events.add(label + index) },
                Modifier.padding(if (index == 1) 0.dp else 8.dp),
                bottomBar = recovery, showProgress = index != 1) { Text("단계 " + index) }
        } }
        text("복원").performClick()
        back().assertDoesNotExist()
        step = 2
        text("복원").assertDoesNotExist()
        text("계속").performClick()
        step = 3
        pending = true
        text("계속").assertDoesNotExist()
        text("제출").assertIsNotEnabled().performClick()
        pending = false
        back().performClick()
        step = 2
        text("단계 3").assertDoesNotExist()
        back().performClick()
        ui.runOnIdle { assertEquals(listOf("restore", "계속2", "back-3", "back-2"), events) }
    }


    @Test
    fun `동의 행이 교체돼도 상세 보기와 동의 전환을 구분하고 새 문구에 맞는 상태를 읽는다`() {
        var required by mutableStateOf(false)
        var agreed by mutableStateOf(false)
        ui.setContent { RodiTheme {
            val detail = required
            val title = if (detail) "이용 약관" else "전체 동의"
            CheckRow(agreed, title, { events.add("toggle-" + title) },
                Modifier.padding(if (detail) 8.dp else 12.dp),
                if (detail) Color.Black else Color.DarkGray, detail,
                if (detail) { { events.add("detail-" + title) } } else null)
        } }
        text("전체 동의").assertIsOff().performClick()
        agreed = true
        required = true
        text("전체 동의").assertDoesNotExist()
        ui.onNodeWithContentDescription("이용 약관 상세 보기").performClick()
        text("이용 약관").assertIsOn().performClick()
        ui.runOnIdle { assertEquals(listOf("toggle-전체 동의", "detail-이용 약관","toggle-이용 약관"), events) }
    }

    @Test
    fun `설문 설정이 필수로 바뀌면 건너뛰기가 사라지고 유효한 응답만 다음 단계로 전달한다`() {
        val last = localOnboardingForm().steps.last()
        var optional by mutableStateOf(true)
        var valid by mutableStateOf(false)
        ui.setContent { RodiTheme {
            val canSkip = optional
            val step = last.copy(skippable = canSkip)
            val form = OnboardingForm(listOf(step))
            val id = if (canSkip) "opt" else "required"
            PreferenceContent(form, OnboardingProfile(), valid,
                { _, value -> events.add(id + value) }, { events.add(id + it) },
                { events.add(id + "-back") }, { events.add(id + "-skip") },
                { events.add(id + "-next") }, Modifier.fillMaxSize())
        } }
        text("건너뛰기").performClick()
        optional = false
        text("건너뛰기").assertDoesNotExist()
        text("다음").assertIsNotEnabled().performClick()
        valid = true
        text("다음").assertIsEnabled().performClick()
        back().performClick()
        ui.runOnIdle { assertEquals(listOf("opt-skip","required-next","required-back"),events) }
    }

}
