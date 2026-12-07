// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.mexadev.kinlo.R
import com.mexadev.kinlo.domain.link.AllowedNetwork
import com.mexadev.kinlo.domain.link.BeaconState
import com.mexadev.kinlo.domain.link.PcConnection
import com.mexadev.kinlo.domain.link.PcLink
import com.mexadev.kinlo.domain.link.ServerState
import com.mexadev.kinlo.domain.link.WifiNetwork
import com.mexadev.kinlo.ui.components.Fact
import com.mexadev.kinlo.ui.components.Facts
import com.mexadev.kinlo.ui.components.HeartbeatDot
import com.mexadev.kinlo.ui.components.KinloSwitch
import com.mexadev.kinlo.ui.components.Label
import com.mexadev.kinlo.ui.components.Pill
import com.mexadev.kinlo.ui.components.Rise
import com.mexadev.kinlo.ui.platformIcon
import com.mexadev.kinlo.ui.platformLabel
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloRadius
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing

// Lo que se puede hacer con cada PC desde la pantalla principal.
data class PcActions(
    val onToggle: (String) -> Unit,
    val onAutoReconnect: (String, Boolean) -> Unit,
    val onAllowCurrentNetwork: (String) -> Unit,
    val onRemoveNetwork: (String, String) -> Unit,
    val onPinAccessPoint: (String, String, Boolean) -> Unit,
    val onForget: (String) -> Unit,
    // Abrir el visor para la sesión de una PC que pide su código.
    val onScan: () -> Unit = {},
)

// La pantalla principal: el celular es el puente y aquí se ven todas sus PCs. Cada una con su
// estado y sus propios ajustes; nunca hay ajustes globales.
@Composable
fun HomeScreen(
    state: HomeUiState,
    requirements: RequirementsState,
    visible: Boolean,
    actions: PcActions,
    onAddPc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val overview = state.overview
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = KinloSpacing.s6,
            end = KinloSpacing.s6,
            top = KinloSize.islandTall + KinloSpacing.s6,
            bottom = KinloSpacing.s8,
        ),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s4),
    ) {
        item(key = "header") {
            Rise(0, visible) { Header(overview.pcs, overview.server, overview.network) }
        }
        if (requirements.missing.isNotEmpty()) {
            item(key = "requirements") {
                Rise(1, visible) { RequirementsCard(requirements) }
            }
        }
        items(overview.pcs, key = { it.pc.fingerprint }) { link ->
            Rise(2, visible) {
                PcCard(
                    link = link,
                    expanded = state.expanded == link.pc.fingerprint,
                    confirmingForget = state.confirmingForget == link.pc.fingerprint,
                    network = overview.network,
                    actions = actions,
                )
            }
        }
        item(key = "footer") {
            Rise(3, visible) { Footer(overview.beacon, onAddPc) }
        }
    }
}

@Composable
private fun Header(pcs: List<PcLink>, server: ServerState, network: WifiNetwork?) {
    val colors = Kinlo.colors
    val connected = pcs.count { it.connection == PcConnection.CONNECTED }
    Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s3)) {
        Label(stringResource(R.string.home_eyebrow))
        Row {
            Text(
                text = stringResource(
                    if (connected > 0) R.string.home_title_connected else R.string.home_title,
                ),
                modifier = Modifier.alignByBaseline(),
                style = Kinlo.type.display,
                color = colors.textHi,
            )
            Spacer(Modifier.size(KinloSpacing.s2))
            Text(
                text = when (connected) {
                    0 -> stringResource(R.string.home_accent)
                    else -> pluralStringResource(
                        R.plurals.home_accent_connected,
                        connected,
                        connected,
                    )
                },
                modifier = Modifier.alignByBaseline(),
                style = Kinlo.type.accent,
                color = colors.mint,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val listening = server is ServerState.Listening
            HeartbeatDot(
                alive = listening,
                color = if (listening) colors.mint else colors.textLo,
            )
            Label(serverText(server, network))
        }
    }
}

@Composable
private fun serverText(server: ServerState, network: WifiNetwork?): String = when (server) {
    is ServerState.Listening -> network?.ssid
        ?.let { stringResource(R.string.home_server_listening_on, it) }
        ?: stringResource(R.string.home_server_listening)
    ServerState.NoWifi -> stringResource(R.string.home_server_no_wifi)
    ServerState.NoAllowedNetwork -> stringResource(R.string.home_server_not_allowed)
    ServerState.Failed -> stringResource(R.string.home_server_failed)
    ServerState.NoPcs -> stringResource(R.string.home_server_idle)
}

// ── Requisitos ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun RequirementsCard(requirements: RequirementsState) {
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s4)) {
            Label(stringResource(R.string.requirements_eyebrow), color = Kinlo.colors.coral)
            requirements.missing.forEach { requirement ->
                RequirementRow(
                    requirement,
                    onFix = { requirements.fix(requirement) },
                    onFixElsewhere = { requirements.fixElsewhere(requirement) },
                )
            }
        }
    }
}

private class RequirementText(
    @param:DrawableRes val icon: Int,
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:StringRes val action: Int,
    // Segunda salida, si Android puede interponerse.
    @param:StringRes val elsewhere: Int? = null,
)

private fun textOf(requirement: Requirement) = when (requirement) {
    Requirement.LOCATION -> RequirementText(
        R.drawable.ic_wifi,
        R.string.requirement_location,
        R.string.requirement_location_body,
        R.string.requirement_allow,
    )
    Requirement.BACKGROUND_LOCATION -> RequirementText(
        R.drawable.ic_wifi,
        R.string.requirement_background,
        R.string.requirement_background_body,
        R.string.requirement_open_settings,
    )
    Requirement.LOCATION_OFF -> RequirementText(
        R.drawable.ic_wifi,
        R.string.requirement_location_off,
        R.string.requirement_location_off_body,
        R.string.requirement_turn_on,
    )
    Requirement.NOTIFICATIONS -> RequirementText(
        R.drawable.ic_link,
        R.string.requirement_notifications,
        R.string.requirement_notifications_body,
        R.string.requirement_allow,
    )
    Requirement.BLUETOOTH -> RequirementText(
        R.drawable.ic_bluetooth,
        R.string.requirement_bluetooth,
        R.string.requirement_bluetooth_body,
        R.string.requirement_allow,
    )
    Requirement.BLUETOOTH_OFF -> RequirementText(
        R.drawable.ic_bluetooth,
        R.string.requirement_bluetooth_off,
        R.string.requirement_bluetooth_off_body,
        R.string.requirement_turn_on,
    )
    Requirement.NOTIFICATION_ACCESS -> RequirementText(
        R.drawable.ic_bell,
        R.string.requirement_notification_access,
        R.string.requirement_notification_access_body,
        R.string.requirement_allow,
        R.string.requirement_app_info,
    )
    Requirement.CONTACTS -> RequirementText(
        R.drawable.ic_person,
        R.string.requirement_contacts,
        R.string.requirement_contacts_body,
        R.string.requirement_allow,
    )
    Requirement.SMS -> RequirementText(
        R.drawable.ic_message,
        R.string.requirement_sms,
        R.string.requirement_sms_body,
        R.string.requirement_allow,
    )
}

@Composable
private fun RequirementRow(
    requirement: Requirement,
    onFix: () -> Unit,
    onFixElsewhere: () -> Unit,
) {
    val text = textOf(requirement)
    Row(
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(text.icon, Kinlo.colors.textMid)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(KinloSpacing.s1)) {
            Text(stringResource(text.title), style = Kinlo.type.small, color = Kinlo.colors.textHi)
            Text(stringResource(text.body), style = Kinlo.type.small, color = Kinlo.colors.textLo)
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(KinloSpacing.s2),
        ) {
            Pill(stringResource(text.action), onClick = onFix)
            text.elsewhere?.let { Pill(stringResource(it), onClick = onFixElsewhere) }
        }
    }
}

// ── Tarjeta de cada PC ─────────────────────────────────────────────────────────────────────

@Composable
private fun PcCard(
    link: PcLink,
    expanded: Boolean,
    confirmingForget: Boolean,
    network: WifiNetwork?,
    actions: PcActions,
) {
    val pc = link.pc
    Card {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { actions.onToggle(pc.fingerprint) },
                horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Badge(platformIcon(pc.platform), statusColor(link.connection))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = pc.name,
                        style = Kinlo.type.title,
                        color = Kinlo.colors.textHi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Label(platformLabel(pc.platform))
                }
                Status(link.connection)
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(KinloMotion.MEDIUM, easing = KinloMotion.Out)) +
                    fadeIn(tween(KinloMotion.SHORT, KinloMotion.STAGGER)),
                exit = shrinkVertically(tween(KinloMotion.SHORT)) +
                    fadeOut(tween(KinloMotion.EXIT)),
            ) {
                PcSettings(link, network, confirmingForget, actions)
            }
        }
    }
}

@Composable
private fun statusColor(connection: PcConnection): Color = when (connection) {
    PcConnection.CONNECTED -> Kinlo.colors.mint
    PcConnection.NETWORK_NOT_ALLOWED -> Kinlo.colors.coral
    PcConnection.WAITING, PcConnection.NEEDS_QR -> Kinlo.colors.textMid
}

@Composable
private fun Status(connection: PcConnection) {
    val text = when (connection) {
        PcConnection.CONNECTED -> R.string.pc_connected
        PcConnection.WAITING -> R.string.pc_waiting
        PcConnection.NEEDS_QR -> R.string.pc_needs_qr
        PcConnection.NETWORK_NOT_ALLOWED -> R.string.pc_network_not_allowed
    }
    val color = statusColor(connection)
    Row(
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeartbeatDot(alive = connection == PcConnection.CONNECTED, color = color)
        Label(stringResource(text), color = color)
    }
}

@Composable
private fun PcSettings(
    link: PcLink,
    network: WifiNetwork?,
    confirmingForget: Boolean,
    actions: PcActions,
) {
    val pc = link.pc
    Column(
        modifier = Modifier.padding(top = KinloSpacing.s5),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s4),
    ) {
        Divider()
        SettingRow(
            title = stringResource(R.string.pc_auto_reconnect),
            body = stringResource(
                when {
                    pc.autoReconnect -> R.string.pc_auto_reconnect_on
                    else -> R.string.pc_auto_reconnect_off
                },
            ),
        ) {
            KinloSwitch(pc.autoReconnect, { actions.onAutoReconnect(pc.fingerprint, it) })
        }
        if (pc.autoReconnect) {
            Networks(pc.fingerprint, pc.allowedNetworks, network, actions)
        }
        if (link.connection == PcConnection.NEEDS_QR) {
            Pill(
                text = stringResource(R.string.pc_scan_code),
                onClick = actions.onScan,
                icon = R.drawable.ic_link,
                strong = true,
            )
        }
        Divider()
        // Olvidar pide un segundo toque: deshacerlo obliga a vincular de nuevo.
        Pill(
            text = stringResource(
                if (confirmingForget) R.string.pc_forget_confirm else R.string.pc_forget,
            ),
            onClick = { actions.onForget(pc.fingerprint) },
            color = Kinlo.colors.coral,
        )
    }
}

@Composable
private fun Networks(
    fingerprint: String,
    allowed: List<AllowedNetwork>,
    network: WifiNetwork?,
    actions: PcActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s3)) {
        Label(stringResource(R.string.pc_networks))
        if (allowed.isEmpty()) {
            Text(
                stringResource(R.string.pc_networks_empty),
                style = Kinlo.type.small,
                color = Kinlo.colors.textLo,
            )
        }
        allowed.forEach { allowedNetwork ->
            NetworkRow(allowedNetwork, network, fingerprint, actions)
        }
        val ssid = network?.ssid
        when {
            ssid == null -> Text(
                stringResource(R.string.pc_networks_unknown),
                style = Kinlo.type.small,
                color = Kinlo.colors.textLo,
            )
            allowed.none { it.ssid == ssid } -> Pill(
                text = stringResource(R.string.pc_allow_network, ssid),
                onClick = { actions.onAllowCurrentNetwork(fingerprint) },
                icon = R.drawable.ic_plus,
            )
        }
    }
}

@Composable
private fun NetworkRow(
    allowed: AllowedNetwork,
    current: WifiNetwork?,
    fingerprint: String,
    actions: PcActions,
) {
    val colors = Kinlo.colors
    val here = current?.ssid == allowed.ssid
    val pinned = allowed.bssids.isNotEmpty()
    Row(
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_wifi),
            contentDescription = null,
            tint = if (here) colors.mint else colors.textLo,
            modifier = Modifier.size(KinloSize.icon),
        )
        Column(Modifier.weight(1f)) {
            Text(allowed.ssid, style = Kinlo.type.small, color = colors.textHi)
            Label(
                stringResource(
                    if (pinned) R.string.pc_network_pinned else R.string.pc_network_any,
                ),
            )
        }
        // Fijar solo tiene sentido estando en esa red: se fija al punto de acceso actual.
        if (here && current.bssid != null) {
            Pill(
                text = stringResource(
                    if (pinned) R.string.pc_network_unpin else R.string.pc_network_pin,
                ),
                onClick = { actions.onPinAccessPoint(fingerprint, allowed.ssid, !pinned) },
            )
        }
        IconAction(R.drawable.ic_close, stringResource(R.string.pc_network_remove)) {
            actions.onRemoveNetwork(fingerprint, allowed.ssid)
        }
    }
}

@Composable
private fun SettingRow(title: String, body: String, control: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(KinloSpacing.s1)) {
            Text(title, style = Kinlo.type.small, color = Kinlo.colors.textHi)
            Text(body, style = Kinlo.type.small, color = Kinlo.colors.textLo)
        }
        control()
    }
}

// ── Pie ────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun Footer(beacon: BeaconState, onAddPc: () -> Unit) {
    Column(
        modifier = Modifier.padding(top = KinloSpacing.s2),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s5),
    ) {
        Pill(
            text = stringResource(R.string.home_add_pc),
            onClick = onAddPc,
            icon = R.drawable.ic_plus,
            strong = true,
        )
        Facts {
            Fact(R.drawable.ic_bluetooth, stringResource(beaconText(beacon)))
            Fact(R.drawable.ic_lock, stringResource(R.string.fact_local_only))
        }
    }
}

@StringRes
private fun beaconText(beacon: BeaconState): Int = when (beacon) {
    BeaconState.ADVERTISING -> R.string.beacon_on
    BeaconState.IDLE -> R.string.beacon_idle
    BeaconState.NO_PERMISSION -> R.string.beacon_no_permission
    BeaconState.BLUETOOTH_OFF -> R.string.beacon_off
    BeaconState.UNSUPPORTED -> R.string.beacon_unsupported
}

// ── Piezas ─────────────────────────────────────────────────────────────────────────────────

@Composable
private fun Card(content: @Composable () -> Unit) {
    val colors = Kinlo.colors
    val shape = RoundedCornerShape(KinloRadius.tile)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(KinloSize.hairline, colors.hairline, shape)
            .padding(KinloSpacing.s5),
    ) { content() }
}

@Composable
private fun Badge(@DrawableRes icon: Int, tint: Color) {
    val colors = Kinlo.colors
    Box(
        Modifier
            .size(KinloSize.badge)
            .clip(CircleShape)
            .background(colors.surfaceRaised)
            .border(KinloSize.hairline, colors.hairline, CircleShape),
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

@Composable
private fun IconAction(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(KinloSize.pill)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = description,
            tint = Kinlo.colors.textLo,
            modifier = Modifier.size(KinloSize.icon),
        )
    }
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(KinloSize.hairline)
            .background(Kinlo.colors.hairline),
    )
}
