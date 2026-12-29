package com.dororong.rodi.feature.home.location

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
import android.hardware.*
import android.view.Display
import android.view.Surface
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.State
import io.mockk.*
import java.time.Duration
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSensorManager
import org.robolectric.shadows.ShadowSystemClock

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class HeadingLifecycleTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun `북쪽을 넘는 작은 변화는 무시하고 방향 변화와 시간이 모두 임계값에 도달해야 갱신한다`() {
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val manager = mockk<SensorManager>(relaxUnitFun = true)
        val listener = slot<SensorEventListener>()
        every { manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) } returns sensor
        every { manager.registerListener(capture(listener), sensor, SensorManager.SENSOR_DELAY_UI) } returns true
        val active = mutableStateOf(true)
        var rotation: Int? = null
        val screen = mockk<Display>()
        every { screen.rotation } answers { requireNotNull(rotation) }
        val host = object : ContextWrapper(org.robolectric.RuntimeEnvironment.getApplication()) {
            override fun getSystemService(name: String): Any? = if (name == Context.SENSOR_SERVICE) manager else super.getSystemService(name)
            override fun getDisplay(): Display? = rotation?.let { screen }
        }
        lateinit var azimuth: State<Float?>
        ui.setContent { if (active.value) CompositionLocalProvider(LocalContext provides host) { azimuth = rememberDeviceHeading() } }
        fun sample(angle: Int, waitMs: Long, expected: Int) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(waitMs))
            val event = ShadowSensorManager.createSensorEvent(4, Sensor.TYPE_ROTATION_VECTOR)
            val half = Math.toRadians(angle.toDouble()) / -2
            event.values[2] = kotlin.math.sin(half).toFloat()
            event.values[3] = kotlin.math.cos(half).toFloat()
            listener.captured.onSensorChanged(event)
            assertEquals(expected.toFloat(), azimuth.value)
        }
        ui.runOnIdle {
            assertEquals(null, azimuth.value)
            sample(358, 0, 358)
            sample(2, 250, 358)
            sample(4, 0, 4)
            sample(20, 249, 4)
            sample(20, 1, 20)
            for ((turn, expected) in listOf(Surface.ROTATION_90 to 90, Surface.ROTATION_180 to 180,
                Surface.ROTATION_270 to 270, Surface.ROTATION_0 to 0)) {
                rotation = turn
                sample(0, 250, expected)
            }
            active.value = false
        }
        ui.waitForIdle()
        verify(exactly = 1) { manager.unregisterListener(listener.captured) }
    }
}
