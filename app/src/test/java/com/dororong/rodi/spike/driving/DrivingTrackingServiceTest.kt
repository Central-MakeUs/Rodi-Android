package com.dororong.rodi.spike.driving

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.dororong.rodi.core.domain.model.driving.DrivingSession
import com.dororong.rodi.core.domain.model.driving.LiveUpdateSettings
import com.dororong.rodi.core.domain.model.practice.ActivePracticeSession
import com.dororong.rodi.core.domain.repository.DrivingSessionRepository
import com.dororong.rodi.core.domain.repository.LiveUpdateRepository
import com.dororong.rodi.core.domain.repository.PracticeSessionRepository
import com.dororong.rodi.core.domain.usecase.driving.EndDrivingSessionUseCase
import com.dororong.rodi.core.domain.usecase.driving.MarkDrivingArrivedUseCase
import com.dororong.rodi.core.domain.usecase.driving.ObserveLiveUpdateSettingsUseCase
import com.dororong.rodi.core.domain.usecase.driving.StartDrivingSessionUseCase
import com.dororong.rodi.core.domain.usecase.driving.UpdateDrivingProgressUseCase
import com.dororong.rodi.core.domain.usecase.practice.ConfirmPracticeArrivalUseCase
import com.dororong.rodi.core.domain.usecase.practice.ObserveActivePracticeSessionUseCase
import com.dororong.rodi.feature.home.location.rawCurrentLocationUpdates
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.IOException
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.time.Duration

private const val LOCATION_FILE = "com.dororong.rodi.feature.home.location.CurrentLocationKt"
private const val ONGOING = DrivingNotificationFactory.NOTIFICATION_ID
private const val FALLBACK = DrivingNotificationFactory.ARRIVAL_FALLBACK_NOTIFICATION_ID
private const val ARRIVAL_TITLE = "오늘의 운전연습을 완료했어요!"

/** 실제 서비스와 유스케이스를 돌리고 저장소와 위치 공급만 대역으로 바꾼다. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class DrivingTrackingServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val locations = MutableSharedFlow<Location>(extraBufferCapacity = 64)
    private val driving = FakeDriving()
    private val practice = FakePractice()
    private val settings = MutableStateFlow(LiveUpdateSettings())
    private lateinit var controller: ServiceController<DrivingTrackingService>
    private lateinit var service: DrivingTrackingService
    private var startId = 0
    private var elapsed = 0L

    @Before
    fun setUp() {
        mockkStatic(LOCATION_FILE)
        every { any<android.content.Context>().rawCurrentLocationUpdates() } returns locations
        shadowOf(context).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.destroy()
        unmockkStatic(LOCATION_FILE)
    }

    @Test
    fun `시작하면 세션을 저장하고 진행 알림을 띄운다`() {
        create()
        start("a")
        await { driving.calls == listOf("start:a") }
        assertEquals("연습 코스로 이동하고 있어요", title(ONGOING))
        assertRunning()
    }

    @Test
    fun `위치 권한이 없거나 세션 정보가 빠지면 추적하지 않고 끝낸다`() {
        create()
        send(startIntent("a").apply { removeExtra(DrivingTrackingService.EXTRA_PLACE_NAME) })
        assertStopped()
        shadowOf(context).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        start("b")
        settle()
        assertNull(title(ONGOING))
        assertEquals(emptyList<String>(), driving.calls)
    }

    @Test
    fun `목적지에 두 번 잡히면 도착을 저장하고 완료 알림으로 바꾼 뒤 끝낸다`() {
        create()
        startTracking("a", placeId = 7)
        arrive()
        await { title(ONGOING) == ARRIVAL_TITLE }
        assertTrue(driving.calls.contains("arrived:a"))
        assertEquals(listOf(7L), practice.confirmed)
        assertNull(title(FALLBACK))
        assertStopped()
        assertFalse("도착한 세션을 지우면 기록 화면으로 이어질 수 없다", driving.calls.contains("clear:a"))
    }

    @Test
    fun `정확도가 낮은 위치와 한 번뿐인 위치는 도착이 아니다`() {
        create()
        startTracking("a")
        emit(DESTINATION, accuracy = 80f)
        emit(DESTINATION, accuracy = 80f)
        emit(DESTINATION)
        settle()
        assertFalse(driving.calls.contains("arrived:a"))
        assertRunning()
    }

    @Test
    fun `진행 알림이 제때 지워지지 않으면 완료 알림을 다른 번호로 올린다`() {
        create()
        startTracking("a")
        holdNotification()
        arrive()
        await { driving.calls.contains("arrived:a") && practice.confirmed.isNotEmpty() }
        settle()
        assertNull("제거를 기다리는 동안에는 올리지 않는다", title(FALLBACK))
        assertRunning()
        idle(1_100)
        await { title(FALLBACK) == ARRIVAL_TITLE }
        assertStopped()
    }

    @Test
    fun `완료 알림을 기다리는 사이 새로 시작하면 이전 완료가 새 추적을 끝내지 않는다`() {
        create()
        startTracking("a")
        holdNotification()
        arrive()
        await { practice.confirmed.isNotEmpty() }
        settle()
        start("b")
        idle(1_100)
        await { driving.calls.contains("start:b") }
        settle()
        assertNull(title(FALLBACK))
        assertEquals("연습 코스로 이동하고 있어요", title(ONGOING))
        assertRunning()
    }

    @Test
    fun `기다리는 사이 새로 시작했다가 멈춰도 이전 완료 알림은 올리지 않는다`() {
        create()
        startTracking("a")
        holdNotification()
        arrive()
        await { practice.confirmed.isNotEmpty() }
        settle()
        start("b")
        stop("b")
        idle(1_100)
        await { driving.calls.contains("clear:b") }
        settle()
        assertNull(title(FALLBACK))
        assertStopped()
    }

    @Test
    fun `도착을 저장하는 사이 다른 장소로 바꾸면 새 세션만 남는다`() {
        create()
        startTracking("a")
        val saving = CompletableDeferred<Boolean>()
        driving.onArrived = { saving.await() }
        arrive()
        await { driving.calls.contains("arrived:a") }
        start("b", placeId = 9)
        saving.complete(true)
        await { driving.calls.contains("start:b") }
        settle()
        assertEquals(emptyList<Long>(), practice.confirmed)
        assertEquals("연습 코스로 이동하고 있어요", title(ONGOING))
        assertRunning()
    }

    @Test
    fun `도착이 거절되거나 저장에 실패하면 완료 알림 없이 정리한다`() {
        for (failure in listOf<suspend () -> Boolean>({ false }, { throw IOException("저장 실패") })) {
            create()
            driving.calls.clear()
            driving.onArrived = failure
            startTracking("a")
            arrive()
            await { driving.calls.contains("clear:a") }
            settle()
            assertNull(title(ONGOING))
            assertNull(title(FALLBACK))
            assertEquals(emptyList<Long>(), practice.confirmed)
            assertStopped()
        }
    }

    @Test
    fun `연습 도착 확인이 실패해도 완료 알림은 올린다`() {
        create()
        practice.onConfirm = { throw IOException("확인 실패") }
        startTracking("a")
        arrive()
        await { title(ONGOING) == ARRIVAL_TITLE }
        assertStopped()
    }

    @Test
    fun `다른 세션의 종료 요청은 지금 추적을 멈추지 않는다`() {
        create()
        startTracking("a")
        stop("old")
        await { driving.calls.contains("clear:old") }
        settle()
        assertRunning()
        assertNotNull(title(ONGOING))
        stop("a")
        await { driving.calls.contains("clear:a") }
        settle()
        assertNull(title(ONGOING))
        assertStopped()
    }

    @Test
    fun `세션 저장에 실패하면 알림을 지우고 끝낸다`() {
        create()
        driving.onStart = { throw IOException("저장 실패") }
        start("a")
        await { driving.calls.contains("clear:a") }
        settle()
        assertNull(title(ONGOING))
        assertStopped()
    }

    @Test
    fun `이십 미터 이상 움직였을 때만 진행 거리를 저장하고 알림을 바꾼다`() {
        create()
        startTracking("a")
        emit(FAR)
        emit(FAR + 0.0001)
        settle()
        assertFalse(driving.calls.any { it.startsWith("progress") })
        emit(FAR + 0.0003)
        await { driving.calls.any { it.startsWith("progress:a") } }
        settle()
        assertEquals("한강 코스 주행 중", title(ONGOING))
        assertEquals(33, driving.lastProgress.toInt())
    }

    @Test
    fun `연습 측정이 끝나면 추적도 끝나고 다른 장소의 연습은 영향이 없다`() {
        create()
        practice.session.value = measuring(placeId = 1)
        startTracking("a", placeId = 1)
        settle()
        assertRunning()
        practice.session.value = measuring(placeId = 1).copy(isCompleted = true)
        await { driving.calls.contains("clear:a") }
        settle()
        assertStopped()

        create()
        driving.calls.clear()
        practice.session.value = measuring(placeId = 5)
        startTracking("b", placeId = 1)
        practice.session.value = null
        settle()
        assertFalse(driving.calls.contains("clear:b"))
        assertRunning()
    }

    @Test
    fun `알림이 꺼지면 다음 위치에서 추적을 끝낸다`() {
        create()
        startTracking("a")
        shadowOf(manager).setNotificationsEnabled(false)
        emit(FAR)
        await { driving.calls.contains("clear:a") }
        settle()
        assertStopped()
    }

    @Test
    fun `위치 수집이 실패하면 세션을 정리하고 끝낸다`() {
        every { any<android.content.Context>().rawCurrentLocationUpdates() } returns flow { throw IOException("위치 실패") }
        create()
        start("a")
        await { driving.calls.contains("clear:a") }
        settle()
        assertStopped()
    }

    @Test
    fun `주행 중 실시간 표시를 끄면 다음 위치를 기다리지 않고 알림을 바꾼다`() {
        create()
        startTracking("a")
        emit(FAR)
        emit(FAR + 0.0004)
        await { title(ONGOING) == "한강 코스 주행 중" }
        assertTrue(promoted())
        settings.value = LiveUpdateSettings(isEnabled = false)
        await { !promoted() }
        assertEquals("한강 코스 주행 중", title(ONGOING))
    }

    @Test
    fun `꺼 둔 실시간 표시는 첫 알림부터 적용한다`() {
        settings.value = LiveUpdateSettings(isEnabled = false)
        create()
        start("a")
        assertFalse(promoted())
    }

    @Test
    fun `코스 경로가 있으면 필요한 거리를 달렸을 때 도착한다`() {
        create()
        val route = (0..20).flatMap { listOf(FAR + it * 0.0005, LNG) }.toDoubleArray()
        send(
            startIntent("a")
                .putExtra(DrivingTrackingService.EXTRA_COURSE_ROUTE_LAT_LNG, route)
                .putExtra(DrivingTrackingService.EXTRA_REQUIRED_DISTANCE_METERS, 300),
        )
        awaitTracking("a")
        emit(FAR)
        repeat(3) { emit(FAR + (it + 1) * 0.0005) }
        await { driving.calls.any { it.startsWith("progress:a") } }
        settle()
        assertFalse(driving.calls.contains("arrived:a"))
        repeat(8) { emit(FAR + (it + 4) * 0.0005) }
        await { driving.calls.contains("arrived:a") }
        await { title(ONGOING) == ARRIVAL_TITLE }
        assertStopped()
    }

    private fun create() {
        if (::controller.isInitialized) controller.destroy()
        manager.cancelAll()
        controller = Robolectric.buildService(DrivingTrackingService::class.java)
        service = controller.get()
        // Hilt 그래프 대신 같은 유스케이스를 직접 넣는다.
        service.javaClass.superclass.getDeclaredField("injected").apply { isAccessible = true }.set(service, true)
        service.startDrivingSession = StartDrivingSessionUseCase(driving)
        service.updateDrivingProgress = UpdateDrivingProgressUseCase(driving)
        service.markDrivingArrived = MarkDrivingArrivedUseCase(driving)
        service.endDrivingSession = EndDrivingSessionUseCase(driving)
        service.confirmPracticeArrivalUseCase = ConfirmPracticeArrivalUseCase(practice)
        service.observeActivePracticeSession = ObserveActivePracticeSessionUseCase(practice)
        service.observeLiveUpdateSettings = ObserveLiveUpdateSettingsUseCase(FakeSettings(settings))
        controller.create()
    }

    private fun startIntent(id: String, placeId: Long = 1) =
        Intent(context, DrivingTrackingService::class.java).setAction(DrivingTrackingService.ACTION_START)
            .putExtra(DrivingTrackingService.EXTRA_SESSION_ID, id)
            .putExtra(DrivingTrackingService.EXTRA_PLACE_ID, placeId)
            .putExtra(DrivingTrackingService.EXTRA_PLACE_NAME, "한강 코스")
            .putExtra(DrivingTrackingService.EXTRA_DESTINATION_LAT, DESTINATION)
            .putExtra(DrivingTrackingService.EXTRA_DESTINATION_LNG, LNG)
            .putExtra(DrivingTrackingService.EXTRA_PLANNED_DISTANCE_METERS, 1_000)

    private fun send(intent: Intent) {
        service.onStartCommand(intent, 0, ++startId)
    }

    private fun start(id: String, placeId: Long = 1) = send(startIntent(id, placeId))

    private fun startTracking(id: String, placeId: Long = 1) {
        start(id, placeId)
        awaitTracking(id)
    }

    private fun awaitTracking(id: String) =
        await { driving.calls.contains("start:$id") && locations.subscriptionCount.value > 0 }

    private fun stop(id: String) = send(
        Intent(context, DrivingTrackingService::class.java).setAction(DrivingTrackingService.ACTION_STOP)
            .putExtra(DrivingTrackingService.EXTRA_SESSION_ID, id),
    )

    private fun emit(lat: Double, accuracy: Float = 5f) {
        elapsed += 1_000
        check(
            locations.tryEmit(
                Location("test").apply {
                    latitude = lat
                    longitude = LNG
                    this.accuracy = accuracy
                    elapsedRealtimeNanos = elapsed * 1_000_000
                },
            ),
        )
    }

    private fun arrive() = repeat(2) { emit(DESTINATION) }

    /** 시스템이 진행 알림을 늦게 지우는 상황. 같은 번호의 알림이 계속 보인다. */
    private fun holdNotification() = manager.notify(
        "제거 지연",
        ONGOING,
        Notification.Builder(context, DrivingNotificationFactory.ONGOING_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).build(),
    )

    private fun current(id: Int): Notification? =
        manager.activeNotifications.firstOrNull { it.id == id && it.tag == null }?.notification

    private fun title(id: Int): String? = current(id)?.extras?.getString(Notification.EXTRA_TITLE)

    private fun promoted(): Boolean =
        androidx.core.app.NotificationCompat.isRequestPromotedOngoing(checkNotNull(current(ONGOING)))

    private fun assertRunning() = assertFalse("추적이 계속되어야 한다", shadowOf(service).isStoppedBySelf)

    private fun assertStopped() = await { shadowOf(service).isStoppedBySelf }

    private fun idle(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            if (System.nanoTime() > end) throw AssertionError("5초 안에 바뀌지 않았다: ${driving.calls}")
            Thread.sleep(5)
        }
    }

    /** 뒤늦은 변화가 없는지 볼 때 배경 작업과 메인 작업을 모두 흘려보낸다. */
    private fun settle() = repeat(20) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }

    private fun measuring(placeId: Long) = ActivePracticeSession(
        placeId = placeId,
        placeName = "한강 코스",
        placeType = com.dororong.rodi.core.domain.model.place.PlaceType.entries.first(),
        startedAt = java.time.Instant.EPOCH,
    )

    private companion object {
        const val DESTINATION = 37.5
        const val FAR = 37.6
        const val LNG = 127.0
    }
}

private class FakeDriving : DrivingSessionRepository {
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    var onStart: suspend () -> Unit = {}
    var onArrived: suspend () -> Boolean = { true }
    @Volatile var lastProgress = 0.0
    override val session: Flow<DrivingSession?> = MutableStateFlow(null)
    override suspend fun start(session: DrivingSession) { calls += "start:${session.id}"; onStart() }
    override suspend fun updateProgress(sessionId: String, traveledDistanceMeters: Double) {
        lastProgress = traveledDistanceMeters
        calls += "progress:$sessionId"
    }
    override suspend fun markArrived(
        sessionId: String,
        arrivedAtEpochMillis: Long,
        traveledDistanceMeters: Double,
    ): Boolean { calls += "arrived:$sessionId"; return onArrived() }
    override suspend fun clear(sessionId: String) { calls += "clear:$sessionId" }
}

private class FakePractice : PracticeSessionRepository {
    val session = MutableStateFlow<ActivePracticeSession?>(null)
    val confirmed: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    var onConfirm: () -> Unit = {}
    override suspend fun read() = session.value
    override fun observe(): Flow<ActivePracticeSession?> = session
    override suspend fun save(session: ActivePracticeSession) { this.session.value = session }
    override suspend fun confirmArrival(placeId: Long): Boolean { onConfirm(); confirmed += placeId; return true }
    override suspend fun clear() { session.value = null }
}

private class FakeSettings(override val settings: Flow<LiveUpdateSettings>) : LiveUpdateRepository {
    override suspend fun setEnabled(enabled: Boolean) = Unit
}
