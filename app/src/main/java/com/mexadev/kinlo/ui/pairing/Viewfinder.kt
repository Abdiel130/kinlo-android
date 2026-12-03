// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.pairing

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.mexadev.kinlo.ui.components.Label
import com.mexadev.kinlo.ui.components.LinkRings
import com.mexadev.kinlo.ui.components.LocalPulse
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloRadius
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing
import kotlin.math.exp
import kotlin.math.hypot

// Proporciones del visor, relativas a su lado.
private const val LOCK_SIZE = 0.5f
private const val RINGS_WIDTH = 0.62f
private const val RINGS_HEIGHT = 0.3f
private const val RINGS_START = 0.16f
private const val NAME_OFFSET = 0.2f
// Forma del ojo del QR, relativa a su lado (7 módulos).
private const val EYE_STROKE = 1f / 7f
private const val EYE_RADIUS = 0.34f
private const val EYE_CORE = 3f / 7f
private const val EYE_CORE_RADIUS = 0.16f
private const val EYE_ALPHA = 0.9f
// Rejilla y ondas.
private const val GRID_ALPHA = 0.26f
// Sobre la imagen de la cámara la rejilla se atenúa: guía sin tapar el código.
private const val CAMERA_GRID = 0.45f
private const val WAVE_BAND = 22f
private const val WAVE_REACH = 1.15f
private const val SECOND_WAVE = 0.6f
private const val DOT_GROWTH = 0.9f
// Respiración de los anillos mientras se vinculan.
private const val SEEK_SPREAD = 0.72f
private const val SEEK_SWING = 0.14f
private const val LOCK_DAMPING = 0.55f
private const val LOCK_STIFFNESS = 320f
private const val LINK_DAMPING = 0.42f
private const val LINK_STIFFNESS = 220f
private const val IRIS_DELAY = 260
private const val FLASH_DELAY = 300
private const val FLASH_MS = 1000
private const val FLASH_REACH = 1.5f
private const val FLASH_STROKE = 1.5f

// El visor de la cámara. Mientras busca, la imagen de la cámara queda bajo una rejilla de puntos
// que late con ondas desde el centro, y los tres ojos del QR marcan las esquinas. Al detectar el
// código, los ojos se cierran sobre él, el centro se abre en tinta y de ahí salen los anillos que
// buscan a la PC. Sin cámara (o sin permiso), el visor muestra la pista y se puede tocar.
@Composable
fun Viewfinder(
    phase: PairingPhase,
    pcName: String,
    hint: String?,
    onTap: (() -> Unit)?,
    modifier: Modifier = Modifier,
    camera: (@Composable () -> Unit)? = null,
) {
    val colors = Kinlo.colors
    val pulse = LocalPulse.current
    val transition = updateTransition(phase, label = "viewfinder")
    val lock = transition.animateFloat(
        transitionSpec = { spring(LOCK_DAMPING, LOCK_STIFFNESS) },
        label = "lock",
    ) { if (it == PairingPhase.SCANNING) 0f else 1f }
    val iris = transition.animateFloat(
        transitionSpec = { tween(KinloMotion.MORPH, IRIS_DELAY, KinloMotion.OpenUp) },
        label = "iris",
    ) { if (it == PairingPhase.SCANNING) 0f else 1f }
    val grow = transition.animateFloat(
        transitionSpec = { tween(KinloMotion.MORPH, IRIS_DELAY, KinloMotion.OpenUp) },
        label = "grow",
    ) { if (it == PairingPhase.SCANNING) 0f else 1f }
    val seek = transition.animateFloat(
        transitionSpec = {
            when (targetState) {
                PairingPhase.LINKED -> spring(LINK_DAMPING, LINK_STIFFNESS)
                else -> tween(KinloMotion.EXPAND + KinloMotion.SHORT, IRIS_DELAY, KinloMotion.Out)
            }
        },
        label = "seek",
    ) { if (it == PairingPhase.LINKING) SEEK_SPREAD else 0f }
    val breath = transition.animateFloat(
        transitionSpec = {
            val delay = if (targetState == PairingPhase.LINKING) KinloMotion.EXPAND else 0
            tween(KinloMotion.MEDIUM, delay)
        },
        label = "breath",
    ) { if (it == PairingPhase.LINKING) 1f else 0f }
    val flash = transition.animateFloat(
        transitionSpec = { tween(FLASH_MS, FLASH_DELAY, KinloMotion.Out) },
        label = "flash",
    ) { if (it == PairingPhase.LINKED) 1f else 0f }
    val scanning = transition.animateFloat(
        transitionSpec = { tween(KinloMotion.SHORT) },
        label = "scanning",
    ) { if (it == PairingPhase.SCANNING) 1f else 0f }

    val shape = RoundedCornerShape(KinloRadius.viewport)
    BoxWithConstraints(
        modifier
            .clip(shape)
            .background(colors.surface)
            .border(KinloSize.hairline, colors.hairline, shape)
            .clickable(
                enabled = phase == PairingPhase.SCANNING && onTap != null,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onTap?.invoke() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val side = maxWidth
        val gridColor = colors.textLo
        val mint = colors.mintSignal
        val eyeColor = colors.textHi
        if (camera != null) {
            // La cámara se apaga a tinta en cuanto el código queda fijo.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = scanning.value }) { camera() }
        }
        val gridStrength = if (camera != null) CAMERA_GRID else 1f
        Canvas(Modifier.fillMaxSize()) {
            drawGrid(gridColor, mint, pulse.phase, scanning.value * gridStrength)
            drawEyes(lerp(eyeColor.copy(alpha = EYE_ALPHA), mint, lock.value), lock.value)
            drawIris(colors.island, iris.value)
            drawFlash(mint, flash.value)
        }
        LinkRings(
            modifier = Modifier
                .size(side * RINGS_WIDTH, side * RINGS_HEIGHT)
                .graphicsLayer {
                    val scale = RINGS_START + (1 - RINGS_START) * grow.value
                    scaleX = scale
                    scaleY = scale
                    alpha = if (iris.value > 0f) 1f else 0f
                },
            spread = { seek.value + SEEK_SWING * breath.value * (1 - pulse.beat) },
            gapColor = colors.island,
            stroke = KinloSize.ringStrokeLarge,
        )
        Label(
            text = pcName,
            color = colors.onIslandMid,
            modifier = Modifier
                .offset(y = side * NAME_OFFSET)
                .graphicsLayer { alpha = grow.value },
        )
        if (hint != null) {
            // Al centro y no abajo: abajo choca con el ojo de la esquina en pantallas angostas, y
            // el centro es justo donde se toca.
            Label(
                text = hint,
                color = colors.textMid,
                modifier = Modifier.graphicsLayer { alpha = scanning.value },
            )
        }
    }
}

// Rejilla de puntos: cada golpe del Latido manda una onda menta desde el centro.
private fun DrawScope.drawGrid(base: Color, wave: Color, phase: Float, strength: Float) {
    if (strength <= 0f) return
    val step = KinloSize.gridStep.toPx()
    val dot = KinloSize.gridDot.toPx() / 2
    val reach = hypot(size.width, size.height) / 2 * WAVE_REACH
    val first = phase
    val second = (phase - KinloMotion.SECOND_BEAT.toFloat() / KinloMotion.BEAT_PERIOD + 1f) % 1f
    val band = WAVE_BAND.dp.toPx()
    val center = Offset(size.width / 2, size.height / 2)
    val columns = (size.width / step).toInt()
    val rows = (size.height / step).toInt()
    val startX = (size.width - (columns - 1) * step) / 2
    val startY = (size.height - (rows - 1) * step) / 2
    for (row in 0 until rows) {
        for (column in 0 until columns) {
            val point = Offset(startX + column * step, startY + row * step)
            val distance = (point - center).getDistance()
            val glow = maxOf(
                waveAt(distance, first, reach, band),
                SECOND_WAVE * waveAt(distance, second, reach, band),
            )
            drawCircle(
                color = lerp(base.copy(alpha = GRID_ALPHA), wave, glow),
                radius = dot * (1 + DOT_GROWTH * glow),
                center = point,
                alpha = strength,
            )
        }
    }
}

private fun waveAt(distance: Float, phase: Float, reach: Float, band: Float): Float {
    val x = (distance - phase * reach) / band
    return exp(-x * x) * (1 - phase)
}

// Los tres ojos del QR: de las esquinas del visor a un cuadro cerrado sobre el código.
private fun DrawScope.drawEyes(color: Color, lock: Float) {
    val eye = KinloSize.eye.toPx()
    val inset = KinloSpacing.s5.toPx()
    val locked = size.minDimension * LOCK_SIZE
    val lockLeft = (size.width - locked) / 2
    val lockTop = (size.height - locked) / 2
    val open = listOf(
        Offset(inset, inset),
        Offset(size.width - inset - eye, inset),
        Offset(inset, size.height - inset - eye),
    )
    val closed = listOf(
        Offset(lockLeft, lockTop),
        Offset(lockLeft + locked - eye, lockTop),
        Offset(lockLeft, lockTop + locked - eye),
    )
    open.zip(closed).forEach { (from, to) -> drawEye(from + (to - from) * lock, eye, color) }
}

private fun DrawScope.drawEye(topLeft: Offset, side: Float, color: Color) {
    val stroke = side * EYE_STROKE
    drawRoundRect(
        color = color,
        topLeft = topLeft + Offset(stroke / 2, stroke / 2),
        size = Size(side - stroke, side - stroke),
        cornerRadius = CornerRadius(side * EYE_RADIUS),
        style = Stroke(stroke),
    )
    val core = side * EYE_CORE
    val offset = (side - core) / 2
    drawRoundRect(
        color = color,
        topLeft = topLeft + Offset(offset, offset),
        size = Size(core, core),
        cornerRadius = CornerRadius(side * EYE_CORE_RADIUS),
    )
}

// El centro se abre en tinta hasta cubrir el visor.
private fun DrawScope.drawIris(color: Color, progress: Float) {
    if (progress <= 0f) return
    val full = size.maxDimension + KinloSpacing.s2.toPx()
    val side = full * progress
    drawRoundRect(
        color = color,
        topLeft = Offset((size.width - side) / 2, (size.height - side) / 2),
        size = Size(side, side),
        // De la esquina del ojo del QR a la del visor.
        cornerRadius = CornerRadius(
            KinloRadius.viewport.toPx() * progress + side * (1 - progress) * EYE_RADIUS,
        ),
    )
}

// Destello menta al entrelazarse.
private fun DrawScope.drawFlash(color: Color, progress: Float) {
    if (progress <= 0f || progress >= 1f) return
    drawCircle(
        color = color.copy(alpha = (1 - progress)),
        radius = size.minDimension / 2 * FLASH_REACH * progress,
        style = Stroke(KinloSize.hairline.toPx() * FLASH_STROKE),
    )
}
