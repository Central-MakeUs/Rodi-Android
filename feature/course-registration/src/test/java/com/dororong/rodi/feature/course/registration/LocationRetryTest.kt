package com.dororong.rodi.feature.course.registration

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
import android.Manifest
import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import com.dororong.rodi.core.domain.model.course.GeoPoint
import com.dororong.rodi.feature.course.registration.components.CourseRegistrationCurrentLocationButton
import com.dororong.rodi.feature.course.registration.location.awaitRegistrationCurrentLocation
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class LocationRetryTest {
    @get:Rule val ui = createComposeRule()
    private val pending = CompletableDeferred<GeoPoint?>()
    private val events = mutableListOf<CourseRegistrationIntent>()
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private val source = "com.dororong.rodi.feature.course.registration.location.CourseRegistrationLocationSourceKt"
    private fun tap(label: String) = ui.onNodeWithContentDescription(label).performClick()

    @Test
    fun `초기 위치 요청을 거절해도 수동으로 대략 위치만 허용하면 조회하며 중복 탭은 무시한다`() {
        shadowOf(app).denyPermissions(fine, coarse)
        val automatic = mutableStateOf(true)
        val requests = mutableListOf<Set<String>>()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
                ) {
                    requests.add((input as Array<*>).map { it as String }.toSet())
                    val approximate = requests.size == 2
                    if (approximate) shadowOf(app).grantPermissions(coarse)
                    dispatchResult(requestCode, mapOf(fine to false, coarse to approximate))
                }
            }
        }
        mockkStatic(source)
        try {
            coEvery { any<Context>().awaitRegistrationCurrentLocation(any()) } coAnswers { pending.await() }
            ui.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                RodiTheme {
                    CourseRegistrationCurrentLocationButton({ events.add(it) },
                        autoRequest = automatic.value, visible = !automatic.value)
                }
            } }
            ui.waitForIdle()
            ui.onNodeWithContentDescription("현재 위치").assertDoesNotExist()
            assertEquals(listOf(CourseRegistrationIntent.LocationUnavailable), events)
            automatic.value = false
            tap("현재 위치")
            tap("현재 위치 확인 중")
            val point = GeoPoint(36.8,127.2)
            ui.runOnIdle { pending.complete(point) }
            ui.onNodeWithContentDescription("현재 위치").assertIsDisplayed()
            coVerify(exactly = 1) { any<Context>().awaitRegistrationCurrentLocation(any()) }
            assertEquals(listOf(setOf(fine,coarse),setOf(fine,coarse)), requests)
            assertEquals(listOf(CourseRegistrationIntent.LocationUnavailable,
                CourseRegistrationIntent.CurrentLocationSelected(point)), events)
        } finally { unmockkStatic(source) }
    }

    @Test
    fun `위치 확인 시간 초과 뒤에는 재시도할 수 있고 이전 실패 좌표를 전달하지 않는다`() {
        shadowOf(app).grantPermissions(fine, coarse)
        val point = GeoPoint(37.4, 126.9)
        mockkStatic(source)
        try {
            coEvery { any<Context>().awaitRegistrationCurrentLocation(any()) } returns null andThen point
            ui.setContent { RodiTheme { CourseRegistrationCurrentLocationButton({ events.add(it) }) } }
            tap("현재 위치")
            ui.waitForIdle()
            tap("현재 위치")
            ui.waitForIdle()
            assertEquals(listOf(CourseRegistrationIntent.LocationUnavailable,
                CourseRegistrationIntent.CurrentLocationSelected(point)), events)
        } finally { unmockkStatic(source) }
    }
}
