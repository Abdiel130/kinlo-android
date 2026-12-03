// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloSize

private const val HALO_BOX = 2.75f
private const val HALO_GROWTH = 1.6f
private const val HALO_ALPHA = 0.28f
private const val CORE_GROWTH = 0.18f

// El punto de presencia. Late solo mientras `alive`; si no, se queda quieto.
@Composable
fun HeartbeatDot(
    modifier: Modifier = Modifier,
    alive: Boolean = true,
    color: Color = Kinlo.colors.mintSignal,
    size: Dp = KinloSize.dot,
) {
    val pulse = LocalPulse.current
    Canvas(modifier.size(size * HALO_BOX)) {
        val beat = if (alive) pulse.beat else 0f
        val radius = size.toPx() / 2
        drawCircle(color.copy(alpha = HALO_ALPHA * beat), radius * (1 + HALO_GROWTH * beat))
        drawCircle(color, radius * (1 + CORE_GROWTH * beat))
    }
}
