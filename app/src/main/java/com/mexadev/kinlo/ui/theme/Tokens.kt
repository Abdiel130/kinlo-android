// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.dp

// Escala de espacio compartida con escritorio: 4, 8, 12, 16, 20, 24, 32, 40, 56, 72.
object KinloSpacing {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 20.dp
    val s6 = 24.dp
    val s7 = 32.dp
    val s8 = 40.dp
    val s9 = 56.dp
    val s10 = 72.dp
}

object KinloRadius {
    val chip = 10.dp
    val tile = 20.dp
    val card = 28.dp
    val viewport = 36.dp
}

object KinloSize {
    val none = 0.dp
    val hairline = 1.dp
    val islandCompact = 40.dp
    val islandTall = 58.dp
    val islandGap = 8.dp
    val dot = 7.dp
    val badge = 34.dp
    val badgeIcon = 17.dp
    val icon = 14.dp
    val stepDot = 26.dp
    val pill = 36.dp
    val ringStroke = 2.dp
    val ringStrokeLarge = 3.dp
    val islandRingsWidth = 36.dp
    val islandRingsHeight = 20.dp
    val heroRingsWidth = 92.dp
    val heroRingsHeight = 52.dp
    val eye = 38.dp
    val gridStep = 14.dp
    val gridDot = 1.6.dp
    val rise = 8.dp
    val glow = 28.dp
    // Interruptor: las mismas medidas que en escritorio.
    val switchWidth = 38.dp
    val switchHeight = 22.dp
    val switchInset = 3.dp
    val switchKnob = 16.dp
    val switchTravel = 16.dp
}

// Movimiento: mismas duraciones y curvas que escritorio.
object KinloMotion {
    const val MICRO = 120
    const val SHORT = 220
    const val MEDIUM = 380
    const val MORPH = 560
    const val EXPAND = 720
    const val STAGGER = 50
    const val CONTENT_DELAY = 210
    const val EXIT = 90

    // Ciclo del Latido: golpe, segundo golpe a 200 ms con 60 % de fuerza y reposo.
    const val BEAT_PERIOD = 1400
    const val SECOND_BEAT = 200

    val Out = CubicBezierEasing(0.2f, 0.9f, 0.1f, 1f)
    val InOut = CubicBezierEasing(0.7f, 0f, 0.2f, 1f)
    val OpenUp = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    // La Isla cambia de forma con un resorte que se pasa un poco y regresa.
    fun <T> morph() = spring<T>(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow)
    fun <T> snap() = spring<T>(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)
}
