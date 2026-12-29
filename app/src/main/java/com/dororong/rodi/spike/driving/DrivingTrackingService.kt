package com.dororong.rodi.spike.driving

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.core.domain.model.driving.DrivingLocationSample
import com.dororong.rodi.core.domain.model.driving.DrivingSession
import com.dororong.rodi.core.domain.model.driving.DrivingSessionStatus
import com.dororong.rodi.core.domain.usecase.driving.DrivingProgressAccumulator
import com.dororong.rodi.core.domain.usecase.driving.EndDrivingSessionUseCase
import com.dororong.rodi.core.domain.usecase.driving.MarkDrivingArrivedUseCase
import com.dororong.rodi.core.domain.usecase.driving.RadiusArrivalPolicy
import com.dororong.rodi.core.domain.usecase.driving.RouteProgressTracker
import com.dororong.rodi.core.domain.usecase.driving.StartDrivingSessionUseCase
import com.dororong.rodi.core.domain.usecase.driving.UpdateDrivingProgressUseCase
import com.dororong.rodi.core.domain.usecase.driving.distanceTo
import com.dororong.rodi.core.domain.model.practice.isMeasuringAt
import com.dororong.rodi.core.domain.usecase.practice.ConfirmPracticeArrivalUseCase
import com.dororong.rodi.core.domain.usecase.practice.ObserveActivePracticeSessionUseCase
import com.dororong.rodi.core.domain.usecase.driving.ObserveLiveUpdateSettingsUseCase
import com.dororong.rodi.core.ui.permission.canPostPromotedNotifications
import com.dororong.rodi.feature.home.location.rawCurrentLocationUpdates
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

private const val NOTIFICATION_UPDATE_DISTANCE_METERS = 20.0
/** startForeground는 약 5초 안에 끝나야 하므로 저장된 설정을 기다리는 시간을 짧게 잡는다. */
private const val SETTINGS_READ_TIMEOUT_MILLIS = 500L
private const val NOTIFICATION_UPDATE_INTERVAL_MILLIS = 15_000L
private const val PRACTICE_OBSERVE_RETRY_DELAY_MILLIS = 1_000L
private const val NOTIFICATION_REMOVAL_TIMEOUT_MILLIS = 1_000L
private const val NOTIFICATION_REMOVAL_POLL_MILLIS = 20L

// 목적지 반경 도달을 완료 조건으로 같이 쓰되, 출발-도착이 가까운 순환/왕복 코스에서
// 출발하자마자 "도착"으로 잡히는 걸 막기 위한 안전장치. 코스 길이 자체가 짧으면 반경
// fallback을 아예 안 쓰고, 인정거리를 어느 정도 쌓은 뒤에만 허용한다.
private const val MIN_START_TO_DESTINATION_METERS_FOR_ARRIVAL_FALLBACK = 300.0
private const val MIN_RECOGNIZED_DISTANCE_METERS_FOR_ARRIVAL_FALLBACK = 50.0

@AndroidEntryPoint
internal class DrivingTrackingService : Service() {
    private sealed interface Command {
        data class Start(val session: DrivingSession) : Command
        data class Stop(val sessionId: String?) : Command
        data class Arrive(val session: DrivingSession, val traveledDistanceMeters: Double) : Command
    }

    private val commandChannel = Channel<Command>(Channel.UNLIMITED)

    @Inject lateinit var startDrivingSession: StartDrivingSessionUseCase
    @Inject lateinit var updateDrivingProgress: UpdateDrivingProgressUseCase
    @Inject lateinit var markDrivingArrived: MarkDrivingArrivedUseCase
    @Inject lateinit var endDrivingSession: EndDrivingSessionUseCase
    @Inject lateinit var confirmPracticeArrivalUseCase: ConfirmPracticeArrivalUseCase
    @Inject lateinit var observeActivePracticeSession: ObserveActivePracticeSessionUseCase
    @Inject lateinit var observeLiveUpdateSettings: ObserveLiveUpdateSettingsUseCase

    @Volatile private var isLiveUpdateEnabled = true
    @Volatile private var lastTraveledDistanceMeters = 0.0

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notificationManager by lazy { NotificationManagerCompat.from(this) }
    private var trackingJob: Job? = null
    private var trackingSessionId: String? = null
    @Volatile private var activeSession: DrivingSession? = null
    private var lastStartId = 0
    private val arrivalCompletionGate = ArrivalCompletionGate()
    @Volatile private var isFinishing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // 첫 알림은 onStartCommand에서 동기적으로 만들어진다. 수집만 걸어 두면 첫 emission 전에
        // 알림이 나가, 꺼 둔 사용자에게도 한 번은 승격을 요청하게 된다.
        isLiveUpdateEnabled = runBlocking {
            withTimeoutOrNull(SETTINGS_READ_TIMEOUT_MILLIS) { observeLiveUpdateSettings().first() }
                ?.isEnabled ?: true
        }
        serviceScope.launch {
            observeLiveUpdateSettings().collect { settings ->
                val changed = isLiveUpdateEnabled != settings.isEnabled
                isLiveUpdateEnabled = settings.isEnabled
                // 주행 중에 바꾸면 다음 위치 갱신을 기다리지 않고 바로 다시 띄운다.
                if (changed) activeSession?.let { publishOngoing(it, lastTraveledDistanceMeters) }
            }
        }
        // onStartCommand와 같은 메인 스레드에서 처리해야 세션 교체와 종료 판단 사이에 끼어들 틈이 없다.
        serviceScope.launch(Dispatchers.Main.immediate) {
            for (command in commandChannel) {
                when (command) {
                    is Command.Start -> handleStartCommand(command.session)
                    is Command.Stop -> handleStopCommand(command.sessionId)
                    is Command.Arrive -> handleArrival(command.session, command.traveledDistanceMeters)
                }
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> handleStartAction(intent)
            ACTION_STOP -> requestStop(intent.getStringExtra(EXTRA_SESSION_ID))
        }
        return START_NOT_STICKY
    }

    /**
     * startForegroundService()로 시작된 서비스는 시스템 제한 시간(약 5초) 안에
     * startForeground()를 호출해야 한다. 세션 파싱·권한 체크와 startForeground 호출을
     * 커맨드 채널의 비동기 소비자로 미루면 그 지연만으로 ForegroundServiceDidNotStartInTimeException이
     * 날 수 있어, 이 검증·승격은 onStartCommand에서 동기적으로 끝낸다.
     */
    private fun handleStartAction(intent: Intent) {
        val session = intent.toDrivingSession() ?: run {
            if (activeSession == null) stopSelf(lastStartId)
            return
        }
        if (!hasLocationPermission()) {
            if (activeSession == null) stopSelf(lastStartId)
            return
        }
        // 다른 장소로 바꾸면 이전 세션 종료가 끝나기 전에 새 시작이 도착한다. 새 시작을 버리지 않고 이전 세션을 대체한다.
        if (activeSession != null) requestStop(sessionId = null)
        activeSession = session
        arrivalCompletionGate.onSessionStarted()
        isFinishing = false
        DrivingNotificationFactory.createChannels(this)
        val notification = DrivingNotificationFactory.ongoing(this, session, 0.0, isLiveUpdateEnabled)
        try {
            ServiceCompat.startForeground(
                this,
                DrivingNotificationFactory.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (error: RuntimeException) {
            Timber.e(error, "Driving foreground service could not start.")
            activeSession = null
            stopSelf(lastStartId)
            return
        }
        logPromotionEligibility(notification)
        commandChannel.trySend(Command.Start(session))
    }

    /** 종료 대상은 요청을 받은 시점의 세션이다. 바로 뒤에 오는 새 시작과 섞이지 않게 여기서 떼어 낸다. */
    private fun requestStop(sessionId: String?) {
        val target = activeSession?.takeIf { sessionId == null || it.id == sessionId }
        if (target != null) activeSession = null
        commandChannel.trySend(Command.Stop(target?.id ?: sessionId))
    }

    override fun onDestroy() {
        trackingJob?.cancel()
        commandChannel.close()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun handleStartCommand(session: DrivingSession) {
        if (activeSession?.id != session.id) return
        try {
            startDrivingSession(session)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Timber.e(error, "Driving tracking stopped unexpectedly.")
            finishSession(session.id)
            return
        }
        if (activeSession?.id != session.id) {
            finishSession(session.id)
            return
        }
        trackingJob?.cancel()
        trackingSessionId = session.id
        trackingJob = serviceScope.launch {
            launch { stopWhenPracticeEnds(session) }
            try {
                collectLocations(session)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                Timber.e(error, "Driving tracking stopped unexpectedly.")
                commandChannel.trySend(Command.Stop(session.id))
            }
        }
    }

    /**
     * 연습 측정이 끝나면(방문 기록·중단·다른 장소·로그아웃) 추적도 끝낸다. 측정 종료를 commit하는 쪽이
     * 화면을 떠나 있어도 추적이 남지 않게, 화면 명령이 아니라 저장된 연습 세션을 기준으로 한다.
     * 연습 세션 없이 시작된 추적은 이 규칙의 대상이 아니다.
     */
    private suspend fun stopWhenPracticeEnds(session: DrivingSession) {
        val practice = observeActivePracticeSession().retryWhen { error, _ ->
            if (error !is IOException) return@retryWhen false
            delay(PRACTICE_OBSERVE_RETRY_DELAY_MILLIS)
            true
        }
        try {
            if (!practice.first().isMeasuringAt(session.placeId)) return
            practice.first { !it.isMeasuringAt(session.placeId) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Timber.e(error, "Practice session could not be observed; keeping driving tracking.")
            return
        }
        commandChannel.trySend(Command.Stop(session.id))
    }

    private suspend fun collectLocations(session: DrivingSession) {
        val requiredDistanceMeters = session.requiredDistanceMeters
        if (session.courseRoute.size >= 2 && requiredDistanceMeters != null && requiredDistanceMeters > 0) {
            collectLocationsWithRouteProgress(session, session.courseRoute)
        } else {
            collectLocationsWithLegacyModel(session)
        }
    }

    private suspend fun collectLocationsWithRouteProgress(
        session: DrivingSession,
        route: List<GeoPoint>,
    ) {
        val tracker = RouteProgressTracker(
            route = route,
            requiredDistanceMeters = session.requiredDistanceMeters ?: 0,
        )
        val destinationArrivalPolicy = RadiusArrivalPolicy()
        val startToDestinationMeters = route.first().distanceTo(session.destination)
        val destinationFallbackEnabled =
            startToDestinationMeters >= MIN_START_TO_DESTINATION_METERS_FOR_ARRIVAL_FALLBACK
        var consecutiveDestinationMatches = 0
        var lastPublishedDistance = 0.0
        var lastPublishedAt = SystemClock.elapsedRealtime()
        rawCurrentLocationUpdates().collect { location ->
            if (isFinishing || activeSession?.id != session.id) return@collect
            if (!canKeepTrackingVisible()) {
                commandChannel.trySend(Command.Stop(session.id))
                return@collect
            }
            val sample = location.toDrivingLocationSample()
            val progress = tracker.add(sample)
            var hasArrived = progress.isComplete
            if (
                !hasArrived &&
                destinationFallbackEnabled &&
                progress.recognizedDistanceMeters >= MIN_RECOGNIZED_DISTANCE_METERS_FOR_ARRIVAL_FALLBACK
            ) {
                val destinationArrival = destinationArrivalPolicy.evaluate(
                    sample = sample,
                    destination = session.destination,
                    previousConsecutiveMatches = consecutiveDestinationMatches,
                )
                consecutiveDestinationMatches = destinationArrival.consecutiveMatches
                hasArrived = destinationArrival.hasArrived
            }
            if (hasArrived) {
                commandChannel.trySend(Command.Arrive(session, progress.recognizedDistanceMeters))
                currentCoroutineContext().cancel()
                return@collect
            }
            val now = SystemClock.elapsedRealtime()
            if (
                progress.recognizedDistanceMeters - lastPublishedDistance >= NOTIFICATION_UPDATE_DISTANCE_METERS ||
                now - lastPublishedAt >= NOTIFICATION_UPDATE_INTERVAL_MILLIS
            ) {
                updateDrivingProgress(session.id, progress.recognizedDistanceMeters)
                publishOngoing(session, progress.recognizedDistanceMeters)
                lastPublishedDistance = progress.recognizedDistanceMeters
                lastPublishedAt = now
            }
        }
    }

    private suspend fun collectLocationsWithLegacyModel(session: DrivingSession) {
        val arrivalPolicy = RadiusArrivalPolicy()
        val progressAccumulator = DrivingProgressAccumulator()
        var consecutiveMatches = 0
        var lastPublishedDistance = 0.0
        var lastPublishedAt = SystemClock.elapsedRealtime()
        rawCurrentLocationUpdates().collect { location ->
            if (isFinishing || activeSession?.id != session.id) return@collect
            if (!canKeepTrackingVisible()) {
                commandChannel.trySend(Command.Stop(session.id))
                return@collect
            }
            val sample = location.toDrivingLocationSample()
            val traveledDistance = progressAccumulator.add(sample)
            val arrival = arrivalPolicy.evaluate(
                sample = sample,
                destination = session.destination,
                previousConsecutiveMatches = consecutiveMatches,
            )
            consecutiveMatches = arrival.consecutiveMatches
            if (arrival.hasArrived) {
                commandChannel.trySend(Command.Arrive(session, traveledDistance))
                currentCoroutineContext().cancel()
                return@collect
            }
            val now = SystemClock.elapsedRealtime()
            if (
                traveledDistance - lastPublishedDistance >= NOTIFICATION_UPDATE_DISTANCE_METERS ||
                now - lastPublishedAt >= NOTIFICATION_UPDATE_INTERVAL_MILLIS
            ) {
                updateDrivingProgress(session.id, traveledDistance)
                publishOngoing(session, traveledDistance)
                lastPublishedDistance = traveledDistance
                lastPublishedAt = now
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleArrival(
        session: DrivingSession,
        traveledDistanceMeters: Double,
    ) {
        if (isFinishing || activeSession?.id != session.id) return
        isFinishing = true
        val arrivedAt = System.currentTimeMillis()
        val transitioned = runCatching {
            markDrivingArrived(session.id, arrivedAt, traveledDistanceMeters)
        }.getOrElse { error ->
            Timber.e(error, "Driving arrival could not be persisted.")
            // 위치 수집은 도착 감지 때 이미 멈췄다. 남겨 두면 알림만 남고 끝낼 주체가 없다.
            finishSession(session.id)
            return
        }
        if (!transitioned) {
            finishSession(session.id)
            return
        }
        if (activeSession?.id != session.id) return
        confirmPracticeArrival(session.placeId)
        val arrivedSession = session.copy(
            arrivedAtEpochMillis = arrivedAt,
            traveledDistanceMeters = traveledDistanceMeters,
            status = DrivingSessionStatus.ARRIVED,
        )
        if (activeSession?.id != session.id) return
        val completion = arrivalCompletionGate.capture(lastStartId)
        activeSession = null
        cancelTracking(session.id)
        stopForeground(STOP_FOREGROUND_REMOVE)
        val removed = awaitNotificationRemoved(DrivingNotificationFactory.NOTIFICATION_ID)
        // await 중 새 세션이 시작되면 이전 완료 알림과 stopSelf가 그 세션을 덮으면 안 된다.
        if (!arrivalCompletionGate.mayFinish(completion, activeSession != null)) return
        // 제거가 끝나지 않았으면 나중에 실행될 제거가 같은 ID의 완료 알림을 지울 수 있어 다른 ID로 게시한다.
        val arrivalNotificationId = if (removed) {
            DrivingNotificationFactory.NOTIFICATION_ID
        } else {
            DrivingNotificationFactory.ARRIVAL_FALLBACK_NOTIFICATION_ID
        }
        notificationManager.notify(
            arrivalNotificationId,
            DrivingNotificationFactory.arrival(this, arrivedSession),
        )
        stopSelf(completion.startId)
    }

    /**
     * 포그라운드 알림 제거는 시스템 서버에서 비동기로 처리된다. 끝나기 전에 같은 ID로 완료 알림을 게시하면
     * 늦게 실행된 제거가 새 알림까지 지울 수 있어, 제거가 반영될 때까지 기다린 뒤 게시한다.
     * 제한 시간 안에 반영되지 않으면 false를 돌려준다.
     */
    private suspend fun awaitNotificationRemoved(notificationId: Int): Boolean =
        withTimeoutOrNull(NOTIFICATION_REMOVAL_TIMEOUT_MILLIS) {
            while (notificationManager.activeNotifications.any { it.id == notificationId }) {
                delay(NOTIFICATION_REMOVAL_POLL_MILLIS)
            }
            true
        } ?: false

    private suspend fun confirmPracticeArrival(placeId: Long) {
        try {
            confirmPracticeArrivalUseCase(placeId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Timber.e(error, "Could not confirm practice arrival on the active session.")
        }
    }

    private suspend fun handleStopCommand(sessionId: String?) {
        if (sessionId == null) {
            if (activeSession == null) stopSelf(lastStartId)
            return
        }
        finishSession(sessionId)
    }

    /** [sessionId]만 정리한다. 그 사이 새 세션이 시작됐으면 알림과 서비스는 새 세션 몫으로 남긴다. */
    private suspend fun finishSession(sessionId: String) {
        if (activeSession?.id == sessionId) activeSession = null
        cancelTracking(sessionId)
        try {
            endDrivingSession(sessionId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Timber.e(error, "Driving session could not be cleared.")
        }
        if (activeSession != null) return
        isFinishing = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager.cancel(DrivingNotificationFactory.NOTIFICATION_ID)
        stopSelf(lastStartId)
    }

    private fun cancelTracking(sessionId: String) {
        if (trackingSessionId != sessionId) return
        trackingJob?.cancel()
        trackingJob = null
        trackingSessionId = null
    }

    @SuppressLint("MissingPermission")
    private fun publishOngoing(
        session: DrivingSession,
        traveledDistanceMeters: Double,
    ) {
        lastTraveledDistanceMeters = traveledDistanceMeters
        notificationManager.notify(
            DrivingNotificationFactory.NOTIFICATION_ID,
            DrivingNotificationFactory.ongoing(this, session, traveledDistanceMeters, isLiveUpdateEnabled),
        )
    }

    private fun hasLocationPermission(): Boolean = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ).any { permission ->
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 실시간 업데이트 카드로 승격될지는 앱이 요청해도 시스템과 사용자 설정이 최종 결정한다.
     * 실기기에서 승격되지 않을 때 요청·알림 형태·사용자 허용 중 어느 조건이 빠졌는지 구분하려고 남긴다.
     */
    private fun logPromotionEligibility(notification: Notification) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
        Timber.d(
            "Driving Live Update request=%s, promotable=%s, allowed=%s",
            NotificationCompat.isRequestPromotedOngoing(notification),
            NotificationCompat.hasPromotableCharacteristics(notification),
            canPostPromotedNotifications(),
        )
    }

    private fun canKeepTrackingVisible(): Boolean {
        if (!notificationManager.areNotificationsEnabled()) return false
        val manager = getSystemService(NotificationManager::class.java)
        return manager.getNotificationChannel(DrivingNotificationFactory.ONGOING_CHANNEL_ID)
            ?.importance != NotificationManager.IMPORTANCE_NONE
    }

    companion object {
        const val ACTION_START = "com.dororong.rodi.action.START_DRIVING"
        const val ACTION_STOP = "com.dororong.rodi.action.STOP_DRIVING"
        const val ACTION_OPEN_ARRIVAL = "com.dororong.rodi.action.OPEN_DRIVING_ARRIVAL"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_PLACE_ID = "place_id"
        const val EXTRA_PLACE_NAME = "place_name"
        const val EXTRA_DESTINATION_LAT = "destination_lat"
        const val EXTRA_DESTINATION_LNG = "destination_lng"
        const val EXTRA_PLANNED_DISTANCE_METERS = "planned_distance_meters"
        const val EXTRA_COURSE_ROUTE_LAT_LNG = "course_route_lat_lng"
        const val EXTRA_REQUIRED_DISTANCE_METERS = "required_distance_meters"
    }
}

private fun Intent.toDrivingSession(): DrivingSession? {
    val sessionId = getStringExtra(DrivingTrackingService.EXTRA_SESSION_ID) ?: return null
    val placeName = getStringExtra(DrivingTrackingService.EXTRA_PLACE_NAME) ?: return null
    val placeId = getLongExtra(DrivingTrackingService.EXTRA_PLACE_ID, Long.MIN_VALUE)
    val destinationLat = numberExtra(DrivingTrackingService.EXTRA_DESTINATION_LAT) ?: return null
    val destinationLng = numberExtra(DrivingTrackingService.EXTRA_DESTINATION_LNG) ?: return null
    if (placeId == Long.MIN_VALUE) return null
    val plannedDistance = getIntExtra(
        DrivingTrackingService.EXTRA_PLANNED_DISTANCE_METERS,
        -1,
    ).takeIf { it > 0 }
    val requiredDistance = getIntExtra(
        DrivingTrackingService.EXTRA_REQUIRED_DISTANCE_METERS,
        -1,
    ).takeIf { it > 0 }
    val route = getDoubleArrayExtra(DrivingTrackingService.EXTRA_COURSE_ROUTE_LAT_LNG)
        ?.toList()
        ?.chunked(2)
        ?.mapNotNull { pair -> pair.getOrNull(0)?.let { lat -> pair.getOrNull(1)?.let { lng -> GeoPoint(lat, lng) } } }
        .orEmpty()
    return DrivingSession(
        id = sessionId,
        placeId = placeId,
        placeName = placeName,
        destination = GeoPoint(destinationLat, destinationLng),
        plannedDistanceMeters = plannedDistance,
        startedAtEpochMillis = System.currentTimeMillis(),
        arrivedAtEpochMillis = null,
        traveledDistanceMeters = 0.0,
        status = DrivingSessionStatus.ACTIVE,
        courseRoute = route,
        requiredDistanceMeters = requiredDistance,
    )
}

private fun Intent.numberExtra(key: String): Double? =
    getDoubleExtra(key, Double.NaN).takeUnless(Double::isNaN)
        ?: getStringExtra(key)?.toDoubleOrNull()

private fun Location.toDrivingLocationSample(): DrivingLocationSample = DrivingLocationSample(
    point = GeoPoint(latitude, longitude),
    accuracyMeters = accuracy,
    elapsedRealtimeMillis = elapsedRealtimeNanos / 1_000_000L,
)
