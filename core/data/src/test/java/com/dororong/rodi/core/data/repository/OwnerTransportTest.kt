package com.dororong.rodi.core.data.repository

import com.dororong.rodi.core.data.cache.PracticeRecordPresenceCache
import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.source.local.security.AuthTokenStore
import com.dororong.rodi.core.data.source.local.security.AuthTokens
import com.dororong.rodi.core.data.source.remote.network.AuthHeaderInterceptor
import com.dororong.rodi.core.data.source.remote.network.AuthRequestSession
import com.dororong.rodi.core.domain.model.auth.AuthException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OwnerTransportTest {
    private val owner = AuthTokens("original", "synthetic", "kakao", sessionId = "owner-A")
    private val other = AuthTokens("other", "synthetic", "kakao", sessionId = "owner-B")

    private fun exercise(hard: Boolean, next: AuthTokens?) = runBlocking {
        val store = mockk<AuthTokenStore>()
        val sessions = mockk<AuthSessionCoordinator>()
        val terminal = CopyOnWriteArrayList<Request>()
        coEvery { store.getTokens() } returns owner
        coEvery { sessions.signOut(any()) } returns true
        val client = NetworkModule.provideAuthenticatedOkHttpClient(
            OkHttpClient.Builder().addInterceptor { chain ->
                coEvery { store.getTokens() } returns next
                chain.proceed(chain.request())
            }.build(),
            AuthHeaderInterceptor(store),
            mockk(),
        ).newBuilder().addInterceptor { chain ->
            terminal.add(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("synthetic")
                .body("""{"isSuccess":true,"code":"OK","message":"ok","data":{}}""".toResponseBody())
                .build()
        }.dns(object : okhttp3.Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> = throw AssertionError("unexpected DNS")
        }).build()
        val json = NetworkModule.provideJson()
        val retrofit = NetworkModule.provideAuthenticatedRetrofit(client, json, "https://fixture.invalid/")
        val repository = MemberRepositoryImpl(
            NetworkModule.provideMemberApi(retrofit), store, json, PracticeRecordPresenceCache(), sessions,
        )
        val result = runCatching {
            if (hard) check(repository.hardDelete().localCleanupSucceeded) else repository.withdraw()
        }
        if (next?.sessionId == owner.sessionId) {
            result.getOrThrow()
            val sent = terminal.single()
            assertEquals("DELETE", sent.method)
            assertEquals(if (hard) "/members/me/hard" else "/members/me", sent.url.encodedPath)
            assertEquals("Bearer " + next.accessToken, sent.header("Authorization"))
            assertEquals(owner.sessionId, sent.tag(AuthRequestSession::class.java)?.id)
            assertTrue(sent.headers.none { it.second.contains(owner.sessionId) })
            coVerify(exactly = 1) { sessions.signOut(owner) }
        } else {
            assertEquals(0, terminal.size)
            assertTrue(result.exceptionOrNull() is AuthException.Unknown)
            coVerify(exactly = 0) { sessions.signOut(any()) }
        }
    }

    @Test fun `탈퇴 도중 계정이 바뀌면 전송과 정리를 모두 멈춘다`() = exercise(false, other)
    @Test fun `즉시 삭제 도중 계정이 바뀌면 전송과 정리를 모두 멈춘다`() = exercise(true, other)
    @Test fun `즉시 삭제 직전 로그아웃되어도 인증 없는 요청을 보내지 않는다`() = exercise(true, null)
    @Test fun `같은 세션의 토큰 갱신은 두 경로 모두 올바른 소유자로 처리한다`() {
        val rotated = owner.copy(accessToken = "rotated")
        exercise(false, rotated)
        exercise(true, rotated)
    }
}
