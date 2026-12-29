package com.dororong.rodi.core.data.source.local.datastore

import com.dororong.rodi.core.data.source.local.security.*
import com.dororong.rodi.core.data.di.NetworkModule
import io.mockk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// 합성 문자열을 임의 참조 번호로 바꾸는 메모리 대역만 쓴다. 실제 키 저장소는 사용하지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class AuthStorageAtomicityTest {
    private val refs = mutableMapOf<EncryptedPayload, Pair<String, String>>()
    private val crypto = mockk<TokenEncryption>().also { mock ->
        every { mock.encrypt(any(), any()) } answers {
            val key = EncryptedPayload(1, "fixture", refs.size.toString())
            refs[key] = firstArg<String>() to secondArg<String>()
            key
        }
        every { mock.decrypt(any(), any()) } answers {
            val saved = refs.getValue(firstArg())
            assertEquals(saved.second, secondArg<String>())
            saved.first
        }
    }
    private fun store(json: Json = NetworkModule.provideJson()) =
        AuthTokenDataStore(RuntimeEnvironment.getApplication(), crypto, json)
    private val first = AuthTokens("fixture-a", "fixture-r", "fixture-provider", true)

    @Test
    fun `일부 필드 변환 실패는 기존 저장본과 최근 공급자를 덮어쓰지 않으며 프로세스 요청 소유권을 복원하지 않는다`() = runBlocking {
        val local = store()
        assertTrue(local.save(first))
        every { crypto.encrypt("fail", any()) } throws TokenEncryptionMissingKeyException()
        assertFalse(local.save(AuthTokens("new", "fail", "new-provider")))
        assertEquals(first.provider, local.readRecentProvider())
        val loaded = requireNotNull(store().read())
        assertNotEquals(first.sessionId, loaded.sessionId)
        assertEquals(first, loaded.copy(sessionId = first.sessionId))
        verify { crypto.encrypt(first.accessToken, "rodi:auth:access:v1") }
        verify { crypto.encrypt(first.refreshToken, "rodi:auth:refresh:v1") }
        verify { crypto.encrypt(first.provider, "rodi:auth:provider:v1") }
    }

    @Test
    fun `복원 불가 시 부분 로그인 상태를 남기지 않고 명시적 최근 공급자 변경을 허용한다`() = runBlocking {
        val local = store()
        assertTrue(local.save(first))
        every { crypto.decrypt(any(), "rodi:auth:refresh:v1") } throws TokenEncryptionMissingKeyException()
        assertNull(local.read())
        assertNull(store().read())
        verify(exactly = 1) { crypto.decrypt(any(), "rodi:auth:refresh:v1") }
        assertEquals(first.provider, local.readRecentProvider())
        assertTrue(local.clear("another"))
        assertEquals("another", store().readRecentProvider())
    }

    @Test
    fun `저장 형식에서 튜토리얼 기본값이 생략되어도 완료 여부를 잘못 복구하지 않는다`() = runBlocking {
        for (setting in listOf(false, true)) {
            val payload = first.copy(isCourseTutorialCompleted = setting)
            assertTrue(store(Json { encodeDefaults = false }).save(payload))
            val restored = requireNotNull(store().read())
            assertEquals(payload, restored.copy(sessionId = payload.sessionId))
            assertTrue(store(Json { encodeDefaults = true }).save(payload))
            assertEquals(setting, store().read()?.isCourseTutorialCompleted)
        }
    }
}
