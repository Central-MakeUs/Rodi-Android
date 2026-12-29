package com.dororong.rodi.core.data.source.remote.network

import com.dororong.rodi.core.data.BuildConfig
import com.dororong.rodi.core.data.di.NetworkModule
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CancellationException

class HttpStatusInterceptorTest {
    private val messages = mutableListOf<String>()
    private val request = Request.Builder()
        .url("https://example.invalid/path_marker?query=search_marker&x=x_marker&y=y_marker")
        .header("Authorization", "auth_marker")
        .header("Cookie", "cookie_marker")
        .build()

    private fun client(terminal: Interceptor) = OkHttpClient.Builder()
        .addInterceptor(HttpStatusInterceptor(HttpLoggingInterceptor.Logger { messages.add(it) }))
        .addInterceptor(terminal)
        .build()

    private fun response(input: Request) = Response.Builder()
        .request(input)
        .protocol(Protocol.HTTP_1_1)
        .code(403)
        .message("message_marker")
        .header("Set-Cookie", "response_cookie_marker")
        .body("body_marker".toResponseBody())
        .build()

    @Test
    fun `거절 응답에서 메서드와 상태 범주만 기록하고 요청과 응답을 그대로 전달한다`() {
        val original = response(request)
        val client = client {
            assertSame(request, it.request())
            original
        }
        client.newCall(request).execute().use {
            assertSame(original, it)
            assertEquals("body_marker", it.body!!.string())
        }
        assertEquals(listOf("HTTP GET 4xx"), messages)
    }

    @Test
    fun `입출력 오류는 메시지를 기록하지 않고 같은 예외를 다시 던진다`() {
        val failure = IOException("exception_marker")
        val client = client { throw failure }
        assertSame(failure, assertThrows(IOException::class.java) { client.newCall(request).execute() })
        assertEquals(listOf("HTTP GET IO_FAILURE"), messages)
    }

    @Test
    fun `취소 예외를 오류로 기록하지 않고 그대로 전달한다`() {
        val cancelled = CancellationException("cancel_marker")
        val client = client { throw cancelled }
        assertSame(cancelled, assertThrows(CancellationException::class.java) { client.newCall(request).execute() })
        assertEquals(emptyList<String>(), messages)
    }

    @Test
    fun `허용 목록에 없는 메서드는 OTHER로만 표시한다`() {
        val custom = request.newBuilder().method("METHOD_MARKER", null).build()
        client { response(it.request()) }.newCall(custom).execute().close()
        assertEquals(listOf("HTTP OTHER 4xx"), messages)
    }

    @Test
    fun `기본 클라이언트는 디버그에서만 상태 로거를 쓰고 원문 로거는 연결하지 않는다`() {
        val interceptors = NetworkModule.provideOkHttpClient().interceptors
        assertEquals(if (BuildConfig.DEBUG) 1 else 0, interceptors.count { it is HttpStatusInterceptor })
        assertEquals(0, interceptors.count { it is HttpLoggingInterceptor })
    }
}
