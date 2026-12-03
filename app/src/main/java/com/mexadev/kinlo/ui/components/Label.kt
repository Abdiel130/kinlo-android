// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing

// Etiqueta técnica en mono y mayúsculas.
@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Kinlo.colors.textLo,
    singleLine: Boolean = false,
) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        style = Kinlo.type.label,
        color = color,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        softWrap = !singleLine,
        overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
    )
}

// Dato técnico con ícono: con qué te estás vinculando.
@Composable
fun Fact(@DrawableRes icon: Int, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Kinlo.colors.textLo,
            modifier = Modifier.size(KinloSize.icon),
        )
        // Siempre en una línea: si no cabe, se corta con «…» en vez de partirse letra por letra.
        Label(text, singleLine = true)
    }
}

// Fila de datos técnicos. Si no caben juntos, el siguiente baja a otra línea en vez de aplastarse
// (en un celular angosto, un nombre largo empujaba al otro dato a una letra por línea).
@Composable
fun Facts(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s6),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s2),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}
