// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

// Kinlo tiene identidad propia, igual en Android y en escritorio: por eso el esquema ya no sale
// del fondo de pantalla (Material You), sino de los tokens de Kinlo en claro y oscuro.
@Composable
fun KinloTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkKinloColors else LightKinloColors
    val scheme = when {
        darkTheme -> darkColorScheme(
            background = colors.bg,
            surface = colors.surface,
            onBackground = colors.textHi,
            onSurface = colors.textHi,
            primary = colors.mint,
            onPrimary = colors.ink,
            error = colors.coral,
        )
        else -> lightColorScheme(
            background = colors.bg,
            surface = colors.surface,
            onBackground = colors.textHi,
            onSurface = colors.textHi,
            primary = colors.mint,
            onPrimary = colors.paper,
            error = colors.coral,
        )
    }
    CompositionLocalProvider(
        LocalKinloColors provides colors,
        LocalKinloType provides KinloType(),
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

// Acceso corto a los tokens: `Kinlo.colors.mint`, `Kinlo.type.display`.
object Kinlo {
    val colors: KinloColors
        @Composable @ReadOnlyComposable get() = LocalKinloColors.current
    val type: KinloType
        @Composable @ReadOnlyComposable get() = LocalKinloType.current
}
