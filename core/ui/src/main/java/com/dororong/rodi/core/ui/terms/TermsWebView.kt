package com.dororong.rodi.core.ui.terms

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.dororong.rodi.core.ui.theme.RodiTheme

@Composable
fun TermsWebView(
    url: String,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    var load by remember(url) { mutableStateOf(TermsPageLoad()) }

    DisposableEffect(view) {
        val activity = view.context.findActivity()
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousLightStatusBars = controller?.isAppearanceLightStatusBars
        val previousLightNavigationBars = controller?.isAppearanceLightNavigationBars

        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false

        onDispose {
            if (previousLightStatusBars != null) {
                controller.isAppearanceLightStatusBars = previousLightStatusBars
            }
            if (previousLightNavigationBars != null) {
                controller.isAppearanceLightNavigationBars = previousLightNavigationBars
            }
        }
    }

    if (load.error != null) {
        TermsWebViewError(
            message = load.error.orEmpty(),
            onRetry = {
                load = load.retry()
            },
            modifier = modifier,
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ComposeColor.Black),
    ) {
        key(url) {
            var webView by remember { mutableStateOf<WebView?>(null) }

            DisposableEffect(Unit) {
                onDispose {
                    webView?.apply {
                        stopLoading()
                        webViewClient = WebViewClient()
                        destroy()
                    }
                    webView = null
                }
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                factory = { context ->
                    WebView(context).apply {
                        webView = this
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true

                            loadWithOverviewMode = true
                            useWideViewPort = true

                            javaScriptCanOpenWindowsAutomatically = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                            userAgentString = WebSettings.getDefaultUserAgent(context)
                        }

                        CookieManager.getInstance().setAcceptCookie(true)

                        fun clientFor(attempt: Int): WebViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                load = load.started(attempt, url)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                load = load.finished(attempt, url)
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?,
                            ) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                load = load.httpError(attempt, request?.isForMainFrame == true)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (view == null || view !== webView || attempt != load.attempt) return
                                val next = load.transportError(
                                    attempt,
                                    request?.isForMainFrame == true,
                                    error?.description?.toString() ?: "네트워크 연결을 확인한 뒤 다시 시도해 주세요.",
                                )
                                load = next
                                if (next.attempt != attempt) {
                                    // 한 번만 다시 요청하고 이전 콜백은 다음 시도의 상태를 바꾸지 못하게 한다.
                                    view.webViewClient = clientFor(next.attempt)
                                    view.reload()
                                }
                            }
                        }

                        webViewClient = clientFor(load.attempt)
                        loadUrl(url)
                    }
                },
                update = { view ->
                    webView = view
                },
            )
        }
        if (load.isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = RodiTheme.colors.white,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun TermsWebViewError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "약관 페이지를 불러오지 못했어요.",
            style = RodiTheme.typography.headline1,
            color = RodiTheme.colors.black,
        )
        Text(
            text = message,
            style = RodiTheme.typography.body3Medium,
            color = RodiTheme.colors.gray700,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
        )
        Button(onClick = onRetry) {
            Text("다시 시도")
        }
    }
}

// TermsWebView 본체는 WebView라 프리뷰가 렌더되지 않는다. 에러 화면만 확인한다.
@Preview(name = "약관 로드 실패", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun TermsWebViewErrorPreview() {
    RodiTheme {
        TermsWebViewError(
            message = "net::ERR_INTERNET_DISCONNECTED",
            onRetry = {},
        )
    }
}

@Preview(name = "약관 로드 실패 - 긴 메시지", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun TermsWebViewErrorLongMessagePreview() {
    RodiTheme {
        TermsWebViewError(
            message = "약관 페이지를 불러오지 못했어요. 네트워크 상태를 확인한 뒤 다시 시도해주세요.",
            onRetry = {},
        )
    }
}
