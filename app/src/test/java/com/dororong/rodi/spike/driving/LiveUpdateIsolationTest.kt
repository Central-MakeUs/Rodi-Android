package com.dororong.rodi.spike.driving

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import com.dororong.rodi.core.domain.model.driving.LiveUpdateSettings
import com.dororong.rodi.core.domain.usecase.driving.ObserveLiveUpdateSettingsUseCase
import dagger.hilt.internal.GeneratedComponent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class DiagnosticFixtureApp : Application(), GeneratedComponent, LiveUpdateTestEntryPoint {
    val settings by lazy { mockk<ObserveLiveUpdateSettingsUseCase>() }
    override fun observeLiveUpdateSettings() = settings
}

@RunWith(RobolectricTestRunner::class)
@Config(application = DiagnosticFixtureApp::class, sdk = [36])
class LiveUpdateIsolationTest {
    private val context get() = RuntimeEnvironment.getApplication() as DiagnosticFixtureApp
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val activeId = DrivingNotificationFactory.NOTIFICATION_ID
    private val arrival = DrivingNotificationFactory.ARRIVAL_FALLBACK_NOTIFICATION_ID
    private fun ids() = notifications.activeNotifications.map { it.id }.toSet()
    private suspend fun press(label: String) = LiveUpdateTestTools.section(context).actions.single { it.label == label }.run()

    @Test
    fun `진단 알림을 여러 번 바꾸고 지워도 진행과 도착 알림을 보존한다`() = runTest {
        every { context.settings() } returns flowOf(LiveUpdateSettings(true))
        shadowOf(notifications).setNotificationsEnabled(true)
        DrivingNotificationFactory.createChannels(context)
        val ongoing = Notification.Builder(context, DrivingNotificationFactory.ONGOING_CHANNEL_ID)
            .setContentTitle("원래 알림").setSmallIcon(android.R.drawable.ic_media_play).build()
        notifications.notify(activeId, ongoing)
        notifications.notify(arrival, ongoing)
        assertTrue(press("진단 정보")!!.contains("알림 없음"))
        for (state in listOf("연습 코스로 이동 중", "코스 주행 중 - 방금 출발", "코스 주행 중", "코스 주행 완료")) {
            assertNull(press(state))
            assertEquals(setOf(activeId, arrival, activeId + 1), ids())
            assertFalse(press("진단 정보")!!.contains("알림 없음"))
        }
        press("테스트 알림 지우기")
        assertEquals(setOf(activeId, arrival), ids())
        for (item in notifications.activeNotifications) {
            assertEquals("원래 알림", item.notification.extras.getString(Notification.EXTRA_TITLE))
        }
    }

    @Config(sdk = [34])
    @Test
    fun `승격을 지원하지 않는 버전과 앱 설정 해제와 알림 권한 거절을 구분해서 안내한다`() = runTest {
        every { context.settings() } returns flowOf(LiveUpdateSettings(false))
        shadowOf(notifications).setNotificationsEnabled(false)
        val result = press("진단 정보")!!
        assertTrue(result.contains("요청: 아니오"))
        assertTrue(result.contains("알림 권한: 아니오"))
        assertTrue(result.contains("지원을") || result.contains("지원하지 않아요"))
        assertTrue(press("코스 주행 중")!!.contains("알림 권한"))
        assertTrue(ids().isEmpty())
        shadowOf(notifications).setNotificationsEnabled(true)
        assertNull(press("코스 주행 중"))
        assertTrue(press("진단 정보")!!.contains("시스템 승격: 지원 안 함"))
    }

    @Test
    fun `설정 읽기가 끝나지 않아도 가상 시간 제한 뒤 진단 결과를 돌려준다`() = runTest {
        every { context.settings() } returns flow { kotlinx.coroutines.awaitCancellation() }
        val output = press("진단 정보")!!
        assertEquals(500L, testScheduler.currentTime)
        assertTrue(output.contains("요청: 예"))
        assertTrue(ids().isEmpty())
    }
}
