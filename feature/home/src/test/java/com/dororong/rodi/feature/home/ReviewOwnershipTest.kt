package com.dororong.rodi.feature.home


import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dororong.rodi.core.ui.theme.RodiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import com.dororong.rodi.core.domain.model.review.*
import com.dororong.rodi.core.domain.model.onboarding.OnboardingLevel
import com.dororong.rodi.feature.home.detail.components.LevelReviewSection
import com.dororong.rodi.feature.home.detail.levelreviews.LevelReviewsOverlay
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class ReviewOwnershipTest {
    @get:Rule val ui = createComposeRule()
    private val mine = Review(88, 15, "작성자", OnboardingLevel.ROOKIE, true,
        ReviewDifficulty.HARD, ReviewCongestion.NORMAL, PracticeMethod.SOLO, "좁은 골목", null,
        true, true, false, Instant.EPOCH, true)
    private val guest = mine.copy(reviewId = 89, memberId = 16, nickname = null,
        isMine = false, isEditable = false, practiceMethod = null, content = null)
    private val actions = mutableListOf<String>()
    private val level = OnboardingLevel.ROOKIE
    private val counts = mapOf(ReviewDifficulty.HARD to 3L, ReviewDifficulty.EASY to 2L)
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun desc(s: String) = ui.onNodeWithContentDescription(s)

    @Test
    fun `선택 레벨 후기가 없어도 전체 요약은 유지하고 이전 레벨의 내 후기는 삭제만 허용한다`() {
        val total = mutableStateOf(0L)
        val row = mutableStateOf<Review?>(null)
        ui.setContent { RodiTheme {
            LevelReviewSection(total.value, 0, level, if (row.value == null) emptyMap() else counts, row.value,
                {}, { actions.add("all") }, { actions.add("write") }, { actions.add("edit-" + it.reviewId) },
                { actions.add("delete-" + it.reviewId) }, { error("report self") }, { error("block self") })
        } }
        text("전체보기").assertDoesNotExist()
        text("후기 쓰기").performClick()
        total.value = 5L
        text("전체보기").performClick()
        text("추천해요").assertExists()
        desc("레벨 선택").assertExists()
        desc("후기 더보기").assertDoesNotExist()
        row.value = mine
        text("좁은 골목").assertExists()
        desc("후기 더보기").performClick()
        text("신고하기").assertDoesNotExist()
        text("수정하기").performClick()
        row.value = mine.copy(isEditable = false)
        desc("후기 더보기").performClick()
        text("수정하기").assertDoesNotExist()
        text("삭제하기").performClick()
        ui.runOnIdle { assertEquals(listOf("write", "all", "edit-88", "delete-88"), actions) }
    }

    @Test
    fun `타인 후기는 신고와 차단만 가능하고 빈 목록은 추가 로드를 요청하지 않는다`() {
        val rows = mutableStateOf<List<Review>>(emptyList())
        val saving = mutableStateOf(false)
        var loads = 0
        var next = 0
        ui.setContent { RodiTheme {
            LevelReviewsOverlay(9, level, if (rows.value.isEmpty()) emptyMap() else counts, rows.value,
                false, saving.value, { actions.add("close") }, {}, { loads++ }, { next++ },
                { actions.add("save") }, { actions.add("go") }, { error("edit other") }, { error("delete other") },
                { actions.add("report-" + it.reviewId) }, { actions.add("block-" + it.memberId) })
        } }
        ui.runOnIdle { assertEquals(1, loads); assertEquals(0, next) }
        rows.value = listOf(guest)
        text("탈퇴한 사용자").assertExists()
        text("3명").assertExists()
        desc("후기 더보기").performClick()
        text("삭제하기").assertDoesNotExist()
        text("신고하기").performClick()
        desc("후기 더보기").performClick()
        text("차단").performClick()
        desc("장소 저장").performClick()
        saving.value = true
        desc("장소 저장").assertIsNotEnabled()
        text("연습하러 가기").performClick()
        desc("뒤로가기").performClick()
        ui.runOnIdle {
            assertEquals(1, loads)
            assertEquals(listOf("report-89", "block-16", "save", "go", "close"), actions)
        }
    }

    private fun assertPagination(initiallyEmpty: Boolean) {
        val rows = mutableStateOf(if (initiallyEmpty) emptyList() else listOf(guest))
        var next = 0
        var loads = 0
        ui.setContent { RodiTheme {
            LevelReviewsOverlay(9, level, emptyMap(), rows.value, false, false,
                {}, {}, { loads++ }, { next++ }, {}, {}, {}, {}, {}, {})
        } }
        ui.runOnIdle { assertEquals(1, loads) }
        if (initiallyEmpty) {
            ui.runOnIdle { assertEquals(0, next) }
            rows.value = listOf(guest)
        }
        text("탈퇴한 사용자").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(1000)
        ui.runOnIdle { assertEquals("목록 끝이 보인 뒤 다음 페이지 요청 횟수", 1, next) }
    }

    @Test
    fun `처음부터 후기가 있는 경우 마지막 항목이 보이면 추가 페이지를 요청한다`() {
        assertPagination(initiallyEmpty = false)
    }

    @Test
    fun `빈 목록으로 열어 늦게 첫 페이지가 도착해도 마지막 항목이 보이면 추가 페이지를 요청한다`() {
        assertPagination(initiallyEmpty = true)
    }

    @Test
    fun `다른 장소의 후기가 같은 자리에 표시되면 새 작성자의 권한과 요청 대상을 사용한다`() {
        val target = mutableStateOf(1L)
        val row = mutableStateOf(mine)
        ui.setContent { RodiTheme {
            val place = target.value
            val current = row.value
            val scroll = androidx.compose.foundation.rememberScrollState()
            fun click(kind: String, id: Long) { actions.add("$place-$kind-$id") }
            LevelReviewSection(1, 1, level, counts, current,
                { click("level", it.ordinal.toLong()) }, { click("all", current.reviewId) },
                { click("write", current.reviewId) }, { click("edit", it.reviewId) },
                { click("delete", it.reviewId) }, { click("report", it.reviewId) }, { click("block", it.memberId) },
                scrollState = scroll)
        } }
        desc("후기 더보기").performClick()
        text("수정하기").performClick()
        ui.runOnIdle {
            row.value = guest.copy(nickname = "두 번째 작성자", content = "주차 가능")
            target.value = 2L
        }
        text("좁은 골목").assertDoesNotExist()
        text("주차 가능").assertExists()
        desc("후기 더보기").performClick()
        text("수정하기").assertDoesNotExist()
        text("차단").performClick()
        desc("후기 더보기").performClick()
        text("신고하기").performClick()
        text("전체보기").performClick()
        ui.runOnIdle { assertEquals(listOf("1-edit-88", "2-block-16", "2-report-89", "2-all-89"), actions) }
    }

    @Test
    fun `같은 길이의 후기 목록을 교체한 뒤 북마크와 길찾기와 신고는 새 장소만 사용한다`() {
        val target = mutableStateOf(7L)
        ui.setContent { RodiTheme {
            val id = target.value
            fun hit(type: String) { actions.add("$id-$type") }
            LevelReviewsOverlay(1, level, counts, listOf(guest.copy(reviewId = id * 10)), id == 7L, false,
                { hit("close") }, { hit("level") }, {}, {}, { hit("save") }, { hit("go") },
                { hit("edit") }, { hit("delete") }, { hit("report-" + it.reviewId) }, { hit("block") })
        } }
        text("연습하러 가기").performClick()
        target.value = 8L
        desc("장소 저장").performClick()
        desc("후기 더보기").performClick()
        text("신고하기").performClick()
        text("연습하러 가기").performClick()
        desc("뒤로가기").performClick()
        ui.runOnIdle { assertEquals(listOf("7-go", "8-save", "8-report-80", "8-go", "8-close"), actions) }
    }

}
