// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import com.mexadev.kinlo.R
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing
import kotlinx.coroutines.delay

enum class IslandMode {
    // Una línea: el punto que late y el estado.
    WAITING,

    // El equipo que se está vinculando y los anillos respirando.
    LINKING,

    // Anillos entrelazados: vinculado.
    LINKED,

    // Ya dentro: el equipo está cerca.
    PRESENT,
}

private const val GLOW_ALPHA = 0.32f
private const val LINKING_SPREAD = 0.55f
private const val LINKING_SWING = 0.5f
private const val LINK_DELAY = 180L
private const val LINK_DAMPING = 0.45f
private const val LINK_STIFFNESS = 260f

// Lo que la Isla cuenta: con quién y en qué momento.
data class IslandContent(
    val mode: IslandMode,
    val waitingText: String,
    val deviceName: String,
    @param:DrawableRes val deviceIcon: Int,
)

// La Isla: la voz de Kinlo. Cambia de forma con resorte y su contenido entra cuando la forma ya
// se asentó: la forma manda, el texto la sigue.
@Composable
fun Island(content: IslandContent, modifier: Modifier = Modifier) {
    val colors = Kinlo.colors
    val glow by animateFloatAsState(
        targetValue = if (content.mode == IslandMode.LINKED) 1f else 0f,
        animationSpec = tween(KinloMotion.MEDIUM),
        label = "island-glow",
    )
    Box(
        modifier
            .dropShadow(CircleShape) {
                radius = KinloSize.glow.toPx()
                color = colors.mintSignal
                alpha = GLOW_ALPHA * glow
            }
            .clip(CircleShape)
            .background(colors.island)
            .border(KinloSize.hairline, colors.islandHairline, CircleShape),
    ) {
        AnimatedContent(
            targetState = content,
            contentKey = { it.mode },
            transitionSpec = {
                val delay = KinloMotion.CONTENT_DELAY
                val enter = fadeIn(tween(KinloMotion.SHORT, delay, KinloMotion.Out)) +
                    slideInVertically(tween(KinloMotion.MEDIUM, delay, KinloMotion.Out)) {
                        it / RISE_DIVISOR
                    }
                (enter togetherWith fadeOut(tween(KinloMotion.EXIT)))
                    .using(SizeTransform(clip = true) { _, _ -> KinloMotion.morph<IntSize>() })
            },
            contentAlignment = Alignment.Center,
            label = "island",
        ) { state ->
            when (state.mode) {
                IslandMode.WAITING -> Compact(state.waitingText, null)
                IslandMode.PRESENT -> Compact(
                    title = state.deviceName,
                    tag = stringResource(R.string.island_near),
                )
                IslandMode.LINKING -> Linking(state)
                IslandMode.LINKED -> Linked(state)
            }
        }
    }
}

private const val RISE_DIVISOR = 8

@Composable
private fun Compact(title: String, tag: String?) {
    Row(
        modifier = Modifier
            .height(KinloSize.islandCompact)
            .padding(start = KinloSpacing.s2, end = KinloSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeartbeatDot()
        Spacer(Modifier.width(KinloSpacing.s1))
        IslandTitle(title)
        if (tag != null) {
            Spacer(Modifier.width(KinloSpacing.s2))
            Text(tag, style = Kinlo.type.islandLabel, color = Kinlo.colors.mintSignal)
        }
    }
}

@Composable
private fun Linking(state: IslandContent) {
    val pulse = LocalPulse.current
    Row(
        modifier = Modifier
            .height(KinloSize.islandTall)
            .padding(start = KinloSpacing.s3, end = KinloSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
    ) {
        DeviceBadge(state.deviceIcon)
        TwoLines(state.deviceName, stringResource(R.string.island_linking))
        Spacer(Modifier.width(KinloSpacing.s1))
        // Los anillos respiran al ritmo del Latido mientras se presentan.
        LinkRings(
            modifier = Modifier.size(KinloSize.islandRingsWidth, KinloSize.islandRingsHeight),
            spread = { LINKING_SPREAD - LINKING_SWING * pulse.beat },
        )
    }
}

@Composable
private fun Linked(state: IslandContent) {
    // Los anillos llegan separados y se entrelazan con un resorte cuando la Isla ya cambió.
    val spread = remember { Animatable(LINKING_SPREAD) }
    LaunchedEffect(Unit) {
        delay(LINK_DELAY)
        spread.animateTo(0f, spring(dampingRatio = LINK_DAMPING, stiffness = LINK_STIFFNESS))
    }
    Row(
        modifier = Modifier
            .height(KinloSize.islandTall)
            .padding(start = KinloSpacing.s4, end = KinloSpacing.s5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
    ) {
        LinkRings(
            modifier = Modifier.size(KinloSize.islandRingsWidth, KinloSize.islandRingsHeight),
            spread = { spread.value },
        )
        TwoLines(stringResource(R.string.island_linked), state.deviceName.uppercase())
    }
}

@Composable
private fun TwoLines(title: String, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s1 / 2)) {
        IslandTitle(title)
        Text(label, style = Kinlo.type.islandLabel, color = Kinlo.colors.onIslandMid)
    }
}

@Composable
private fun IslandTitle(text: String) {
    Text(
        text = text,
        style = Kinlo.type.small,
        color = Kinlo.colors.onIslandHi,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// Avatar redondo con el ícono del equipo.
@Composable
private fun DeviceBadge(@DrawableRes icon: Int) {
    val tint = Kinlo.colors.mintSignal
    Box(
        modifier = Modifier
            .size(KinloSize.badge)
            .clip(CircleShape)
            .background(tint.copy(alpha = BADGE_FILL))
            .border(KinloSize.hairline, tint.copy(alpha = BADGE_EDGE), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(KinloSize.badgeIcon),
        )
    }
}

private const val BADGE_FILL = 0.12f
private const val BADGE_EDGE = 0.22f
