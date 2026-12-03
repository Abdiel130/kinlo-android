// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.pairing

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.mexadev.kinlo.R
import com.mexadev.kinlo.domain.pairing.Device
import com.mexadev.kinlo.domain.pairing.MissReason
import com.mexadev.kinlo.ui.components.Pill
import com.mexadev.kinlo.ui.scan.QrCamera
import com.mexadev.kinlo.ui.components.Fact
import com.mexadev.kinlo.ui.components.Facts
import com.mexadev.kinlo.ui.components.Label
import com.mexadev.kinlo.ui.components.Rise
import com.mexadev.kinlo.ui.platformLabel
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing

// Vincular una PC. Sin ningún toque: la app abre directo en la cámara y basta con apuntar al
// código que muestra Kinlo en la PC.
@Composable
fun PairingScreen(
    state: PairingUiState,
    visible: Boolean,
    cameraGranted: Boolean,
    onRequestCamera: () -> Unit,
    onCode: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = KinloSpacing.s6)
            .padding(top = KinloSize.islandTall + KinloSpacing.s6, bottom = KinloSpacing.s6),
    ) {
        Rise(0, visible) { Eyebrow(state.canGoBack, onBack) }
        Spacer(Modifier.height(KinloSpacing.s3))
        Rise(1, visible) {
            Text(
                text = stringResource(R.string.pairing_title),
                style = Kinlo.type.display,
                color = Kinlo.colors.textHi,
            )
        }
        Rise(2, visible) {
            // La palabra emotiva de la pantalla: la única en serif.
            Text(
                text = stringResource(R.string.pairing_accent),
                style = Kinlo.type.accent,
                color = Kinlo.colors.mint,
            )
        }
        Spacer(Modifier.height(KinloSpacing.s3))
        Rise(3, visible) {
            Text(
                text = stringResource(R.string.pairing_body),
                style = Kinlo.type.body,
                color = Kinlo.colors.textMid,
            )
        }
        Spacer(Modifier.height(KinloSpacing.s6))
        Rise(4, visible) { PhaseLabel(state.phase, state.miss) }
        Spacer(Modifier.height(KinloSpacing.s3))
        Rise(
            index = 4,
            visible = visible,
            modifier = Modifier
                .weight(1f, fill = false)
                .align(Alignment.CenterHorizontally),
        ) {
            Viewfinder(
                phase = state.phase,
                pcName = state.pc?.name.orEmpty(),
                hint = if (cameraGranted) null else stringResource(R.string.pairing_camera_hint),
                onTap = if (cameraGranted) null else onRequestCamera,
                modifier = Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true),
                camera = if (cameraGranted) {
                    { QrCamera(onCode = onCode, modifier = Modifier.fillMaxSize()) }
                } else {
                    null
                },
            )
        }
        Spacer(Modifier.height(KinloSpacing.s5))
        Rise(5, visible) { DeviceFacts(state.thisDevice) }
    }
}

@Composable
private fun PhaseLabel(phase: PairingPhase, miss: MissReason?) {
    val searching = phase == PairingPhase.SCANNING
    val colors = Kinlo.colors
    val color by animateColorAsState(
        targetValue = when {
            miss != null && searching -> colors.coral
            searching -> colors.textLo
            else -> colors.mint
        },
        animationSpec = tween(KinloMotion.MEDIUM),
        label = "phase-label",
    )
    val text = when {
        phase == PairingPhase.LINKING -> R.string.pairing_phase_linking
        phase == PairingPhase.LINKED -> R.string.pairing_phase_linked
        miss == MissReason.INVALID_CODE -> R.string.pairing_miss_invalid
        miss == MissReason.NOT_FOUND -> R.string.pairing_miss_not_found
        miss == MissReason.BAD_PROOF -> R.string.pairing_miss_bad_proof
        else -> R.string.pairing_phase_scanning
    }
    Label(stringResource(text), color = color)
}

// Con PCs ya vinculadas, volver a la lista queda a un toque, junto al título de la pantalla.
@Composable
private fun Eyebrow(canGoBack: Boolean, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(stringResource(R.string.pairing_eyebrow), modifier = Modifier.weight(1f))
        if (canGoBack) Pill(stringResource(R.string.pairing_back), onClick = onBack)
    }
}

@Composable
private fun DeviceFacts(device: Device) {
    Facts(modifier = Modifier.fillMaxWidth()) {
        Fact(
            icon = R.drawable.ic_phone,
            text = stringResource(
                R.string.fact_device,
                device.name,
                platformLabel(device.platform),
            ),
        )
        Fact(R.drawable.ic_lock, stringResource(R.string.fact_local_only))
    }
}
