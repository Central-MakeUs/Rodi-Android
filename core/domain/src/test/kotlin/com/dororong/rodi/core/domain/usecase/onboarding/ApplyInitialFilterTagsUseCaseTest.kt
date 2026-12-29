package com.dororong.rodi.core.domain.usecase.onboarding

import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel
import com.dororong.rodi.core.domain.repository.MemberRepository
import com.dororong.rodi.core.domain.repository.OnboardingRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApplyInitialFilterTagsUseCaseTest {
    private val onboarding = mockk<OnboardingRepository>()
    private val member = mockk<MemberRepository>()
    private val applyTags = ApplyInitialFilterTagsUseCase(onboarding, member)

    @Test
    fun `적용 여부를 읽지 못하면 태그를 쓰지 않고 실패를 반환한다`() = runTest {
        val error = IllegalStateException("read")
        every { onboarding.isInitialFilterTagsApplied } returns flow { throw error }

        assertSame(error, applyTags(OnboardingLevel.SEED).exceptionOrNull())
        coVerify(exactly = 0) { member.updateSortTags(any()) }
        coVerify(exactly = 0) { onboarding.markInitialFilterTagsApplied() }
    }

    @Test
    fun `적용 여부 없이 스트림이 끝나면 미적용으로 간주하지 않는다`() = runTest {
        every { onboarding.isInitialFilterTagsApplied } returns emptyFlow()

        assertTrue(applyTags(OnboardingLevel.SEED).exceptionOrNull() is NoSuchElementException)
        coVerify(exactly = 0) { member.updateSortTags(any()) }
    }

    @Test
    fun `적용 여부 조회가 취소되면 같은 취소를 전파한다`() = runTest {
        val cancellation = CancellationException("cancelled")
        every { onboarding.isInitialFilterTagsApplied } returns flow { throw cancellation }

        val thrown = try {
            applyTags(OnboardingLevel.SEED)
            null
        } catch (error: CancellationException) {
            error
        }
        assertSame(cancellation, thrown)
    }
}
