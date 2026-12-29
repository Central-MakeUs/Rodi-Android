package com.dororong.rodi.core.ui.terms

import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.view.descendants
import com.dororong.rodi.core.ui.theme.RodiTheme
import io.mockk.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TermsFailureRecoveryTest {
    @get:Rule val ui = createComposeRule()
    private val page = mutableStateOf("about:blank#terms")
    private lateinit var root: ViewGroup
    private fun show() {
        ui.setContent {
            root = LocalView.current.rootView as ViewGroup
            RodiTheme { TermsWebView(url = page.value) }
        }
    }
    private fun current() = ui.runOnIdle { root.descendants.filterIsInstance<WebView>().single() }
    private fun fail(web: WebView, main: Boolean) {
        ui.runOnIdle {
            val request = mockk<WebResourceRequest>()
            every { request.isForMainFrame } returns main
            every { request.url } returns Uri.parse(page.value)
            val issue = mockk<WebResourceError>()
            every { issue.description } returns "자료를 찾을 수 없습니다"
            every { issue.errorCode } returns -2
            shadowOf(web).webViewClient.onReceivedError(web, request, issue)
        }
    }

    @Test
    fun `부속 파일 실패는 재시도를 소모하지 않으며 본문 실패는 자동 재시도 한 번 뒤 수동 복구를 제공한다`() {
        show()
        val first = current()
        fail(first, false)
        assertEquals(0, shadowOf(first).reloadInvocations)
        fail(first, true)
        assertEquals(1, shadowOf(first).reloadInvocations)
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
        fail(first, true)
        ui.onNodeWithText("자료를 찾을 수 없습니다").assertIsDisplayed()
        assertTrue(shadowOf(first).wasDestroyCalled())
        ui.onNodeWithText("다시 시도").performClick()
        val second = current()
        assertNotSame(first, second)
        assertEquals(page.value, shadowOf(second).lastLoadedUrl)
        fail(second, true)
        assertEquals(1, shadowOf(second).reloadInvocations)
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
    }

    @Test
    fun `약관 주소가 바뀌면 이전 페이지를 폐기하고 새 주소에서 재시도를 별도로 계산한다`() {
        show()
        val first = current()
        fail(first, true)
        page.value = "about:blank#privacy"
        val second = current()
        assertTrue(shadowOf(first).wasDestroyCalled())
        assertEquals("about:blank#privacy", shadowOf(second).lastLoadedUrl)
        fail(second, true)
        assertEquals(1, shadowOf(second).reloadInvocations)
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
    }
}
