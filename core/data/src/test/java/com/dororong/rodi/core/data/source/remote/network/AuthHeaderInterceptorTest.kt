package com.dororong.rodi.core.data.source.remote.network

import com.dororong.rodi.core.data.source.local.security.AuthTokenStore
import com.dororong.rodi.core.data.source.local.security.AuthTokens
import java.io.IOException
import io.mockk.coEvery
import io.mockk.mockk
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class AuthHeaderInterceptorTest {
    private val tokenStore = mockk<AuthTokenStore>()

    @Test
    fun `access 토큰을 Bearer 헤더로 붙인다`() {
        val tokens = AuthTokens("access", "refresh", "kakao")
        coEvery { tokenStore.getTokens() } returns tokens
        val chain = RecordingChain()

        AuthHeaderInterceptor(tokenStore).intercept(chain)

        assertEquals("Bearer access", chain.sent?.header("Authorization"))
        assertEquals(tokens.sessionId, chain.sent?.tag(AuthRequestSession::class.java)?.id)
    }

    @Test
    fun `세션이 없으면 인증 헤더 없이 보낸다`() {
        coEvery { tokenStore.getTokens() } returns null
        val chain = RecordingChain()

        AuthHeaderInterceptor(tokenStore).intercept(chain)

        assertNull(chain.sent?.header("Authorization"))
        assertNull(chain.sent?.tag(AuthRequestSession::class.java))
    }

    @Test
    fun `호출자가 이미 넣은 인증 헤더는 유지한다`() {
        coEvery { tokenStore.getTokens() } returns AuthTokens("access", "refresh", "kakao")
        val chain = RecordingChain(
            request = Request.Builder().url(URL).header("Authorization", "KakaoAK key").build(),
        )

        AuthHeaderInterceptor(tokenStore).intercept(chain)

        assertEquals("KakaoAK key", chain.sent?.header("Authorization"))
        assertNull(chain.sent?.tag(AuthRequestSession::class.java))
    }

    @Test
    fun `이전 세션 소유 요청은 다음 계정 인증으로 보내지 않는다`() {
        coEvery { tokenStore.getTokens() } returns AuthTokens("synthetic-B", "refresh-B", "kakao", sessionId = "B")
        val chain = RecordingChain(
            request = Request.Builder().url(URL).tag(AuthRequestSession::class.java, AuthRequestSession("A")).build(),
        )
        assertThrows(IOException::class.java) { AuthHeaderInterceptor(tokenStore).intercept(chain) }
        assertNull(chain.sent)
    }

    @Test
    fun `소유 세션이 일치하면 새로 회전된 토큰도 정상으로 사용한다`() {
        coEvery { tokenStore.getTokens() } returns AuthTokens("synthetic-A-rotated", "refresh-A", "kakao", sessionId = "A")
        val chain = RecordingChain(
            request = Request.Builder().url(URL).tag(AuthRequestSession::class.java, AuthRequestSession("A")).build(),
        )
        AuthHeaderInterceptor(tokenStore).intercept(chain)
        assertEquals("Bearer synthetic-A-rotated", chain.sent?.header("Authorization"))
        assertEquals("A", chain.sent?.tag(AuthRequestSession::class.java)?.id)
    }

    private class RecordingChain(
        private val request: Request = Request.Builder().url(URL).build(),
    ) : Interceptor.Chain by mockk(relaxed = true) {
        var sent: Request? = null

        override fun request(): Request = request

        override fun proceed(request: Request): Response {
            sent = request
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("".toResponseBody())
                .build()
        }
    }

    private companion object {
        const val URL = "https://api.stillstar.store/api/v1/members/me"
    }
}
