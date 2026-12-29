package com.dororong.rodi.core.data.repository

import com.dororong.rodi.core.domain.model.place.PlaceDetail
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class PlaceDetailClockTest {
    @Test
    fun `시계가 뒤로 움직이면 상세를 갱신하고 정상 시간에서는 오 분 경계까지 재사용한다`() = runTest {
        for (age in listOf(-3600000L, -1L, 0L, 299999L, 300000L, 300001L)) {
            val remote = mockk<PlaceRepositoryImpl>()
            val clock = mockk<Clock>()
            var now = 4000000L
            every { clock.millis() } answers { now }
            coEvery { remote.currentSessionId() } returns "A"
            val original = mockk<PlaceDetail>()
            val fresh = mockk<PlaceDetail>()
            coEvery { remote.getPlaceDetail(7L) } returns original andThen fresh
            val repo = CachedPlaceRepository(remote, mockk(relaxed = true), clock)
            assertSame(original, repo.getPlaceDetail(7L))
            now += age
            val reused = age == 0L || age == 299999L
            assertSame(if (reused) original else fresh, repo.getPlaceDetail(7L), "age=" + age)
            coVerify(exactly = if (reused) 1 else 2) { remote.getPlaceDetail(7L) }
        }
    }
}
