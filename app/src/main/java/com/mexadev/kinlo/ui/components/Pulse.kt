// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.mexadev.kinlo.ui.theme.KinloMotion
import kotlin.math.exp
import kotlin.math.max

// El Latido: un solo reloj para todo lo que late, así nada se desincroniza. Se lee dentro de las
// fases de dibujo para que latir no recomponga la pantalla.
@Stable
class Pulse(private val millis: State<Float>) {
    // Avance del ciclo, de 0 a 1.
    val phase: Float get() = millis.value / KinloMotion.BEAT_PERIOD

    // Fuerza del latido, de 0 a 1: un golpe y uno más suave 200 ms después (lub-dub).
    val beat: Float
        get() {
            val t = millis.value
            val second = KinloMotion.SECOND_BEAT + FIRST_BEAT_AT
            val lub = bump(t, FIRST_BEAT_AT, FIRST_WIDTH)
            val dub = SECOND_STRENGTH * bump(t, second, SECOND_WIDTH)
            return max(lub, dub)
        }

    private fun bump(time: Float, center: Float, width: Float): Float {
        val x = (time - center) / width
        return exp(-x * x)
    }

    private companion object {
        const val FIRST_BEAT_AT = 70f
        const val FIRST_WIDTH = 48f
        const val SECOND_WIDTH = 60f
        const val SECOND_STRENGTH = 0.6f
    }
}

val LocalPulse = staticCompositionLocalOf { Pulse(mutableFloatStateOf(0f)) }

@Composable
fun ProvidePulse(content: @Composable () -> Unit) {
    val transition = rememberInfiniteTransition(label = "latido")
    val millis = transition.animateFloat(
        initialValue = 0f,
        targetValue = KinloMotion.BEAT_PERIOD.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(KinloMotion.BEAT_PERIOD, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "latido-ms",
    )
    val pulse = remember(millis) { Pulse(millis) }
    CompositionLocalProvider(LocalPulse provides pulse, content = content)
}
