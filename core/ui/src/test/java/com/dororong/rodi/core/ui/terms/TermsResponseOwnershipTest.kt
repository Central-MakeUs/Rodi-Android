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
class TermsResponseOwnershipTest {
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
    fun `다시 불러올 때 이전 오류를 무시하고 본문 HTTP 실패만 수동 복구를 요구한다`() {
        show()
        val first = current()
        val previous = shadowOf(first).webViewClient
        fun error(client: android.webkit.WebViewClient, main: Boolean, code: Int) {
            ui.runOnIdle {
                val request = mockk<WebResourceRequest>()
                every { request.isForMainFrame } returns main
                every { request.url } returns Uri.parse(page.value)
                val response = mockk<android.webkit.WebResourceResponse>()
                every { response.statusCode } returns code
                client.onReceivedHttpError(first, request, response)
            }
        }
        ui.runOnIdle { previous.onPageStarted(first, page.value, null) }
        fail(first, true)
        val retry = shadowOf(first).webViewClient
        assertNotSame(previous, retry)
        assertEquals(1, shadowOf(first).reloadInvocations)
        ui.runOnIdle {
            retry.onPageStarted(first, page.value, null)
            previous.onPageFinished(first, page.value)
            val oldRequest = mockk<WebResourceRequest>()
            every { oldRequest.isForMainFrame } returns true
            every { oldRequest.url } returns Uri.parse(page.value)
            val oldError = mockk<WebResourceError>()
            every { oldError.description } returns "이전 요청 실패"
            every { oldError.errorCode } returns -2
            previous.onReceivedError(first, oldRequest, oldError)
        }
        error(previous, true, 500)
        error(retry, false, 404)
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
        assertSame(first, current())
        error(retry, true, 500)
        ui.onNodeWithText("잠시 후 다시 시도해 주세요.").assertIsDisplayed()
        ui.onNodeWithText("약관 페이지를 불러오지 못했어요.").assertIsDisplayed()
        assertTrue(shadowOf(first).wasDestroyCalled())
        ui.onNodeWithText("다시 시도").performClick()
        val manual = current()
        assertNotSame(first, manual)
        assertEquals(page.value, shadowOf(manual).lastLoadedUrl)
        ui.runOnIdle {
            val client = shadowOf(manual).webViewClient
            client.onPageStarted(manual, page.value, null)
            client.onPageFinished(manual, page.value)
        }
        ui.onNodeWithText("다시 시도").assertDoesNotExist()
        assertEquals(0, shadowOf(manual).reloadInvocations)
    }

    @Test
    fun `리디렉션 전 주소의 완료는 로딩을 끝내지 않고 자동 재시도와 수동 재시도가 분리된다`() {
        val start = TermsPageLoad().started(0, "first").started(0, "second")
        assertTrue(start.finished(0, "first").isLoading)
        assertFalse(start.finished(0, "second").isLoading)
        assertSame(start, start.httpError(0, false))
        assertSame(start, start.transportError(0, false, "ignored"))
        val retry = start.transportError(0, true, "offline")
        assertTrue(retry.isLoading)
        assertSame(retry, retry.started(0, "old"))
        assertSame(retry, retry.finished(0, "old"))
        assertSame(retry, retry.httpError(0, true))
        assertSame(retry, retry.transportError(0, true, "old"))
        val failed = retry.transportError(1, true, "offline")
        assertFalse(failed.isLoading)
        assertEquals("offline", failed.error)
        assertSame(failed, failed.finished(1, "second"))
        assertSame(failed, failed.started(1, "late"))
        assertSame(failed, failed.httpError(1, true))
        assertSame(failed, failed.transportError(1, true, "other"))
        val manual = failed.retry()
        assertNull(manual.error)
        assertTrue(manual.isLoading)
        assertFalse(manual.automaticallyRetried)
        assertTrue(manual.transportError(2, true, "new").automaticallyRetried)
    }

}
