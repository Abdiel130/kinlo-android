// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloSize
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

private const val MIN_DISTANCE = 1.05f
private const val GAP_SPAN_DEG = 22f
private const val INK_SPAN_DEG = 30f
private const val GAP_EXTRA = 0.9f
private const val MIN_GAP_PX = 1.5f
private const val RAD_TO_DEG = 57.29578f

// El Eslabón: anillo menta (celular) y anillo papel (PC). Con `spread` en 0 quedan entrelazados:
// el menta pasa por encima en el cruce de arriba y la PC en el de abajo, con un corte del color
// del fondo en cada cruce para que se lea el tejido. `spread` es una lambda para poder leer el
// Latido en la fase de dibujo.
@Composable
fun LinkRings(
    modifier: Modifier = Modifier,
    spread: () -> Float = { 0f },
    phoneColor: Color = Kinlo.colors.mintSignal,
    pcColor: Color = Kinlo.colors.paper,
    gapColor: Color = Kinlo.colors.island,
    stroke: Dp = KinloSize.ringStroke,
) {
    Canvas(modifier) {
        val sw = stroke.toPx()
        val r = size.height / 2 - sw
        val dMin = r * MIN_DISTANCE
        val dMax = max(size.width - 2 * r - 2 * sw, dMin)
        val d = dMin + (dMax - dMin) * spread().coerceIn(0f, 1f)
        val cy = size.height / 2
        val left = Offset(size.width / 2 - d / 2, cy)
        val right = Offset(size.width / 2 + d / 2, cy)
        drawCircle(phoneColor, r, left, style = Stroke(sw))
        drawCircle(pcColor, r, right, style = Stroke(sw))

        val overlap = ((2 * r - sw - d) / (sw * 2)).coerceIn(0f, 1f)
        if (overlap <= 0f) return@Canvas
        val h = sqrt(max(r * r - d * d / 4, 0f))
        val topAngle = atan2(-h, d / 2) * RAD_TO_DEG
        val bottomAngle = atan2(h, -d / 2) * RAD_TO_DEG
        val gapWidth = sw + 2 * max(MIN_GAP_PX, sw * GAP_EXTRA)
        val weave = Weave(r, sw, gapWidth, overlap)
        weave.cross(this, left, topAngle, phoneColor, gapColor)
        weave.cross(this, right, bottomAngle, pcColor, gapColor)
    }
}

// Un cruce: primero un corte del color del fondo y encima el arco del anillo que pasa arriba.
private class Weave(val radius: Float, val stroke: Float, val gap: Float, val alpha: Float) {
    fun cross(scope: DrawScope, center: Offset, angle: Float, ink: Color, gapColor: Color) {
        val topLeft = Offset(center.x - radius, center.y - radius)
        val box = Size(radius * 2, radius * 2)
        scope.drawArc(
            color = gapColor,
            startAngle = angle - GAP_SPAN_DEG,
            sweepAngle = GAP_SPAN_DEG * 2,
            useCenter = false,
            topLeft = topLeft,
            size = box,
            alpha = alpha,
            style = Stroke(gap),
        )
        scope.drawArc(
            color = ink,
            startAngle = angle - INK_SPAN_DEG,
            sweepAngle = INK_SPAN_DEG * 2,
            useCenter = false,
            topLeft = topLeft,
            size = box,
            alpha = alpha,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}
