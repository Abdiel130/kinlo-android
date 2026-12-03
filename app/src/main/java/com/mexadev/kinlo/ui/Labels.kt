// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mexadev.kinlo.R
import com.mexadev.kinlo.domain.pairing.Platform

@Composable
fun platformLabel(platform: Platform): String = stringResource(
    when (platform) {
        Platform.LINUX -> R.string.platform_linux
        Platform.WINDOWS -> R.string.platform_windows
        Platform.ANDROID -> R.string.platform_android
    },
)

@DrawableRes
fun platformIcon(platform: Platform): Int = when (platform) {
    Platform.ANDROID -> R.drawable.ic_phone
    Platform.LINUX, Platform.WINDOWS -> R.drawable.ic_monitor
}
