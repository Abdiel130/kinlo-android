// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Tokens de color de la identidad «Latido». La referencia compartida con escritorio vive en
// kinlo-desktop/docs/design.md: un cambio aquí se refleja allá y en ui/theme.slint.
@Immutable
data class KinloColors(
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val hairline: Color,
    val lip: Color,
    val textHi: Color,
    val textMid: Color,
    val textLo: Color,
    val mint: Color,
    val coral: Color,
    val isDark: Boolean,
) {
    // Iguales en ambos modos: la Isla es «hardware» y el papel es el color de la PC.
    val island: Color = Color(0xFF050608)
    val islandHairline: Color = Color(0x14FFFFFF)
    val onIslandHi: Color = Color(0xFFF2EFE8)
    val onIslandMid: Color = Color(0xFF8C8F99)
    val mintSignal: Color = Color(0xFF7CF5C4)
    val paper: Color = Color(0xFFF2EFE8)
    val ink: Color = Color(0xFF0B0C10)
}

val DarkKinloColors = KinloColors(
    bg = Color(0xFF0B0C10),
    surface = Color(0xFF14161C),
    surfaceRaised = Color(0xFF1C1F27),
    hairline = Color(0x12FFFFFF),
    lip = Color(0x0FFFFFFF),
    textHi = Color(0xFFF2EFE8),
    textMid = Color(0xFF9A9DA8),
    textLo = Color(0xFF5C606B),
    mint = Color(0xFF7CF5C4),
    coral = Color(0xFFFF7A66),
    isDark = true,
)

val LightKinloColors = KinloColors(
    bg = Color(0xFFF3F1EC),
    surface = Color(0xFFFBFAF7),
    surfaceRaised = Color(0xFFFFFFFF),
    hairline = Color(0x14121318),
    lip = Color(0xE6FFFFFF),
    textHi = Color(0xFF121318),
    textMid = Color(0xFF5F626C),
    textLo = Color(0xFF9A9CA4),
    mint = Color(0xFF0E9A6E),
    coral = Color(0xFFD9442E),
    isDark = false,
)

val LocalKinloColors = staticCompositionLocalOf { DarkKinloColors }
