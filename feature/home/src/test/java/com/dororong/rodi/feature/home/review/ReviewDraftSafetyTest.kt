package com.dororong.rodi.feature.home.review

import com.dororong.rodi.core.domain.model.review.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ReviewDraftSafetyTest {
    private val clean = ReviewWriteUiState()
    private val form = ReviewIssueForm("문제 항목", listOf(
        ReviewIssueOption("ROAD", "도로", false, null, null),
        ReviewIssueOption("ETC", "기타", true, "설명", 2),
    ))
    private val ready = clean.copy(isRecommended = true, difficulty = ReviewDifficulty.EASY,
        congestion = ReviewCongestion.QUIET, practiceMethod = PracticeMethod.SOLO, caution = "공사 중")

    @Test
    fun `새 후기와 수정 모두 한 항목만 바뀌어도 이탈 경고가 필요하고 원래대로 돌리면 해제된다`() {
        val original = ReviewWriteInitialValues(null, null, null, null, null, null)
        val cases = listOf(clean.copy(isRecommended = false), clean.copy(difficulty = ReviewDifficulty.EASY),
            clean.copy(congestion = ReviewCongestion.QUIET), clean.copy(caution = "천천히"),
            clean.copy(practiceMethod = PracticeMethod.SOLO), clean.copy(content = "공원"),
            clean.copy(courseIssues = listOf("ROAD")), clean.copy(courseIssueDetail = "좁음"))
        assertFalse(clean.isDirty)
        assertFalse(clean.copy(content = "  ", caution = " ", courseIssueDetail = "\n").isDirty)
        assertFalse(clean.copy(original = original).isDirty)
        for (edited in cases) {
            assertTrue(edited.isDirty)
            assertTrue(edited.copy(original = original).isDirty)
            val restored = ReviewWriteInitialValues(edited.isRecommended, edited.difficulty, edited.congestion,
                edited.caution, edited.practiceMethod, edited.content, edited.courseIssues, edited.courseIssueDetail)
            assertFalse(edited.copy(original = restored).isDirty)
        }
    }

    @Test
    fun `비추천 사유가 유효해야 제출되며 추천으로 전환하면 이전 신고 정보가 전송되지 않는다`() {
        val negative = ready.copy(isRecommended = false, issueForm = form, courseIssueDetail = "기타")
        for (invalid in listOf(negative, negative.copy(courseIssues = listOf("ROAD", "UNKNOWN")),
            negative.copy(courseIssues = listOf("ETC"), courseIssueDetail = " "),
            negative.copy(courseIssues = listOf("ETC"), courseIssueDetail = "세글자"),
            negative.copy(courseIssues = listOf("ROAD"), isRecommendOnly = true))) {
            assertFalse(invalid.canSubmit)
            assertNull(invalid.draftOrNull())
        }
        val valid = negative.copy(courseIssues = listOf("ROAD", "ETC"))
        val draft = requireNotNull(valid.draftOrNull())
        assertNull(draft.difficulty)
        assertNull(draft.congestion)
        assertNull(draft.caution)
        assertEquals(listOf("ROAD", "ETC"), draft.courseIssues)
        assertEquals("기타", draft.courseIssueDetail)
        assertNull(valid.copy(courseIssues = listOf("ROAD")).draftOrNull()?.courseIssueDetail)
        val positive = requireNotNull(valid.copy(isRecommended = true).draftOrNull())
        assertNull(positive.courseIssues)
        assertNull(positive.courseIssueDetail)
        assertEquals("공사 중", positive.caution)
    }

    @Test
    fun `등록 가능 상태라도 전송 중과 전송 직후에는 재제출을 차단하고 초기화 오류 때는 불완전한 초안을 만들지 않는다`() {
        assertTrue(ready.canSubmit)
        for (blocked in listOf(ready.copy(isSubmitting = true), ready.copy(isSubmitted = true),
            ready.copy(isCompletionHandled = true))) assertFalse(blocked.canSubmit)
        for (invalid in listOf(clean, ready.copy(practiceMethod = null), ready.copy(isInitializing = true),
            ready.copy(initializationErrorMessage = "오류"), ready.copy(congestion = null),
            ready.copy(difficulty = null), ready.copy(isRecommended = false, congestion = null),
            ready.copy(isRecommended = false, difficulty = null))) {
            assertFalse(invalid.canSubmit)
            assertNull(invalid.draftOrNull())
        }
    }
}
