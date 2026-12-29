package com.dororong.rodi.feature.home.review

import androidx.lifecycle.SavedStateHandle
import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.core.domain.usecase.review.*
import io.mockk.*
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private val create = mockk<CreateReviewUseCase>()
    private val update = mockk<UpdateReviewUseCase>()
    private val detail = mockk<GetReviewUseCase>()
    private val load = mockk<GetReviewIssueFormUseCase>()
    private val saved = SavedStateHandle()
    private val review = ReviewDetail(17,9,"강변",false,null,null,PracticeMethod.SOLO,null,null,
        true,false,true,Instant.EPOCH, listOf("removed", "ROAD"), "폐기된 설명")
    private val form = ReviewIssueForm("문제", listOf(
        ReviewIssueOption("ROAD", "도로", false, null, null),
        ReviewIssueOption("OTHER", "기타", true, "설명", 3)))
    private fun model() = ReviewWriteViewModel(create, update, detail, saved, load)
    @BeforeEach fun init() {
        Dispatchers.setMain(dispatcher)
        coEvery { load(9) } returns Result.success(form)
        coEvery { detail(17) } returns Result.success(review)
    }
    @AfterEach fun reset() = Dispatchers.resetMain()

    @Test
    fun `수정 시 없어진 사유를 원본에서도 제거하고 새 상세 입력은 선택된 기타 항목에만 보관한다`() = runTest(dispatcher) {
        val vm = model()
        vm.startForReviewId(9, "강변", 17)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isDirty)
        assertEquals(listOf("ROAD"),vm.uiState.value.courseIssues)
        assertEquals("",vm.uiState.value.courseIssueDetail)
        vm.toggleCourseIssue("removed")
        vm.updateCourseIssueDetail("선택 안 함")
        assertFalse(vm.uiState.value.isDirty)
        vm.toggleCourseIssue("ROAD")
        vm.toggleCourseIssue("OTHER")
        vm.toggleCourseIssue("ROAD")
        vm.updateCourseIssueDetail("진입🚗금지")
        val draft = vm.uiState.value
        assertEquals(listOf("ROAD","OTHER"),draft.courseIssues)
        assertEquals("진입🚗",draft.courseIssueDetail)
        assertTrue(draft.isDirty)
        val recovered = model()
        recovered.startForReviewId(9, "강변", 17)
        advanceUntilIdle()
        assertEquals(draft.courseIssues, recovered.uiState.value.courseIssues)
        assertEquals("진입🚗",recovered.uiState.value.courseIssueDetail)
    }

    @Test
    fun `기존 후기를 다시 열다 양식 조회가 실패하면 저장한 수정본을 잃지 않고 재요청 뒤 복원한다`() = runTest(dispatcher) {
        val vm = model()
        vm.startForReviewId(9,"강변",17)
        advanceUntilIdle()
        vm.updateContent("작성 중인 후기")
        val restored = model()
        coEvery { load(9) } returns Result.failure(java.io.IOException()) andThen Result.success(form)
        restored.startForReviewId(9,"강변",17)
        advanceUntilIdle()
        assertFalse(restored.uiState.value.isInitializing)
        assertTrue(!restored.uiState.value.initializationErrorMessage.isNullOrBlank())
        coVerify(exactly = 1) { detail(17) }
        restored.startForReviewId(9,"강변",17)
        advanceUntilIdle()
        assertEquals("작성 중인 후기", restored.uiState.value.content)
        assertNull(restored.uiState.value.initializationErrorMessage)
        coVerify(exactly = 2) { detail(17) }
        coVerify(exactly = 0) { update(any(),any()) }
    }

    @Test
    fun `장소가 없거나 양식을 기다릴 때 사유 선택은 다음 장소의 임시 저장을 만들지 않는다`() = runTest(dispatcher) {
        val vm = model()
        vm.updateContent("대상 미정")
        assertTrue(saved.keys().isEmpty())
        val gate = CompletableDeferred<Result<ReviewIssueForm>>()
        coEvery { load(8) } coAnswers { gate.await() }
        vm.start(8L, "첫 번째")
        vm.toggleCourseIssue("OTHER")
        vm.updateCourseIssueDetail("누락")
        assertTrue(vm.uiState.value.isInitializing)
        assertTrue(saved.keys().isEmpty())
        vm.start(9L, "두 번째")
        gate.complete(Result.failure(java.io.IOException()))
        advanceUntilIdle()
        assertEquals(9L, vm.uiState.value.placeId)
        assertTrue(vm.uiState.value.courseIssues.isEmpty())
        assertNull(vm.uiState.value.initializationErrorMessage)
        assertFalse(vm.uiState.value.isDirty)
    }
}
