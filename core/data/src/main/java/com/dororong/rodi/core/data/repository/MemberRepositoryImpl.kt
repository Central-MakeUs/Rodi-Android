package com.dororong.rodi.core.data.repository

import com.dororong.rodi.core.data.cache.PracticeRecordPresenceCache
import com.dororong.rodi.core.data.mapper.toAuthException
import com.dororong.rodi.core.data.mapper.toDomain
import com.dororong.rodi.core.data.mapper.toApiValue
import com.dororong.rodi.core.data.mapper.toNicknameRejection
import com.dororong.rodi.core.data.mapper.toNicknameRejectedException
import com.dororong.rodi.core.data.source.remote.model.member.NicknameUpdateRequest
import com.dororong.rodi.core.domain.model.member.NicknameAvailability
import com.dororong.rodi.core.domain.model.member.NicknameUpdate
import com.dororong.rodi.core.domain.model.member.NicknameRejectedException
import com.dororong.rodi.core.data.source.local.security.AuthTokenStore
import com.dororong.rodi.core.data.source.local.security.AuthTokens
import com.dororong.rodi.core.data.source.remote.api.MemberApi
import com.dororong.rodi.core.data.source.remote.model.member.MemberUpdateRequest
import com.dororong.rodi.core.data.source.remote.model.member.SortTagsRequest
import com.dororong.rodi.core.data.source.remote.network.ApiEnvelope
import com.dororong.rodi.core.data.source.remote.network.AuthRequestSession
import com.dororong.rodi.core.data.source.remote.network.AuthRequestSessionChangedException
import com.dororong.rodi.core.domain.model.auth.AuthException
import com.dororong.rodi.core.domain.model.member.MyPage
import com.dororong.rodi.core.domain.model.member.PracticeRecordItem
import com.dororong.rodi.core.domain.model.member.MyReview
import com.dororong.rodi.core.domain.model.member.BlockedMember
import com.dororong.rodi.core.domain.model.member.HardDeleteResult
import com.dororong.rodi.core.domain.model.place.CursorPage
import com.dororong.rodi.core.domain.model.place.PracticeType
import com.dororong.rodi.core.domain.model.practice.PracticeStatus
import com.dororong.rodi.core.domain.repository.MemberRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException

class MemberRepositoryImpl @Inject constructor(
    private val memberApi: MemberApi,
    private val tokenStore: AuthTokenStore,
    private val json: Json,
    private val practiceRecordPresenceCache: PracticeRecordPresenceCache,
    private val sessionCoordinator: AuthSessionCoordinator,
) : MemberRepository {
    override suspend fun checkNicknameAvailability(nickname: String): NicknameAvailability = authenticatedRequest {
        memberApi.checkNicknameAvailability(nickname).requireData().toDomain()
    }

    override suspend fun updateNickname(nickname: String): NicknameUpdate = authenticatedRequest {
        try {
            val response = memberApi.updateNickname(NicknameUpdateRequest(nickname))
            if (!response.isSuccess) {
                response.code.toNicknameRejection()?.let { rejection ->
                    throw rejection.toNicknameRejectedException(response.data?.nicknameChangeableAt)
                }
            }
            response.requireData().toDomain()
        } catch (error: HttpException) {
            if (error.code() !in setOf(400, 409)) throw error
            val body = error.response()?.errorBody()?.string()
            val envelope = runCatching {
                body?.let { json.decodeFromString<ApiEnvelope<JsonObject>>(it) }
            }.getOrNull()
            envelope?.code?.toNicknameRejection()?.let { rejection ->
                throw rejection.toNicknameRejectedException(
                    envelope.data?.get("nicknameChangeableAt")?.jsonPrimitive?.contentOrNull,
                )
            }
            throw error.toAuthException(json, body)
        }
    }

    override suspend fun completeCourseTutorial() {
        val tokens = currentSession()
        authenticatedRequest {
            memberApi.completeCourseTutorial().requireData()
        }
        if (!tokenStore.markCourseTutorialCompleted(tokens.sessionId)) {
            throw AuthException.Unknown("튜토리얼 완료 상태를 저장하지 못했습니다.")
        }
    }

    override suspend fun getMyPage(): MyPage = authenticatedRequest {
        memberApi.getMyPage().requireData().toDomain()
    }

    override suspend fun getPracticeRecords(cursor: String?, size: Int): CursorPage<PracticeRecordItem> = authenticatedRequest {
        if (cursor == null) {
            practiceRecordPresenceCache.withRefresh {
                memberApi.getPracticeRecords(size, cursor).requireData().toDomain()
                    .also { page -> updatePracticeRecordPresence(page, canProveAbsence = true) }
            }
        } else {
            memberApi.getPracticeRecords(size, cursor).requireData().toDomain()
                .also { page -> updatePracticeRecordPresence(page, canProveAbsence = false) }
        }
    }

    override suspend fun hasPracticeRecords(): Boolean = practiceRecordPresenceCache.getOrLoadOrNull {
        authenticatedRequest {
            var cursor: String? = null
            var hasVisitedRecord = false
            var reachedEnd = false
            var pageCount = 0
            while (pageCount < MAX_PRACTICE_PRESENCE_PAGES) {
                pageCount++
                val page = memberApi.getPracticeRecords(
                    size = PRACTICE_PRESENCE_PAGE_SIZE,
                    cursor = cursor,
                ).requireData().toDomain()
                updatePracticeRecordPresence(page, canProveAbsence = cursor == null)
                if (page.items.any { it.status == PracticeStatus.VISITED }) {
                    hasVisitedRecord = true
                    break
                }

                val nextCursor = page.nextCursor
                if (!page.hasNext || nextCursor == null || nextCursor == cursor) {
                    reachedEnd = true
                    break
                }
                cursor = nextCursor
            }
            if (hasVisitedRecord || reachedEnd) hasVisitedRecord else null
        }
    } ?: false

    private fun updatePracticeRecordPresence(
        page: CursorPage<PracticeRecordItem>,
        canProveAbsence: Boolean,
    ) {
        when {
            page.items.any { it.status == PracticeStatus.VISITED } -> practiceRecordPresenceCache.set(true)
            canProveAbsence && !page.hasNext -> practiceRecordPresenceCache.set(false)
        }
    }

    override suspend fun getMyReviews(cursor: String?, size: Int): CursorPage<MyReview> = authenticatedRequest {
        memberApi.getMyReviews(size, cursor).requireData().toDomain()
    }

    override suspend fun getBlockedMembers(cursor: String?, size: Int): CursorPage<BlockedMember> = authenticatedRequest {
        memberApi.getBlockedMembers(size, cursor).requireData().toDomain()
    }

    override suspend fun updateDrivingGoal(drivingGoal: String) {
        require(drivingGoal.graphemeLength() <= 30) { "운전 목표는 30자 이하여야 합니다." }
        authenticatedRequest {
            memberApi.updateMe(MemberUpdateRequest(drivingGoal)).requireSuccess()
        }
    }

    override suspend fun updateSortTags(sortTags: List<PracticeType>) {
        authenticatedRequest {
            memberApi.updateSortTags(
                request = SortTagsRequest(sortTags.map(PracticeType::toApiValue)),
            ).requireSuccess()
        }
    }

    override suspend fun blockMember(memberId: Long) {
        authenticatedRequest { memberApi.blockMember(memberId).requireSuccess() }
    }

    override suspend fun unblockMember(memberId: Long) {
        authenticatedRequest { memberApi.unblockMember(memberId).requireSuccess() }
    }

    override suspend fun withdraw() {
        val tokens = currentSession()
        authenticatedRequest { memberApi.withdraw(AuthRequestSession(tokens.sessionId)).requireSuccess() }
        sessionCoordinator.signOut(tokens)
    }

    override suspend fun hardDelete(): HardDeleteResult {
        val tokens = currentSession()
        authenticatedRequest { memberApi.hardDelete(AuthRequestSession(tokens.sessionId)).requireSuccess() }
        return HardDeleteResult(localCleanupSucceeded = sessionCoordinator.signOut(tokens))
    }

    private suspend fun currentSession(): AuthTokens =
        tokenStore.getTokens() ?: throw AuthException.NotAuthenticated("로그인 세션이 없습니다.")

    /**
     * 토큰 주입과 401 재발급은 OkHttp의 AuthHeaderInterceptor·TokenAuthenticator가 한다.
     * 여기서는 로그인 여부만 확인하고, 남은 실패를 도메인 예외로 바꾼다.
     */
    private suspend fun <T> authenticatedRequest(block: suspend () -> T): T {
        currentSession()
        return try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: AuthRequestSessionChangedException) {
            throw AuthException.Unknown("로그인 상태가 바뀌어 요청을 중단했습니다.")
        } catch (error: Throwable) {
            throw if (error is AuthException || error is NicknameRejectedException) error else error.toAuthException(json)
        }
    }

    private fun <T> ApiEnvelope<T>.requireData(): T {
        if (!isSuccess) throw asException()
        return data ?: throw AuthException.Unknown(message.ifBlank { "응답 데이터가 없습니다." })
    }

    private fun ApiEnvelope<*>.requireSuccess() {
        if (!isSuccess) throw asException()
    }

    private fun ApiEnvelope<*>.asException(): AuthException =
        if (code.contains("401")) AuthException.NotAuthenticated(message) else toAuthException()
}

private const val PRACTICE_PRESENCE_PAGE_SIZE = 20
private const val MAX_PRACTICE_PRESENCE_PAGES = 5

/**
 * 서버와 같은 grapheme cluster 기준으로 길이를 센다 — 이모지 1개를 1자로 본다.
 * core:ui의 동명 함수와 로직은 같지만, data 레이어가 ui 레이어를 참조하지 않도록 여기 따로 둔다.
 * 로컬 JVM 테스트에서는 android.icu가 스텁이라 java.text.BreakIterator로 대체한다.
 */
private fun String.graphemeLength(): Int = runCatching {
    val iterator = android.icu.text.BreakIterator.getCharacterInstance()
    iterator.setText(this)
    var count = 0
    while (iterator.next() != android.icu.text.BreakIterator.DONE) count++
    count
}.getOrElse {
    val iterator = java.text.BreakIterator.getCharacterInstance()
    iterator.setText(this)
    var count = 0
    while (iterator.next() != java.text.BreakIterator.DONE) count++
    count
}
