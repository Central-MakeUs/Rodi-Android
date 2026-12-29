package com.dororong.rodi.core.data.source.remote.model

import com.dororong.rodi.core.data.di.NetworkModule
import com.dororong.rodi.core.data.source.remote.model.auth.AuthTokenResponse
import com.dororong.rodi.core.data.source.remote.model.auth.LogoutRequest
import com.dororong.rodi.core.data.source.remote.model.auth.OAuthLoginRequest
import com.dororong.rodi.core.data.source.remote.model.auth.SocialLoginRequest
import com.dororong.rodi.core.data.source.remote.model.auth.SocialLoginResponse
import com.dororong.rodi.core.data.source.remote.model.auth.TokenRefreshRequest
import com.dororong.rodi.core.data.source.remote.model.auth.TokenRefreshResponse
import com.dororong.rodi.core.data.source.remote.model.course.CourseInputSpecResponse
import com.dororong.rodi.core.data.source.remote.model.course.CoursePageResponse
import com.dororong.rodi.core.data.source.remote.model.course.CourseRegisterRequest
import com.dororong.rodi.core.data.source.remote.model.course.CourseRegisterResponse
import com.dororong.rodi.core.data.source.remote.model.course.CourseRegistrationFormResponse
import com.dororong.rodi.core.data.source.remote.model.course.CourseRegistrationInputsResponse
import com.dororong.rodi.core.data.source.remote.model.course.CourseRegistrationSectionsResponse
import com.dororong.rodi.core.data.source.remote.model.course.CourseReportRequest
import com.dororong.rodi.core.data.source.remote.model.course.CourseWaypointRequest
import com.dororong.rodi.core.data.source.remote.model.course.MyCourseItemResponse
import com.dororong.rodi.core.data.source.remote.model.course.PracticeTypeCategoryResponse
import com.dororong.rodi.core.data.source.remote.model.course.PracticeTypeFormResponse
import com.dororong.rodi.core.data.source.remote.model.course.PracticeTypeItemResponse
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoAddressDocument
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoAddressSearchResponse
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoCoordinateAddressDocument
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoCoordinateAddressResponse
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoJibunAddress
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoKeywordDocument
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoKeywordSearchResponse
import com.dororong.rodi.core.data.source.remote.model.kakao.KakaoRoadAddress
import com.dororong.rodi.core.data.source.remote.model.member.BlockedMemberItemResponse
import com.dororong.rodi.core.data.source.remote.model.member.CourseTutorialCompletionResponse
import com.dororong.rodi.core.data.source.remote.model.member.CursorPageBlockedMemberItemResponse
import com.dororong.rodi.core.data.source.remote.model.member.CursorPageMyReviewItemResponse
import com.dororong.rodi.core.data.source.remote.model.member.CursorPagePracticeItemResponse
import com.dororong.rodi.core.data.source.remote.model.member.LevelProgressResponse
import com.dororong.rodi.core.data.source.remote.model.member.MemberUpdateRequest
import com.dororong.rodi.core.data.source.remote.model.member.MemberUpdateResponse
import com.dororong.rodi.core.data.source.remote.model.member.MyPageResponse
import com.dororong.rodi.core.data.source.remote.model.member.MyReviewItemResponse
import com.dororong.rodi.core.data.source.remote.model.member.NicknameAvailabilityResponse
import com.dororong.rodi.core.data.source.remote.model.member.NicknameUpdateRequest
import com.dororong.rodi.core.data.source.remote.model.member.PracticeItemResponse
import com.dororong.rodi.core.data.source.remote.model.member.SortTagsRequest
import com.dororong.rodi.core.data.source.remote.model.onboarding.OnboardingFormResponse
import com.dororong.rodi.core.data.source.remote.model.onboarding.OnboardingFormStepResponse
import com.dororong.rodi.core.data.source.remote.model.onboarding.OnboardingOptionResponse
import com.dororong.rodi.core.data.source.remote.model.onboarding.OnboardingQuestionResponse
import com.dororong.rodi.core.data.source.remote.model.onboarding.OnboardingRequest
import com.dororong.rodi.core.data.source.remote.model.onboarding.OnboardingShowWhenResponse
import com.dororong.rodi.core.data.source.remote.model.place.CourseDetailResponse
import com.dororong.rodi.core.data.source.remote.model.place.CursorPagePlaceResponse
import com.dororong.rodi.core.data.source.remote.model.place.CursorPagePlaceSuggestionResponse
import com.dororong.rodi.core.data.source.remote.model.place.FeeInfoResponse
import com.dororong.rodi.core.data.source.remote.model.place.OperatingHoursResponse
import com.dororong.rodi.core.data.source.remote.model.place.ParkingDetailResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceBoundsResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceClusterLevelResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceCoordinateResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceDetailResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceListItemResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceMarkerClusterResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceMarkerClustersResponse
import com.dororong.rodi.core.data.source.remote.model.place.PlaceSuggestionResponse
import com.dororong.rodi.core.data.source.remote.model.place.RelatedSearchResponse
import com.dororong.rodi.core.data.source.remote.model.place.WaypointResponse
import com.dororong.rodi.core.data.source.remote.model.practice.FormOptionResponse
import com.dororong.rodi.core.data.source.remote.model.practice.FormResponse
import com.dororong.rodi.core.data.source.remote.model.practice.PracticeRegisterResponse
import com.dororong.rodi.core.data.source.remote.model.practice.PracticeSkipReasonRequest
import com.dororong.rodi.core.data.source.remote.model.practice.PracticeVisitRequest
import com.dororong.rodi.core.data.source.remote.model.practice.PracticeVisitResponse
import com.dororong.rodi.core.data.source.remote.model.review.CursorPageReviewResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReportFormOptionResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReportFormResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReportRequest
import com.dororong.rodi.core.data.source.remote.model.review.ReviewCreatedResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewDetailResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewFormOptionResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewFormQuestionResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewFormResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewFormStepResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewRequest
import com.dororong.rodi.core.data.source.remote.model.review.ReviewResponse
import com.dororong.rodi.core.data.source.remote.model.review.ReviewSummaryResponse
import com.dororong.rodi.core.data.source.remote.model.search.RecentSearchRegisterRequest
import com.dororong.rodi.core.data.source.remote.model.search.RecentSearchResponse

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** 5f22d150의 클라이언트 호환성 스냅샷. 서버 계약 변경 시 필드별로 검토한다. */
class WireCompatibilityTest {
    private val json = NetworkModule.provideJson()
    private val expanded = Json(json) { encodeDefaults = true }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun <T> checkContract(codec: KSerializer<T>) {
        val name = codec.descriptor.serialName.substringAfterLast('.')
        val fixture = checkNotNull(javaClass.getResource("/wire/$name.json")).readText()
        val snapshot = json.parseToJsonElement(fixture).jsonObject
        val full = snapshot.getValue("full").jsonObject
        val defaults = snapshot.getValue("defaults").jsonObject
        val required = full - defaults.keys
        fun read(fields: Map<String, kotlinx.serialization.json.JsonElement>) =
            json.decodeFromString(codec, JsonObject(fields).toString())

        val current = read(full + ("futureExtension" to JsonObject(emptyMap())))
        assertEquals(full, json.encodeToJsonElement(codec, current), name)
        val legacy = read(required)
        assertEquals(JsonObject(required), json.encodeToJsonElement(codec, legacy), name)
        assertEquals(JsonObject(required + defaults), expanded.encodeToJsonElement(codec, legacy), name)
        for (key in required.keys) {
            assertThrows<SerializationException>("$name.$key 누락") { read(full - key) }
            if (key in snapshot.getValue("nullable").jsonObject) {
                val payload = JsonObject(full + (key to JsonNull))
                assertEquals(payload, json.encodeToJsonElement(codec, read(payload)), "$name.$key")
            } else {
                assertThrows<SerializationException>("$name.$key null") { read(full + (key to JsonNull)) }
            }
        }
        for ((key, value) in defaults) {
            assertEquals(legacy, read(required + (key to value)), "$name.$key 기본값")
            if (value != JsonNull) {
                assertThrows<SerializationException>("$name.$key null") { read(full + (key to JsonNull)) }
            }
        }
    }

    @Test
    fun `auth 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(AuthTokenResponse.serializer())
        checkContract(LogoutRequest.serializer())
        checkContract(OAuthLoginRequest.serializer())
        checkContract(SocialLoginRequest.serializer())
        checkContract(SocialLoginResponse.serializer())
        checkContract(TokenRefreshRequest.serializer())
        checkContract(TokenRefreshResponse.serializer())
    }

    @Test
    fun `course 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(CourseRegistrationFormResponse.serializer())
        checkContract(CourseRegistrationSectionsResponse.serializer())
        checkContract(PracticeTypeFormResponse.serializer())
        checkContract(PracticeTypeCategoryResponse.serializer())
        checkContract(PracticeTypeItemResponse.serializer())
        checkContract(CourseRegistrationInputsResponse.serializer())
        checkContract(CourseInputSpecResponse.serializer())
        checkContract(CourseRegisterRequest.serializer())
        checkContract(CourseWaypointRequest.serializer())
        checkContract(CourseRegisterResponse.serializer())
        checkContract(CoursePageResponse.serializer())
        checkContract(MyCourseItemResponse.serializer())
        checkContract(CourseReportRequest.serializer())
    }

    @Test
    fun `kakao 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(KakaoKeywordSearchResponse.serializer())
        checkContract(KakaoKeywordDocument.serializer())
        checkContract(KakaoAddressSearchResponse.serializer())
        checkContract(KakaoAddressDocument.serializer())
        checkContract(KakaoRoadAddress.serializer())
        checkContract(KakaoJibunAddress.serializer())
        checkContract(KakaoCoordinateAddressResponse.serializer())
        checkContract(KakaoCoordinateAddressDocument.serializer())
    }

    @Test
    fun `member 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(MyPageResponse.serializer())
        checkContract(LevelProgressResponse.serializer())
        checkContract(CursorPagePracticeItemResponse.serializer())
        checkContract(PracticeItemResponse.serializer())
        checkContract(CursorPageMyReviewItemResponse.serializer())
        checkContract(MyReviewItemResponse.serializer())
        checkContract(CursorPageBlockedMemberItemResponse.serializer())
        checkContract(BlockedMemberItemResponse.serializer())
        checkContract(MemberUpdateRequest.serializer())
        checkContract(SortTagsRequest.serializer())
        checkContract(CourseTutorialCompletionResponse.serializer())
        checkContract(NicknameAvailabilityResponse.serializer())
        checkContract(NicknameUpdateRequest.serializer())
        checkContract(MemberUpdateResponse.serializer())
    }

    @Test
    fun `onboarding 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(OnboardingFormResponse.serializer())
        checkContract(OnboardingFormStepResponse.serializer())
        checkContract(OnboardingQuestionResponse.serializer())
        checkContract(OnboardingOptionResponse.serializer())
        checkContract(OnboardingShowWhenResponse.serializer())
        checkContract(OnboardingRequest.serializer())
    }

    @Test
    fun `place 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(PlaceMarkerClustersResponse.serializer())
        checkContract(PlaceClusterLevelResponse.serializer())
        checkContract(PlaceMarkerClusterResponse.serializer())
        checkContract(PlaceBoundsResponse.serializer())
        checkContract(PlaceCoordinateResponse.serializer())
        checkContract(CursorPagePlaceResponse.serializer())
        checkContract(PlaceListItemResponse.serializer())
        checkContract(PlaceDetailResponse.serializer())
        checkContract(CourseDetailResponse.serializer())
        checkContract(WaypointResponse.serializer())
        checkContract(ParkingDetailResponse.serializer())
        checkContract(FeeInfoResponse.serializer())
        checkContract(OperatingHoursResponse.serializer())
        checkContract(RelatedSearchResponse.serializer())
        checkContract(CursorPagePlaceSuggestionResponse.serializer())
        checkContract(PlaceSuggestionResponse.serializer())
    }

    @Test
    fun `practice 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(PracticeRegisterResponse.serializer())
        checkContract(PracticeVisitRequest.serializer())
        checkContract(PracticeVisitResponse.serializer())
        checkContract(PracticeSkipReasonRequest.serializer())
        checkContract(FormResponse.serializer())
        checkContract(FormOptionResponse.serializer())
    }

    @Test
    fun `review 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(ReviewFormResponse.serializer())
        checkContract(ReviewFormStepResponse.serializer())
        checkContract(ReviewFormQuestionResponse.serializer())
        checkContract(ReviewFormOptionResponse.serializer())
        checkContract(ReviewRequest.serializer())
        checkContract(ReportRequest.serializer())
        checkContract(CursorPageReviewResponse.serializer())
        checkContract(ReviewResponse.serializer())
        checkContract(ReviewCreatedResponse.serializer())
        checkContract(ReviewDetailResponse.serializer())
        checkContract(ReviewSummaryResponse.serializer())
        checkContract(ReportFormResponse.serializer())
        checkContract(ReportFormOptionResponse.serializer())
    }

    @Test
    fun `search 전송 모델은 확장 필드와 구버전 기본값을 구분하고 필수값 누락을 거부한다`() {
        checkContract(RecentSearchRegisterRequest.serializer())
        checkContract(RecentSearchResponse.serializer())
    }
}
