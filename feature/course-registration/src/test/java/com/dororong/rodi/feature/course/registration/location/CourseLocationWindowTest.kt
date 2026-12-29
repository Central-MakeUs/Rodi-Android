package com.dororong.rodi.feature.course.registration.location

import android.Manifest
import android.content.Context
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.location.*
import com.google.android.gms.tasks.Tasks
import io.mockk.*
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CourseLocationWindowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val client = mockk<FusedLocationProviderClient>(relaxed = true)
    private val active = slot<LocationCallback>()
    private fun fix(age: Long, lat: Double = 35.1, lng: Double = 129.3) = Location("fixture").apply {
        latitude = lat
        longitude = lng
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - age * 1_000_000
        time = System.currentTimeMillis() - age
    }

    @Before
    fun setup() {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(3))
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        mockkStatic(LocationServices::class)
        every { LocationServices.getFusedLocationProviderClient(any<Context>()) } returns client
        every { client.requestLocationUpdates(any<LocationRequest>(), capture(active), any<Looper>()) } returns Tasks.forResult(null)
        every { client.removeLocationUpdates(any<LocationCallback>()) } returns Tasks.forResult(null)
    }

    @After
    fun close() { unmockkStatic(LocationServices::class) }

    @Test
    fun `권한이 없으면 캐시와 구독을 요청하지 않는다`() = runTest {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        assertNull(app.awaitRegistrationCurrentLocation(100))
        assertTrue(app.registrationCurrentLocationUpdates().toList().isEmpty())
        verify(exactly = 0) { client.lastLocation }
        verify(exactly = 0) { client.requestLocationUpdates(any<LocationRequest>(), any<LocationCallback>(), any<Looper>()) }
    }

    @Test
    fun `유효한 좌표는 캐시에서 받고 만료되거나 미래인 위치는 시간 초과 후 구독을 해제한다`() = runTest {
        val samples = listOf(
            fix(0) to true,
            fix(119000).apply { time = 0 } to true,
            fix(121000) to false,
            fix(-10000) to false,
            fix(1000).apply { elapsedRealtimeNanos = 0 } to true,
            fix(121000).apply { elapsedRealtimeNanos = 0 } to false,
            fix(0, -90.0, -180.0) to true,
            fix(0, 90.0, 180.0) to true,
            fix(0, -91.0, 127.0) to false,
            fix(0, 91.0, 127.0) to false,
            fix(0, 37.0, 181.0) to false,
            fix(0, 37.0, -181.0) to false,
        )
        for ((point, valid) in samples) {
            every { client.lastLocation } returns Tasks.forResult(point)
            val pending = async { app.awaitRegistrationCurrentLocation(100) }
            testScheduler.runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
            val result = pending.await()
            if (valid) {
                assertNotNull(result)
                assertEquals(point.latitude, result!!.lat, 1e-6)
                assertEquals(point.longitude, result.lng, 1e-6)
            } else assertNull(result)
            verify(exactly = 1) { client.removeLocationUpdates(active.captured) }
        }
    }

    @Test
    fun `빈 실시간 콜백은 무시하고 유효한 마지막 위치만 전달한다`() = runTest {
        every { client.lastLocation } returns Tasks.forResult<Location>(null)
        val result = async { app.awaitRegistrationCurrentLocation(1000) }
        testScheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        val callback = active.captured
        callback.onLocationResult(LocationResult.create(emptyList()))
        testScheduler.runCurrent()
        assertFalse(result.isCompleted)
        callback.onLocationResult(LocationResult.create(listOf(fix(0), fix(0, 37.1, 127.2))))
        val last = result.await()
        assertEquals(37.1, last!!.lat, 1e-6)
        assertEquals(127.2, last.lng, 1e-6)
        verify(exactly = 1) { client.removeLocationUpdates(callback) }
    }
}
