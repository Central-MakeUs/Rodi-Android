package com.dororong.rodi.feature.course.registration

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
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import com.dororong.rodi.core.domain.model.course.*
import com.dororong.rodi.feature.course.registration.content.CourseRegistrationFormContent

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class FormTextBoundaryTest {
    @get:Rule val ui = createComposeRule()
    private val form = CourseRegistrationForm(
        3, CourseRegistrationSections("기본", "분류", "연습", "주의", "소개"), 1, "한 개만",
        listOf(CoursePracticeCategory("park", "주차", 1, listOf(CoursePracticeType("side", "평행", 1)))),
        CourseInputSpec(false, maxLength = 4, placeholder = "주의사항"),
        CourseInputSpec(true, minLength = 10, maxLength = 15, placeholder = "코스설명"),
    )
    private val events = mutableListOf<CourseRegistrationIntent>()
    private fun show() {
        val caution = mutableStateOf("")
        val description = mutableStateOf("")
        ui.setContent { RodiTheme {
            CourseRegistrationFormContent(CourseRegistrationFormLoadState.Ready, form, emptyList(), null,
                "park", listOf("side"), caution.value, description.value, false, canSubmit = false, error = null,
                onIntent = {
                    events.add(it)
                    if (it is CourseRegistrationIntent.CautionChanged) caution.value = it.value
                    if (it is CourseRegistrationIntent.DescriptionChanged) description.value = it.value
                }, onBack = {}, modifier = Modifier.fillMaxSize())
        } }
    }
    private fun type(label: String, value: String) {
        ui.onNodeWithContentDescription(label).performScrollTo().performTextInput(value)
        ui.waitForIdle()
    }

    @Test
    fun `주의사항에 네 글자를 붙여넣으면 마지막 이모지의 서로게이트 쌍이 유지된다`() {
        show()
        type("주의", "공사중🚧")
        val value = events.filterIsInstance<CourseRegistrationIntent.CautionChanged>().single().value
        assertEquals("공사중🚧", value)
    }

    @Test
    fun `소개 제한을 넘긴 붙여넣기는 마지막 글자를 온전히 보존하고 뒤 문장만 자른다`() {
        show()
        val prefix = "12345678901234"
        type("소개", prefix + "🚗뒤")
        val value = events.filterIsInstance<CourseRegistrationIntent.DescriptionChanged>().single().value
        assertEquals(prefix + "🚗", value)
    }

    @Test
    fun `한글만 입력해도 두 항목은 서로 다른 길이 제한과 이벤트를 사용한다`() {
        show()
        type("주의", "공사중서행")
        type("소개", "가나다라마바사아자차카타파하끝더")
        assertEquals(listOf(CourseRegistrationIntent.CautionChanged("공사중서"),
            CourseRegistrationIntent.DescriptionChanged("가나다라마바사아자차카타파하끝")), events)
    }
}
