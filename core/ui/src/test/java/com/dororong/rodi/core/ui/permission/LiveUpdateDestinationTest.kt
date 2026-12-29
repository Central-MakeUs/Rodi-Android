package com.dororong.rodi.core.ui.permission

import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import android.provider.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class LiveUpdateDestinationTest {
    private val launched = mutableListOf<Intent>()
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun startActivity(intent: Intent) { launched.add(intent) }
    }
    private val pkg = context.packageName
    private val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
    private val notifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    private val promotion = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)

    @Suppress("DEPRECATION")
    private fun provide(intent: Intent) {
        val target = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                name = "FixtureSettings"
                packageName = "fixture.settings"
                applicationInfo = context.applicationInfo
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(intent, target)
    }

    @Test
    fun `제조사가 제공하는 설정에 따라 앱 상세와 알림과 실시간 업데이트 순으로 더 구체적인 대상만 연다`() {
        context.openLiveUpdateSystemSettings()
        assertTrue(launched.isEmpty())
        provide(details)
        context.openLiveUpdateSystemSettings()
        assertEquals("package:" + pkg, launched.single().dataString)
        provide(notifications)
        context.openLiveUpdateSystemSettings()
        provide(promotion)
        context.openLiveUpdateSystemSettings()
        assertEquals(listOf(details.action, notifications.action, promotion.action), launched.map { it.action })
        assertEquals(listOf(pkg,pkg), launched.drop(1).map { it.getStringExtra(Settings.EXTRA_APP_PACKAGE) })
    }

    @Test
    @Config(sdk = [35])
    fun `안드로이드 15에는 승격 화면이 등록되어 있어도 앱 알림 설정만 요청한다`() {
        provide(details)
        provide(notifications)
        provide(promotion)
        context.openLiveUpdateSystemSettings()
        assertEquals(notifications.action, launched.single().action)
        assertEquals(pkg, launched.single().getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }
}
