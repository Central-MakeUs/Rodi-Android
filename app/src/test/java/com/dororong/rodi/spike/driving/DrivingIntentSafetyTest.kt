package com.dororong.rodi.spike.driving

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.driving.*
import com.dororong.rodi.core.domain.repository.DrivingSessionRepository
import com.dororong.rodi.core.domain.usecase.driving.*
import com.dororong.rodi.spike.driving.DrivingTrackingService as Tracking
import io.mockk.*
import java.io.IOException
import kotlinx.coroutines.flow.flowOf
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class DrivingIntentSafetyTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sessions = mockk<DrivingSessionRepository>()
    private val request = slot<DrivingSession>()
    private val controller = Robolectric.buildService(Tracking::class.java)
    private val service = controller.get()
    private fun valid() = Intent(app, Tracking::class.java).setAction(Tracking.ACTION_START)
        .putExtra(Tracking.EXTRA_SESSION_ID, "local")
        .putExtra(Tracking.EXTRA_PLACE_ID, 17L)
        .putExtra(Tracking.EXTRA_PLACE_NAME, "회관")
        .putExtra(Tracking.EXTRA_DESTINATION_LAT, 37.5)
        .putExtra(Tracking.EXTRA_DESTINATION_LNG, 127.2)

    @Before fun prepare() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        service.javaClass.superclass.getDeclaredField("injected").apply { isAccessible = true }.set(service, true)
        // 저장 실패를 강제해 위치 수집 전에 종료하고, 실제 저장 요청과 알림 제거를 검증한다.
        coEvery { sessions.start(capture(request)) } throws IOException("storage full")
        coEvery { sessions.clear(any()) } just Runs
        service.startDrivingSession = StartDrivingSessionUseCase(sessions)
        service.endDrivingSession = EndDrivingSessionUseCase(sessions)
        service.observeLiveUpdateSettings = mockk { every { this@mockk.invoke() } returns flowOf(LiveUpdateSettings()) }
        controller.create()
    }

    @After fun close() { controller.destroy() }

    private fun send(intent: Intent?, id: Int) {
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, id))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(
            DrivingNotificationFactory.NOTIFICATION_ID))
    }

    @Test
    fun `필수값 누락이나 해석 불가능한 좌표는 저장과 추적을 시작하지 않는다`() {
        send(null, 1)
        send(Intent("unknown"), 2)
        val fields = listOf(Tracking.EXTRA_SESSION_ID, Tracking.EXTRA_PLACE_ID, Tracking.EXTRA_PLACE_NAME,
            Tracking.EXTRA_DESTINATION_LAT, Tracking.EXTRA_DESTINATION_LNG)
        fields.forEachIndexed { i, key -> send(valid().apply { removeExtra(key) }, 3 + i) }
        send(valid().putExtra(Tracking.EXTRA_DESTINATION_LAT, "미확인"), 8)
        send(valid().putExtra(Tracking.EXTRA_DESTINATION_LNG, Double.NaN), 9)
        coVerify(exactly = 0) { sessions.start(any()) }
        coVerify(exactly = 0) { sessions.clear(any()) }
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun `문자 좌표와 홀수 길이 경로는 완전한 쌍만 저장하고 저장 실패 시 해당 세션만 정리한다`() {
        send(valid().putExtra(Tracking.EXTRA_DESTINATION_LAT, "37.5")
            .putExtra(Tracking.EXTRA_DESTINATION_LNG, "127.2")
            .putExtra(Tracking.EXTRA_COURSE_ROUTE_LAT_LNG, doubleArrayOf(37.4,127.1,37.5,127.2,38.0))
            .putExtra(Tracking.EXTRA_REQUIRED_DISTANCE_METERS, 350)
            .putExtra(Tracking.EXTRA_PLANNED_DISTANCE_METERS, 0), 1)
        val session = request.captured
        assertEquals(GeoPoint(37.5,127.2), session.destination)
        assertEquals(listOf(GeoPoint(37.4,127.1), session.destination), session.courseRoute)
        assertEquals(350, session.requiredDistanceMeters)
        assertNull(session.plannedDistanceMeters)
        coVerify(exactly = 1) { sessions.clear("local") }
        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}
