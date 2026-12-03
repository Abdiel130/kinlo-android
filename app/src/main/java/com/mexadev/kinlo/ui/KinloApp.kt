// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mexadev.kinlo.R
import com.mexadev.kinlo.ui.about.AboutActions
import com.mexadev.kinlo.ui.about.AboutScreen
import com.mexadev.kinlo.ui.about.AboutUiState
import com.mexadev.kinlo.ui.about.AboutViewModel
import com.mexadev.kinlo.ui.components.Island
import com.mexadev.kinlo.ui.components.IslandContent
import com.mexadev.kinlo.ui.components.IslandMode
import com.mexadev.kinlo.domain.link.PcConnection
import com.mexadev.kinlo.ui.home.HomeScreen
import com.mexadev.kinlo.ui.home.HomeUiState
import com.mexadev.kinlo.ui.home.HomeViewModel
import com.mexadev.kinlo.ui.home.PcActions
import com.mexadev.kinlo.ui.home.RequirementsState
import com.mexadev.kinlo.ui.home.rememberRequirements
import com.mexadev.kinlo.ui.scan.CameraPermission
import com.mexadev.kinlo.ui.scan.rememberCameraPermission
import com.mexadev.kinlo.ui.pairing.PairingPhase
import com.mexadev.kinlo.ui.pairing.PairingScreen
import com.mexadev.kinlo.ui.pairing.PairingUiState
import com.mexadev.kinlo.ui.pairing.PairingViewModel
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Un momento para ver los anillos entrelazados antes de entrar.
private const val CELEBRATE_MILLIS = 1_300L
private const val DISSOLVE_MILLIS = 520
private const val SHEET_GLOW_ALPHA = 0.22f
private const val PILL_PERCENT = 50f

@Composable
fun KinloApp(pairing: PairingViewModel, home: HomeViewModel, about: AboutViewModel) {
    val pairingState by pairing.uiState.collectAsStateWithLifecycle()
    val homeState by home.uiState.collectAsStateWithLifecycle()
    val aboutState by about.uiState.collectAsStateWithLifecycle()
    val author = stringResource(R.string.about_author)
    val repository = stringResource(R.string.about_repository_url)
    val appName = stringResource(R.string.app_name)
    val requirements = rememberRequirements(homeState.overview.beacon, home::onEnvironmentChanged)
    val camera = rememberCameraPermission()
    KinloAppContent(
        pairing = pairingState,
        home = homeState,
        requirements = requirements,
        camera = camera,
        onCode = pairing::onCodeScanned,
        onScanStart = pairing::onStart,
        actions = PcActions(
            onToggle = home::onToggle,
            onAutoReconnect = home::onAutoReconnect,
            onAllowCurrentNetwork = home::onAllowCurrentNetwork,
            onRemoveNetwork = home::onRemoveNetwork,
            onPinAccessPoint = home::onPinAccessPoint,
            onForget = home::onForget,
        ),
        about = aboutState,
        aboutActions = AboutActions(
            onTab = about::onTab,
            onQuery = about::onQuery,
            onRead = about::onRead,
            onReadOwn = { about.onReadOwn(appName, author, repository) },
            onBackFromReading = { about.onBackFromReading() },
        ),
        onAboutOpen = about::onOpen,
    )
}

// La Isla vive aquí, por encima de todas las pantallas, y es la única que pasa de una a otra: al
// vincular, crece hasta cubrir la pantalla y de ella sale la pantalla principal.
@Composable
fun KinloAppContent(
    pairing: PairingUiState,
    home: HomeUiState,
    requirements: RequirementsState,
    camera: CameraPermission,
    onCode: (String) -> Unit,
    onScanStart: () -> Unit,
    actions: PcActions,
    modifier: Modifier = Modifier,
    about: AboutUiState = AboutUiState(),
    aboutActions: AboutActions = NoAboutActions,
    onAboutOpen: () -> Unit = {},
) {
    var inside by rememberSaveable { mutableStateOf(home.overview.pcs.isNotEmpty()) }
    // «Acerca de»: a la vista, la tinta creciendo para cubrir y la tinta disolviéndose.
    var aboutShown by rememberSaveable { mutableStateOf(false) }
    var aboutVeil by remember { mutableStateOf(false) }
    var aboutSettled by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var expanding by remember { mutableStateOf(false) }
    val openScanner = {
        onScanStart()
        expanding = false
        inside = false
    }
    var started by remember { mutableStateOf(false) }
    var islandBounds by remember { mutableStateOf(Rect.Zero) }
    val haptics = LocalHapticFeedback.current

    // Entrar y salir de «Acerca de» es la misma expansión de la Isla que lleva a tus PCs.
    val toggleAbout: () -> Unit = {
        if (!aboutVeil && !expanding) {
            scope.launch {
                val target = !aboutShown
                if (target) onAboutOpen()
                aboutVeil = true
                delay(KinloMotion.EXPAND.toLong())
                aboutShown = target
                aboutSettled = true
                delay(DISSOLVE_MILLIS.toLong())
                aboutVeil = false
                aboutSettled = false
            }
        }
    }
    // Atrás: primero del texto de una licencia al listado; luego, fuera de «Acerca de».
    BackHandler(enabled = aboutShown) {
        if (about.reading != null) aboutActions.onBackFromReading() else toggleAbout()
    }

    LaunchedEffect(Unit) { started = true }
    LaunchedEffect(pairing.phase) {
        when (pairing.phase) {
            PairingPhase.SCANNING -> Unit
            // El visor se cerró sobre el código: un toque breve en la mano.
            PairingPhase.LINKING -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            PairingPhase.LINKED -> {
                if (inside) return@LaunchedEffect
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                delay(CELEBRATE_MILLIS)
                expanding = true
                delay(KinloMotion.EXPAND.toLong())
                inside = true
            }
        }
    }
    // Si se olvidan todas las PCs, de vuelta al visor.
    LaunchedEffect(inside, home.overview.pcs.isEmpty()) {
        if (inside && home.overview.pcs.isEmpty()) openScanner()
    }
    LaunchedEffect(inside) {
        if (!inside && !camera.granted) camera.request()
    }

    Box(modifier.fillMaxSize().background(Kinlo.colors.bg)) {
        if (aboutShown) {
            AboutScreen(state = about, visible = true, actions = aboutActions)
        }
        if (!inside && !aboutShown) {
            PairingScreen(
                state = pairing,
                visible = started && !expanding,
                cameraGranted = camera.granted,
                onRequestCamera = camera.request,
                onCode = onCode,
                onBack = { inside = true },
            )
        }
        if (inside && !aboutShown) {
            HomeScreen(
                state = home,
                requirements = requirements,
                visible = true,
                actions = actions.copy(onScan = openScanner),
                onAddPc = openScanner,
            )
        }
        ExpansionSheet(expanding = expanding, inside = inside, from = islandBounds)
        ExpansionSheet(expanding = aboutVeil, inside = aboutSettled, from = islandBounds)
        Island(
            content = islandContent(pairing, home, inside),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = KinloSize.islandGap)
                .onGloballyPositioned { islandBounds = it.boundsInRoot() },
        )
        // Junto a la Isla, a la derecha. Se aparta mientras la Isla se extiende al vincular.
        val islandBusy = !inside && pairing.phase != PairingPhase.SCANNING
        if (started && !expanding && !aboutVeil && !islandBusy) {
            AboutButton(
                open = aboutShown,
                onClick = toggleAbout,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(
                        top = KinloSize.islandGap + (KinloSize.islandCompact - KinloSize.pill) / 2,
                        end = KinloSpacing.s4,
                    ),
            )
        }
    }
}

private val NoAboutActions = AboutActions({}, {}, {}, {}, {})

// Círculo con hairline: abre «Acerca de» y, ya dentro, lo cierra.
@Composable
private fun AboutButton(open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Kinlo.colors
    Box(
        modifier = modifier
            .size(KinloSize.pill)
            .clip(CircleShape)
            .border(KinloSize.hairline, colors.hairline, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (open) R.drawable.ic_close else R.drawable.ic_info),
            contentDescription = stringResource(
                if (open) R.string.about_close else R.string.about_open,
            ),
            tint = colors.textMid,
            modifier = Modifier.size(KinloSize.icon + KinloSpacing.s1),
        )
    }
}

@Composable
private fun islandContent(
    pairing: PairingUiState,
    home: HomeUiState,
    inside: Boolean,
): IslandContent {
    val near = home.overview.pcs.firstOrNull { it.connection == PcConnection.CONNECTED }?.pc
    val mode = when {
        inside && near != null -> IslandMode.PRESENT
        inside -> IslandMode.WAITING
        pairing.phase == PairingPhase.LINKING -> IslandMode.LINKING
        pairing.phase == PairingPhase.LINKED -> IslandMode.LINKED
        else -> IslandMode.WAITING
    }
    val name = if (inside) near?.name else pairing.pc?.name
    val platform = if (inside) near?.platform else pairing.pc?.platform
    return IslandContent(
        mode = mode,
        waitingText = stringResource(
            if (inside) R.string.island_waiting_pcs else R.string.island_waiting,
        ),
        deviceName = name.orEmpty(),
        deviceIcon = platform?.let(::platformIcon) ?: R.drawable.ic_monitor,
    )
}

// La tinta de la Isla creciendo hasta cubrir la pantalla; ya dentro, se disuelve.
@Composable
private fun ExpansionSheet(expanding: Boolean, inside: Boolean, from: Rect) {
    val grow by animateFloatAsState(
        targetValue = if (expanding) 1f else 0f,
        animationSpec = when {
            expanding -> tween(KinloMotion.EXPAND, easing = KinloMotion.InOut)
            else -> snap()
        },
        label = "sheet-grow",
    )
    val fade by animateFloatAsState(
        targetValue = if (inside) 0f else 1f,
        animationSpec = if (inside) tween(DISSOLVE_MILLIS) else snap(),
        label = "sheet-fade",
    )
    if (grow <= 0f || fade <= 0f) return
    val colors = Kinlo.colors
    // De píldora (50 %) a rectángulo sin esquinas.
    val shape = RoundedCornerShape(percent = (PILL_PERCENT * (1 - grow)).roundToInt())
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val width = lerp(from.width, constraints.maxWidth.toFloat(), grow).roundToInt()
                val height = lerp(from.height, constraints.maxHeight.toFloat(), grow).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(
                        lerp(from.left, 0f, grow).roundToInt(),
                        lerp(from.top, 0f, grow).roundToInt(),
                    )
                }
            }
            .graphicsLayer { alpha = fade }
            // La conexión se derrama: el borde de la tinta brilla en menta mientras crece.
            .dropShadow(shape) {
                radius = KinloSize.glow.toPx() * 2
                color = colors.mintSignal
                alpha = SHEET_GLOW_ALPHA
            }
            .background(colors.island, shape)
            .border(KinloSize.hairline, colors.islandHairline, shape),
    )
}
