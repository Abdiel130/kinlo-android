// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing

// Botón de la identidad: píldora con borde fino y etiqueta mono. `strong` la rellena de tinta.
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    color: Color = Kinlo.colors.textMid,
    strong: Boolean = false,
) {
    val colors = Kinlo.colors
    val fill = if (strong) colors.textHi else Color.Transparent
    val ink = if (strong) colors.bg else color
    Row(
        modifier = modifier
            .height(KinloSize.pill)
            .clip(CircleShape)
            .background(fill)
            .border(KinloSize.hairline, if (strong) fill else colors.hairline, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = KinloSpacing.s4),
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(KinloSize.icon),
            )
        }
        Label(text, color = ink)
    }
}

// Interruptor de la identidad: el pulgar es papel sobre tinta y se vuelve menta al encender.
@Composable
fun KinloSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = Kinlo.colors
    val track by animateColorAsState(
        targetValue = if (checked) colors.mint.copy(alpha = TRACK_ON) else colors.surfaceRaised,
        animationSpec = tween(KinloMotion.SHORT),
        label = "switch-track",
    )
    val edge by animateColorAsState(
        targetValue = if (checked) colors.mint.copy(alpha = EDGE_ON) else colors.hairline,
        animationSpec = tween(KinloMotion.SHORT),
        label = "switch-edge",
    )
    val thumb by animateColorAsState(
        targetValue = if (checked) colors.mint else colors.textLo,
        animationSpec = tween(KinloMotion.SHORT),
        label = "switch-thumb",
    )
    val travel by animateDpAsState(
        targetValue = if (checked) KinloSize.switchTravel else KinloSize.none,
        animationSpec = KinloMotion.snap(),
        label = "switch-travel",
    )
    Box(
        modifier = modifier
            .width(KinloSize.switchWidth)
            .height(KinloSize.switchHeight)
            .clip(CircleShape)
            .background(track)
            .border(KinloSize.hairline, edge, CircleShape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(KinloSize.switchInset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = travel)
                .size(KinloSize.switchKnob)
                .clip(CircleShape)
                .background(thumb),
        )
    }
}

private const val TRACK_ON = 0.22f
private const val EDGE_ON = 0.45f
