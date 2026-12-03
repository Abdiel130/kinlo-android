// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mexadev.kinlo.domain.link.LinkRepository
import com.mexadev.kinlo.domain.pairing.Device
import com.mexadev.kinlo.domain.pairing.MissReason
import com.mexadev.kinlo.domain.pairing.PairingRepository
import com.mexadev.kinlo.domain.pairing.PairingState
import com.mexadev.kinlo.domain.pairing.ThisDeviceProvider
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class PairingPhase { SCANNING, LINKING, LINKED }

data class PairingUiState(
    val phase: PairingPhase = PairingPhase.SCANNING,
    val pc: Device? = null,
    val thisDevice: Device,
    // Por qué el último escaneo no terminó en vínculo.
    val miss: MissReason? = null,
    // Ya hay PCs vinculadas: se puede volver a la lista sin vincular otra.
    val canGoBack: Boolean = false,
)

class PairingViewModel(
    private val repository: PairingRepository,
    links: LinkRepository,
    thisDeviceProvider: ThisDeviceProvider,
) : ViewModel() {

    private val thisDevice = thisDeviceProvider.current()
    // El último código leído: la cámara lo ve muchas veces por segundo.
    private var lastCode: String? = null

    val uiState: StateFlow<PairingUiState> = combine(
        repository.state,
        links.overview,
    ) { state, overview ->
        state.toUiState().copy(canGoBack = overview.pcs.isNotEmpty())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = repository.state.value.toUiState(),
    )

    fun onCodeScanned(code: String) {
        val state = repository.state.value
        val busy = state is PairingState.Linking || state is PairingState.Linked
        // Tras un fallo, el mismo código no sirve: o no es de Kinlo o ya caducó en la PC, que
        // muestra uno nuevo por su cuenta.
        val repeated = code == lastCode && state is PairingState.Missed
        if (busy || repeated) return
        lastCode = code
        viewModelScope.launch { repository.pair(code) }
    }

    // Abrir el visor otra vez: sin restos del intento anterior.
    fun onStart() {
        lastCode = null
        repository.reset()
    }

    private fun PairingState.toUiState(): PairingUiState = when (this) {
        PairingState.Scanning -> PairingUiState(thisDevice = thisDevice)
        is PairingState.Missed -> PairingUiState(thisDevice = thisDevice, miss = reason)
        is PairingState.Linking -> PairingUiState(PairingPhase.LINKING, pc, thisDevice)
        is PairingState.Linked -> PairingUiState(PairingPhase.LINKED, pc, thisDevice)
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
