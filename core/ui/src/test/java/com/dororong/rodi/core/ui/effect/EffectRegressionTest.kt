package com.dororong.rodi.core.ui.effect
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class EffectRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val events = MutableSharedFlow<Int>(extraBufferCapacity = 8)

    @Test fun `같은 스트림에서 콜백만 바뀌면 새 콜백을 사용한다`() {
        val history = mutableListOf<String>()
        var label by mutableStateOf("A")
        compose.setContent {
            val captured = label
            CollectEffect(events) { history.add(captured + it) }
        }
        compose.runOnIdle {
            assertEquals(1, events.subscriptionCount.value)
            assertTrue(events.tryEmit(1))
        }
        compose.runOnIdle { label = "B" }
        compose.runOnIdle { assertTrue(events.tryEmit(2)) }
        compose.runOnIdle { assertEquals(listOf("A1","B2"), history) }
    }

    @Test fun `수집 기준을 올리면 재개 전까지 구독을 멈춘다`() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        var minimum by mutableStateOf(Lifecycle.State.STARTED)
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { CollectEffect(events, minimum) { } }
        }
        compose.runOnIdle {
            assertEquals(1, events.subscriptionCount.value)
            minimum = Lifecycle.State.RESUMED
        }
        compose.runOnIdle {
            assertEquals(0, events.subscriptionCount.value)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle {
            assertEquals(1, events.subscriptionCount.value)
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
        compose.runOnIdle { assertEquals(0, events.subscriptionCount.value) }
    }
}
