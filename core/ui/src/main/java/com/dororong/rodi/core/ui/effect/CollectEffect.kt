package com.dororong.rodi.core.ui.effect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow

/** ViewModel의 일회성 Effect(Channel/SharedFlow)를 화면이 지정한 수명 주기 상태 이상일 때만 수집한다. */
@Composable
fun <F> CollectEffect(
    effect: Flow<F>,
    lifecycleState: Lifecycle.State = Lifecycle.State.STARTED,
    onEffect: suspend (F) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnEffect = rememberUpdatedState(onEffect)
    LaunchedEffect(effect, lifecycleOwner, lifecycleState) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(lifecycleState) {
            effect.collect { latestOnEffect.value(it) }
        }
    }
}
