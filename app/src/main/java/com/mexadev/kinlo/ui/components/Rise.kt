// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloSize

private const val EXIT_FACTOR = 0.7f
private const val RISE_EXTRA_MS = 160

// Entrada escalonada: aparece subiendo 8 dp, 50 ms después del elemento anterior. Al salir lo
// hace más rápido y sin escalonar.
@Composable
fun Rise(
    index: Int,
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    val transition = rememberTransition(state, label = "rise")
    val delay = index * KinloMotion.STAGGER
    val exit = (KinloMotion.SHORT * EXIT_FACTOR).toInt()
    val alpha = transition.animateFloat(
        transitionSpec = {
            if (targetState) tween(KinloMotion.MEDIUM, delay, KinloMotion.Out) else tween(exit)
        },
        label = "rise-alpha",
    ) { shown -> if (shown) 1f else 0f }
    val lift = transition.animateFloat(
        transitionSpec = {
            val duration = KinloMotion.MEDIUM + RISE_EXTRA_MS
            if (targetState) tween(duration, delay, KinloMotion.Out) else tween(exit)
        },
        label = "rise-lift",
    ) { shown -> if (shown) 0f else 1f }
    Box(
        modifier.graphicsLayer {
            this.alpha = alpha.value
            translationY = lift.value * KinloSize.rise.toPx()
        },
    ) { content() }
}
