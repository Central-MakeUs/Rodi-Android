package com.dororong.rodi.core.data.repository

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.cache.PracticeRecordPresenceCache
import com.dororong.rodi.core.data.source.local.security.*
import com.dororong.rodi.core.data.source.remote.api.MemberApi
import com.dororong.rodi.core.data.source.remote.model.member.*
import com.dororong.rodi.core.data.source.remote.network.ApiEnvelope
import com.dororong.rodi.core.domain.model.auth.AuthException
import com.dororong.rodi.core.domain.model.member.NicknameRejectedException
import io.mockk.*
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class MemberPrivacyBoundaryTest {
    private val api = mockk<MemberApi>()
    private val store = mockk<AuthTokenStore> {
        coEvery { getTokens() } returns AuthTokens("fixture","local","mock")
    }
    private val repository = MemberRepositoryImpl(api, store, NetworkModule.provideJson(), PracticeRecordPresenceCache(), mockk())

    @Test
    fun `운전 목표 마지막 글자가 이모지여도 전송하고 한 글자 더 길면 요청 전 거부한다`() = runBlocking {
        val text = "가".repeat(29) + "🚗"
        coEvery { api.updateMe(any()) } returns ApiEnvelope(true,"COMMON_200","ok")
        repository.updateDrivingGoal(text)
        val error = runCatching { repository.updateDrivingGoal(text + "나") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        coVerify(exactly = 1) { api.updateMe(MemberUpdateRequest(text)) }
        coVerify(exactly = 1) { api.updateMe(any()) }
    }

    @Test
    fun `후기와 차단 목록은 각 커서와 계정 식별자를 지키고 로그아웃 뒤에는 보내지 않는다`() = runBlocking {
        val stamp = "2026-08-11T00:00:00Z"
        coEvery { api.getMyReviews(13, "reviews") } returns ApiEnvelope(true, "COMMON_200", "ok",
            CursorPageMyReviewItemResponse(listOf(MyReviewItemResponse(42, 77, "길", null, false, true, true, stamp)),
                true, "next", 28L))
        coEvery { api.getBlockedMembers(7, "blocked") } returns ApiEnvelope(true, "COMMON_200", "ok",
            CursorPageBlockedMemberItemResponse(listOf(BlockedMemberItemResponse(43, null, stamp)), false, null, 1L))
        val reviews = repository.getMyReviews("reviews", 13)
        val blocks = repository.getBlockedMembers("blocked", 7)
        assertEquals(42L, reviews.items.single().reviewId)
        assertEquals(77L, reviews.items.single().placeId)
        assertTrue(reviews.items.single().isHidden && !reviews.items.single().isEditable)
        assertEquals("next", reviews.nextCursor)
        assertTrue(reviews.hasNext)
        assertEquals(43L, blocks.items.single().memberId)
        assertNull(blocks.items.single().nickname)
        assertFalse(blocks.hasNext)
        assertEquals(reviews.items.single().createdAt, blocks.items.single().blockedAt)
        coEvery { store.getTokens() } returns null
        assertTrue(runCatching { repository.getMyReviews(null, 13) }.exceptionOrNull() is AuthException.NotAuthenticated)
        assertTrue(runCatching { repository.getBlockedMembers(null, 7) }.exceptionOrNull() is AuthException.NotAuthenticated)
        coVerify(exactly = 1) { api.getMyReviews(any(), any()) }
        coVerify(exactly = 1) { api.getBlockedMembers(any(), any()) }
    }

    @Test
    fun `닉네임 변경 시 일반 오류나 잘못된 응답은 변경 성공이나 재변경 제한으로 표시하지 않는다`() = runBlocking {
        for ((status, payload) in listOf(400 to "bad json", 409 to """{"code":"UNKNOWN","message":"retry","isSuccess":false}""",
            503 to """{"code":"UNKNOWN"}""")) {
            coEvery { api.updateNickname(any()) } throws HttpException(Response.error<Any>(status, payload.toResponseBody()))
            val error = runCatching { repository.updateNickname("가나다") }.exceptionOrNull()
            assertFalse(error is NicknameRejectedException)
            assertTrue(error is AuthException)
        }
        coEvery { api.updateNickname(any()) } returns ApiEnvelope(false, "AUTH_401","expired")
        assertTrue(runCatching { repository.updateNickname("라") }.exceptionOrNull() is AuthException.NotAuthenticated)
        coEvery { api.updateNickname(any()) } returns ApiEnvelope(true, "COMMON_200","")
        assertTrue(runCatching { repository.updateNickname("마") }.exceptionOrNull() is AuthException.Unknown)
    }
}
