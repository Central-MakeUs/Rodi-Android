package com.dororong.rodi.core.data.source.local.security

import android.content.Context
import com.dororong.rodi.core.data.source.local.datastore.AuthTokenDataStore
import com.dororong.rodi.core.data.source.local.datastore.CourseDraftDataStore
import com.dororong.rodi.core.data.source.local.datastore.CourseSearchHistoryDataStore
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.IOException

class SessionWriteIsolationTest {
    private val context = mockk<Context> { every { deleteSharedPreferences(any()) } returns true }
    private val fake = AuthTokens("synthetic", "fixture", "provider")
    private val disk = mockk<AuthTokenDataStore> { coEvery { read() } returns fake }
    private val store = AuthTokenStore(context, disk)

    @Test
    fun `다른 세션과 갱신 전 요청은 영구 저장에 접근하지 않고 저장 실패 시에는 세션을 재사용하지 않는다`() = runTest {
        coEvery { disk.save(any()) } returns false
        coEvery { disk.clear(fake.provider) } returns true
        for (stale in listOf(fake.copy(sessionId = "old"), fake.copy(refreshToken = "old"))) {
            assertEquals(AuthTokenMutationResult.STALE, store.rotate(stale, "new", "new-r", true))
        }
        coVerify(exactly = 0) { disk.save(any()) }
        assertEquals(fake, store.getTokens())
        assertEquals(AuthTokenMutationResult.FAILED, store.rotate(fake, "new", "new-r", false))
        coVerify(exactly = 1) { disk.clear(fake.provider) }
        assertNull(store.getTokens())
        assertFalse(store.markCourseTutorialCompleted(fake.sessionId))
    }

    @Test
    fun `튜토리얼 완료는 같은 로그인에서 저장이 끝난 다음에만 캐시에 반영한다`() = runTest {
        val next = fake.copy(isCourseTutorialCompleted = true)
        coEvery { disk.save(next) } returnsMany listOf(false, true)
        assertFalse(store.markCourseTutorialCompleted("old"))
        coVerify(exactly = 0) { disk.save(any()) }
        assertFalse(store.markCourseTutorialCompleted(fake.sessionId))
        assertEquals(fake, store.getTokens())
        assertTrue(store.markCourseTutorialCompleted(fake.sessionId))
        assertEquals(next, store.getTokens())
        coEvery { disk.clear(fake.provider) } returns false
        assertEquals(AuthTokenMutationResult.FAILED, store.clearSession(fake.sessionId))
        assertNull(store.getTokens())
        assertEquals(AuthTokenMutationResult.STALE, store.clearSession(fake.sessionId))
        coVerify(exactly = 1) { disk.read() }
    }

    @Test
    fun `초안 정리 실패에도 검색 이력 정리를 시도하고 양쪽의 취소를 일반 오류보다 먼저 전달한다`() = runTest {
        mockkObject(CourseDraftDataStore.Companion, CourseSearchHistoryDataStore.Companion)
        try {
            val cancelled = CancellationException("취소")
            val io = IOException("쓰기 실패")
            for ((draft, history) in listOf(null to null, io to null, null to io, cancelled to io, io to cancelled)) {
                coEvery { CourseDraftDataStore.clearForContext(context) } coAnswers { if (draft != null) throw draft }
                coEvery { CourseSearchHistoryDataStore.clearForContext(context) } coAnswers { if (history != null) throw history }
                val error = runCatching { store.clearCourseRegistrationData() }.exceptionOrNull()
                if (draft is CancellationException || history is CancellationException) assertTrue(error is CancellationException)
                else if (draft != null || history != null) assertTrue(error is IOException)
                else assertNull(error)
            }
            coVerify(exactly = 5) { CourseDraftDataStore.clearForContext(context) }
            coVerify(exactly = 5) { CourseSearchHistoryDataStore.clearForContext(context) }
        } finally {
            unmockkObject(CourseDraftDataStore.Companion, CourseSearchHistoryDataStore.Companion)
        }
    }
}
