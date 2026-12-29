package com.dororong.rodi.feature.auth

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kakao.sdk.auth.model.OAuthToken
import com.kakao.sdk.common.model.ClientError
import com.kakao.sdk.common.model.ClientErrorCause
import com.kakao.sdk.user.UserApiClient
import io.mockk.*
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class LoginSdkContractTest {
    private val context = mockk<Context>()
    private val api = mockk<UserApiClient>()
    private val synthetic = mockk<OAuthToken> { every { accessToken } returns "fixture" }
    private val cancelled = mockk<ClientError> { every { reason } returns ClientErrorCause.Cancelled }
    private val failure = "로그인에 실패했습니다. 잠시 후 다시 시도해주세요."
    private val cancel = "로그인이 취소되었습니다."

    private fun simulate(installed: Boolean, talk: Pair<OAuthToken?, Throwable?>?, account: Pair<OAuthToken?, Throwable?>?,
                         expected: String) {
        val calls = mutableListOf<String>()
        val results = mutableListOf<String>()
        mockkObject(UserApiClient.Companion)
        try {
            every { UserApiClient.instance } returns api
            every { api.isKakaoTalkLoginAvailable(context) } returns installed
            every { api.loginWithKakaoTalk(context, callback = any()) } answers {
                calls.add("talk")
                val result = requireNotNull(talk)
                lastArg<(OAuthToken?, Throwable?) -> Unit>().invoke(result.first, result.second)
            }
            every { api.loginWithKakaoAccount(context, callback = any()) } answers {
                calls.add("account")
                val result = requireNotNull(account)
                lastArg<(OAuthToken?, Throwable?) -> Unit>().invoke(result.first, result.second)
            }
            KakaoLoginManager(context).login({ results.add(it) }, { results.add(it) })
            assertEquals(listOfNotNull(talk?.let { "talk" }, account?.let { "account" }), calls)
            assertEquals(listOf(expected), results)
        } finally {
            unmockkObject(UserApiClient.Companion)
        }
    }

    @Test
    fun `톡에서 사용자가 취소하거나 결과가 없으면 계정 로그인을 자동으로 열지 않는다`() {
        simulate(true, null to cancelled, null, cancel)
        simulate(true, null to null, null, failure)
        simulate(true, synthetic to null, null, "fixture")
    }

    @Test
    fun `톡 오류에만 계정 로그인으로 한 번 전환하고 최종 결과 하나만 전달한다`() {
        val error = null to IllegalStateException()
        simulate(true, error, synthetic to null, "fixture")
        simulate(true, error, null to cancelled, cancel)
        simulate(true, error, error, failure)
    }

    @Test
    fun `톡이 없으면 계정 경로만 사용하고 토큰 누락을 성공으로 처리하지 않는다`() {
        simulate(false, null, synthetic to null, "fixture")
        simulate(false, null, null to null, failure)
        simulate(false, null, null to cancelled, cancel)
        simulate(false, null, null to IllegalArgumentException(), failure)
    }
}
