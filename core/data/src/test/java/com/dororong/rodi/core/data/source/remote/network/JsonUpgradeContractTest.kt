package com.dororong.rodi.core.data.source.remote.network

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.source.remote.model.member.NicknameAvailabilityResponse
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class JsonUpgradeContractTest {
    private val json = NetworkModule.provideJson()

    @Test
    fun `서버가 새 필드를 추가해도 닉네임 중복 거절과 사유를 유지한다`() {
        val payload = """
            {"isSuccess":true,"code":"OK","message":"ok","extra":true,
             "data":{"nickname":"테스트","available":false,"reason":"DUPLICATE","extra":[1,2]}}
        """.trimIndent()
        val reply = json.decodeFromString<ApiEnvelope<NicknameAvailabilityResponse>>(payload)
        assertEquals(NicknameAvailabilityResponse("테스트", false, "DUPLICATE"), reply.data)
    }

    @Test
    fun `가용 여부가 빠진 응답을 사용 가능으로 해석하지 않는다`() {
        val payload = """{"isSuccess":true,"code":"OK","message":"ok","data":{"nickname":"테스트"}}"""
        assertThrows(SerializationException::class.java) {
            json.decodeFromString<ApiEnvelope<NicknameAvailabilityResponse>>(payload)
        }
    }

    @Test
    fun `역직렬화기가 거절한 값은 원래 예외를 입력 본문 없이 전달한다`() {
        val rejected = IllegalArgumentException("invalid member")
        val decoder = object : DeserializationStrategy<String> {
            override val descriptor = String.serializer().descriptor
            override fun deserialize(decoder: Decoder): String {
                decoder.decodeString()
                throw rejected
            }
        }
        val failure = assertThrows(IllegalArgumentException::class.java) {
            json.decodeFromString(decoder, "\"synthetic-member\"")
        }
        assertSame(rejected, failure)
        assertEquals("invalid member", failure.message)
    }
}
